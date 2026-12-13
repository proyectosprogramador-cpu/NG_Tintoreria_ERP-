[CmdletBinding()]
param(
    [Parameter(Mandatory = $true)][string]$EnvironmentFile,
    [Parameter(Mandatory = $true)][ValidatePattern('^[a-z0-9][a-z0-9_-]*$')][string]$ProjectName,
    [Parameter(Mandatory = $true)][string]$Destination,
    [string]$ComposeFile = (Join-Path (Split-Path -Parent $PSScriptRoot) 'compose.enterprise.yml')
)

# Respalda una instancia elegida explicitamente. Nunca restaura ni elimina volumenes.
# VERIFIED significa integridad del paquete; la restauracion se prueba por separado.
Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
if (-not (Get-Command docker -ErrorAction SilentlyContinue)) { throw 'Docker no esta disponible.' }
$envPath = (Resolve-Path -LiteralPath $EnvironmentFile).Path
$composePath = (Resolve-Path -LiteralPath $ComposeFile).Path
$composeArgs = @('compose', '--env-file', $envPath, '--project-name', $ProjectName, '--file', $composePath)

function Invoke-Docker([string[]]$Arguments) {
    # Compose escribe progreso en stderr incluso cuando termina bien. En Windows
    # PowerShell 5 se captura sin convertir ese progreso en un error terminante.
    $oldPreference = $ErrorActionPreference
    try {
        $ErrorActionPreference = 'Continue'
        $result = & docker @Arguments 2>&1
        $exitCode = $LASTEXITCODE
    } finally { $ErrorActionPreference = $oldPreference }
    if ($exitCode -ne 0) { throw "Docker no pudo completar la operacion: $($Arguments[0]). Revise el servicio seleccionado." }
    return $result
}
function Invoke-Compose([string[]]$Arguments) { Invoke-Docker -Arguments ($composeArgs + $Arguments) }

# La salida de config incluye secretos: se usa en memoria y no se imprime ni archiva.
$cfg = ((Invoke-Compose -Arguments @('config', '--format', 'json')) | Out-String | ConvertFrom-Json)
if ($cfg.name -ne $ProjectName) { throw 'El proyecto resuelto no coincide con la instancia seleccionada.' }
if ($cfg.services.backend.environment.DB_HOST -ne 'db' -or $cfg.services.backend.environment.SPRING_PROFILES_ACTIVE -ne 'prod' -or $cfg.services.backend.environment.APP_DEMO_SEED -ne 'false') {
    throw 'Se requiere la configuracion empresarial local: DB_HOST=db, perfil prod y datos demo desactivados.'
}
$dbUser = [string]$cfg.services.db.environment.POSTGRES_USER
$dbName = [string]$cfg.services.db.environment.POSTGRES_DB
if ($dbUser -notmatch '^[a-zA-Z_][a-zA-Z0-9_]{0,62}$' -or $dbName -notmatch '^[a-zA-Z_][a-zA-Z0-9_]{0,62}$') {
    throw 'Use nombres de base y usuario formados por letras, numeros y guion bajo (hasta 63 caracteres).'
}
$running = @((Invoke-Compose -Arguments @('ps', '--services', '--status', 'running')) | ForEach-Object { ([string]$_).Trim() })
if ($running -notcontains 'db') { throw 'La base de datos seleccionada debe estar en ejecucion.' }
$backendId = ((Invoke-Compose -Arguments @('ps', '--all', '--quiet', 'backend')) | Out-String).Trim()
if (-not $backendId -or $backendId -match '\s') { throw 'No se encontro un unico contenedor backend de esta instancia.' }
$backend = @((Invoke-Docker -Arguments @('inspect', $backendId)) | Out-String | ConvertFrom-Json)[0]
if ($backend.Config.Labels.'com.docker.compose.project' -ne $ProjectName) { throw 'El backend pertenece a otra instancia.' }
$mounts = @($backend.Mounts | Where-Object { $_.Destination -eq '/app/data/files' -and $_.Type -eq 'volume' })
if ($mounts.Count -ne 1) { throw 'No se encontro el volumen persistente de documentos de esta instancia.' }
$filesVolume = [string]$mounts[0].Name
$volumeInfo = @((Invoke-Docker -Arguments @('volume', 'inspect', $filesVolume)) | Out-String | ConvertFrom-Json)[0]
if ($volumeInfo.Labels.'com.docker.compose.project' -ne $ProjectName) { throw 'El volumen de documentos pertenece a otra instancia.' }
$tableCount = ((Invoke-Compose -Arguments @('exec', '-T', 'db', 'psql', '-U', $dbUser, '-d', $dbName, '-v', 'ON_ERROR_STOP=1', '-tAc', "select count(*) from pg_tables where schemaname='public';")) | Out-String).Trim()
$hasSchema = ((Invoke-Compose -Arguments @('exec', '-T', 'db', 'psql', '-U', $dbUser, '-d', $dbName, '-v', 'ON_ERROR_STOP=1', '-tAc', "select case when to_regclass('public.flyway_schema_history') is not null and to_regclass('public.app_users') is not null then 1 else 0 end;")) | Out-String).Trim()
if ([int]$tableCount -lt 20 -or $hasSchema -ne '1') { throw 'La base seleccionada no contiene el esquema completo del ERP.' }

New-Item -ItemType Directory -Force -Path $Destination | Out-Null
$destinationPath = (Resolve-Path -LiteralPath $Destination).Path
if ($destinationPath.Contains(',')) { throw 'La ruta de destino no puede contener comas (restriccion de --mount de Docker).' }
$stamp = [DateTime]::UtcNow.ToString('yyyyMMddTHHmmssZ')
$nonce = [guid]::NewGuid().ToString('N')
$stage = Join-Path $destinationPath ('.ng-backup-stage-' + $nonce)
New-Item -ItemType Directory -Path $stage | Out-Null
$containerDump = '/tmp/ng-enterprise-' + $nonce + '.dump'
$resume = @()
$completed = $false
try {
    $resume = @('frontend', 'backend') | Where-Object { $running -contains $_ }
    if (@($resume).Count -gt 0) {
        Write-Host "Pausando la aplicacion de $ProjectName para respaldar datos y documentos consistentes."
        Invoke-Compose -Arguments (@('stop') + $resume) | Out-Null
    }
    # pg_dump escribe dentro del contenedor para evitar redireccion binaria de PowerShell 5.
    Invoke-Compose -Arguments @('exec', '-T', 'db', 'pg_dump', '-U', $dbUser, '-d', $dbName, '--format=custom', '--no-owner', '--no-privileges', '--file', $containerDump) | Out-Null
    Invoke-Compose -Arguments @('exec', '-T', 'db', 'pg_restore', '--list', $containerDump) | Out-Null
    $dumpPath = Join-Path $stage 'database.dump'
    Invoke-Compose -Arguments @('cp', ('db:' + $containerDump), $dumpPath) | Out-Null
    if ((Get-Item -LiteralPath $dumpPath).Length -lt 1000) { throw 'El respaldo de PostgreSQL esta vacio o incompleto.' }
    Invoke-Docker -Arguments @('run', '--rm', '--network', 'none', '--mount', "type=volume,src=$filesVolume,dst=/source,readonly", '--mount', "type=bind,src=$stage,dst=/backup", 'postgres:16-alpine', 'sh', '-c', 'cd /source && tar -czf /backup/files.tar.gz .') | Out-Null
    $archivePath = Join-Path $stage 'files.tar.gz'
    if (-not (Test-Path -LiteralPath $archivePath -PathType Leaf)) { throw 'No se genero el archivo de documentos.' }
    Invoke-Docker -Arguments @('run', '--rm', '--network', 'none', '--mount', "type=bind,src=$stage,dst=/backup,readonly", 'postgres:16-alpine', 'tar', '-tzf', '/backup/files.tar.gz') | Out-Null
    $manifest = [ordered]@{
        format_version = 1
        created_at_utc = [DateTime]::UtcNow.ToString('o')
        project = $ProjectName
        database = $dbName
        database_format = 'pg_dump-custom'
        database_sha256 = (Get-FileHash -Algorithm SHA256 -LiteralPath $dumpPath).Hash.ToLowerInvariant()
        files_sha256 = (Get-FileHash -Algorithm SHA256 -LiteralPath $archivePath).Hash.ToLowerInvariant()
        integrity_verified = $true
        restore_tested = $false
    }
    $manifest | ConvertTo-Json | Set-Content -Encoding UTF8 -LiteralPath (Join-Path $stage 'manifest.json')
    $name = $ProjectName + '_full_' + $stamp + '_' + $nonce.Substring(0, 8) + '.zip'
    $zip = Join-Path $destinationPath $name
    Compress-Archive -LiteralPath $dumpPath, $archivePath, (Join-Path $stage 'manifest.json') -DestinationPath $zip -CompressionLevel Optimal
    $zipItem = Get-Item -LiteralPath $zip
    $zipHash = (Get-FileHash -Algorithm SHA256 -LiteralPath $zip).Hash.ToLowerInvariant()
    ($zipHash + '  ' + $name) | Set-Content -Encoding ASCII -LiteralPath ($zip + '.sha256')
    # Registra integridad, no una restauracion. Los valores interpolados son hex, cifras o nombres validados.
    $registerSql = "insert into system_backup_history(filename,size_bytes,sha256,status,created_by,created_at,verified_at,notes) values ('$name',$($zipItem.Length),'$zipHash','VERIFIED','backup-enterprise',now(),now(),'Paquete PostgreSQL y documentos; integridad verificada; restauracion pendiente.');"
    try {
        Invoke-Compose -Arguments @('exec', '-T', 'db', 'psql', '-U', $dbUser, '-d', $dbName, '-v', 'ON_ERROR_STOP=1', '-c', $registerSql) | Out-Null
    } catch {
        Write-Warning 'El paquete se creo, pero no se pudo registrar en el historial del ERP. Revise el historial antes de declarar un backup reciente.'
    }
    $completed = $true
    Write-Host "Copia integral creada: $zip"
    Write-Host 'La integridad del paquete fue comprobada. Falta probar su restauracion en una instancia aislada.'
} finally {
    try { Invoke-Compose -Arguments @('exec', '-T', 'db', 'rm', '-f', $containerDump) | Out-Null } catch { Write-Warning 'No se pudo retirar el archivo temporal dentro del contenedor de base de datos.' }
    Remove-Item -LiteralPath $stage -Recurse -Force -ErrorAction SilentlyContinue
    if (@($resume).Count -gt 0) {
        try { Invoke-Compose -Arguments (@('start') + $resume) | Out-Null }
        catch { Write-Warning "No se pudo reanudar toda la aplicacion $ProjectName. Compruebe sus servicios y reanudelos antes de volver a operar."; throw }
    }
    if (-not $completed) { Write-Warning 'El respaldo no termino correctamente. No use los archivos parciales como copia verificada.' }
}

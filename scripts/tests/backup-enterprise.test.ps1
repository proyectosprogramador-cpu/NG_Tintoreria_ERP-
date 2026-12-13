# Pruebas de control de flujo con Docker simulado. No requieren daemon ni acceso a datos.
Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
$backupScript = Join-Path (Split-Path -Parent $PSScriptRoot) 'backup-enterprise.ps1'
$root = Join-Path ([IO.Path]::GetTempPath()) ('ng-backup-test-' + [guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $root | Out-Null
$envFile = Join-Path $root '.env.fixture'
$composeFile = Join-Path $root 'compose.fixture.yml'
'TEST=fixture' | Set-Content -LiteralPath $envFile
'services: {}' | Set-Content -LiteralPath $composeFile
$global:BackupTestCalls = [Collections.Generic.List[string]]::new()
$global:BackupTestScenario = 'success'
$global:LASTEXITCODE = 0

function Assert-True([bool]$Condition, [string]$Message) {
    if (-not $Condition) { throw ('TEST FAILED: ' + $Message) }
}

function global:docker {
    $a = @($args | ForEach-Object { [string]$_ })
    $global:LASTEXITCODE = 0
    $global:BackupTestCalls.Add(($a -join '|'))
    if ($a[0] -eq 'compose') {
        $op = @($a[7..($a.Count - 1)])
        switch ($op[0]) {
            'config' {
                $profile = if ($global:BackupTestScenario -eq 'demo-profile') { 'demo' } else { 'prod' }
                @{name='ng-fixture';services=@{db=@{environment=@{POSTGRES_USER='fixture_user';POSTGRES_DB='fixture_db'}};backend=@{environment=@{DB_HOST='db';SPRING_PROFILES_ACTIVE=$profile;APP_DEMO_SEED='false'}}}} | ConvertTo-Json -Depth 8 -Compress
                return
            }
            'ps' {
                if ($op -contains '--services') { 'db'; 'backend'; 'frontend' } else { 'fixture-backend-id' }
                return
            }
            'stop' { return }
            'start' { return }
            'exec' {
                if ($op -contains 'pg_dump' -and $global:BackupTestScenario -eq 'dump-failure') { $global:LASTEXITCODE=1; return }
                if ($op -contains 'psql') {
                    if ($op[-1] -match '^select count') { '80' }
                    elseif ($op[-1] -match '^select case') { '1' }
                }
                return
            }
            'cp' { [IO.File]::WriteAllBytes($op[-1], [byte[]](1..255)*8); return }
        }
    }
    if ($a[0] -eq 'inspect') {
        $project = if ($global:BackupTestScenario -eq 'wrong-backend') { 'another-project' } else { 'ng-fixture' }
        @(@{Config=@{Labels=@{'com.docker.compose.project'=$project}};Mounts=@(@{Destination='/app/data/files';Type='volume';Name='ng-fixture_files'})}) | ConvertTo-Json -Depth 8 -Compress
        return
    }
    if ($a[0] -eq 'volume') {
        $project = if ($global:BackupTestScenario -eq 'wrong-volume') { 'another-project' } else { 'ng-fixture' }
        @(@{Labels=@{'com.docker.compose.project'=$project}}) | ConvertTo-Json -Depth 8 -Compress
        return
    }
    if ($a[0] -eq 'run') {
        if ($a -contains 'cd /source && tar -czf /backup/files.tar.gz .') {
            $bind = @($a | Where-Object { $_ -like 'type=bind,src=*,dst=/backup' })[0]
            $stageDir = $bind.Substring('type=bind,src='.Length).Replace(',dst=/backup','')
            [IO.File]::WriteAllBytes((Join-Path $stageDir 'files.tar.gz'), [byte[]](1..100))
        }
        return
    }
    throw ('Unexpected Docker mock call: ' + ($a -join ' '))
}

try {
    foreach ($scenario in @('success', 'dump-failure', 'wrong-backend', 'wrong-volume', 'demo-profile')) {
        $global:BackupTestScenario = $scenario
        $global:BackupTestCalls.Clear()
        $destination = Join-Path $root $scenario
        $failed = $false
        try {
            & $backupScript -EnvironmentFile $envFile -ProjectName ng-fixture -Destination $destination -ComposeFile $composeFile
        } catch { $failed = $true }
        $calls = @($global:BackupTestCalls)
        if ($scenario -eq 'success') {
            Assert-True (-not $failed) 'A valid fixture should create a complete backup.'
            $zips = @(Get-ChildItem -LiteralPath $destination -Filter '*.zip')
            Assert-True ($zips.Count -eq 1) 'Exactly one package should exist.'
            $extract = Join-Path $root 'extracted'
            Expand-Archive -LiteralPath $zips[0].FullName -DestinationPath $extract
            $manifest = Get-Content -Raw -LiteralPath (Join-Path $extract 'manifest.json') | ConvertFrom-Json
            Assert-True ($manifest.integrity_verified -and -not $manifest.restore_tested) 'Integrity must not imply a successful restore.'
            Assert-True ($manifest.database_sha256 -eq (Get-FileHash -LiteralPath (Join-Path $extract 'database.dump')).Hash.ToLowerInvariant()) 'Database checksum must match.'
            Assert-True ($manifest.files_sha256 -eq (Get-FileHash -LiteralPath (Join-Path $extract 'files.tar.gz')).Hash.ToLowerInvariant()) 'Document checksum must match.'
            Assert-True (@($calls | Where-Object { $_ -match '\|start\|frontend\|backend$' }).Count -eq 1) 'Running app services should resume once.'
        } elseif ($scenario -eq 'dump-failure') {
            Assert-True $failed 'A failed pg_dump must fail the backup.'
            Assert-True (@($calls | Where-Object { $_ -match '\|start\|frontend\|backend$' }).Count -eq 1) 'Services must resume after pg_dump fails.'
            Assert-True (@(Get-ChildItem -LiteralPath $destination -Force).Count -eq 0) 'Failure must remove staging and leave no verified package.'
        } else {
            Assert-True $failed ('Unsafe fixture must be rejected: ' + $scenario)
            Assert-True (@($calls | Where-Object { $_ -match '\|stop\|' -or $_ -match '\|pg_dump\|' }).Count -eq 0) 'Isolation failures must precede mutations.'
        }
        Write-Host ('PASS backup control flow: ' + $scenario)
    }
} finally {
    Remove-Item -Path Function:\docker -ErrorAction SilentlyContinue
    Remove-Item -LiteralPath $root -Recurse -Force -ErrorAction SilentlyContinue
    Remove-Variable BackupTestCalls, BackupTestScenario -Scope Global -ErrorAction SilentlyContinue
}

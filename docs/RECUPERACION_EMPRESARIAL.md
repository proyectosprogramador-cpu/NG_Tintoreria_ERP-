# Ensayo de recuperación de la instancia empresarial

## Alcance

Este procedimiento usa los paquetes creados por `scripts/backup-enterprise.ps1`: `database.dump`, `files.tar.gz` y `manifest.json`, más el archivo externo `.zip.sha256`. Se ejecuta en una **instancia nueva y aislada**. No modifica el servidor de empresa ni sus volúmenes.

Una prueba sobre el mismo servidor ayuda a validar el contenido. Para comprobar recuperación ante pérdida del servidor, repetirla en otro equipo autorizado. Los respaldos contienen datos de empresa: mantener su acceso restringido y una copia externa protegida.

## 1. Verificar el paquete

1. Elegir un paquete completo y su archivo SHA-256. Comparar `Get-FileHash -Algorithm SHA256` con ese valor antes de extraer.
2. Extraerlo en una carpeta privada vacía. Revisar que solo incluya los tres nombres esperados y no ejecutar su contenido.
3. Abrir `manifest.json`; exigir `format_version=1` y `database_format=pg_dump-custom`.
4. Comparar los SHA-256 de `database.dump` y `files.tar.gz` con `database_sha256` y `files_sha256`. Si un valor difiere, detenerse y obtener otra copia.

Estas comprobaciones detectan corrupción del paquete; la prueba funcional sucede después.

## 2. Crear el destino separado

Copiar `deploy/enterprise.env.example` a `.env.restore`. Completar credenciales de ensayo y usar:

```dotenv
ERP_INSTANCE_NAME=ng-tintoreria-restauracion
ERP_PORT=8091
ERP_BIND_ADDRESS=127.0.0.1
ERP_PUBLIC_BASE_URL=http://localhost:8091
COPILOT_NOTIFY_ENABLED=false
COPILOT_NOTIFY_DRY_RUN=true
```

No copiar claves reales de API, SMTP, WhatsApp ni proveedores fiscales. Usar el código y la versión de PostgreSQL compatibles con el respaldo antes de evaluar una actualización.

En una consola PowerShell, desde la raíz del repositorio:

```powershell
$restoreProject = 'ng-tintoreria-restauracion'
$restoreCompose = @('compose', '--env-file', '.env.restore', '--project-name', $restoreProject, '--file', 'compose.enterprise.yml')
docker @restoreCompose config --quiet
docker @restoreCompose ps --all
```

Si el proyecto ya tiene contenedores o volúmenes con datos, **no continuar**. Seleccionar otro nombre de proyecto nuevo; no vaciar los anteriores. Confirmar también que no sea el nombre de la instancia empresarial.

```powershell
docker @restoreCompose build
docker @restoreCompose up -d db
docker @restoreCompose ps
```

Esperar a que `db` esté saludable. Todavía no iniciar el backend, porque ejecutaría migraciones y la creación del administrador antes de importar.

## 3. Restaurar PostgreSQL

Usar el usuario y nombre de base definidos en `.env.restore`; los siguientes nombres corresponden al ejemplo.

```powershell
docker @restoreCompose cp C:\Recuperacion\database.dump db:/tmp/restore.dump
docker @restoreCompose exec -T db pg_restore --list /tmp/restore.dump
docker @restoreCompose exec -T db pg_restore --exit-on-error --no-owner --no-privileges -U ngerp_empresa -d ng_tintoreria_empresa /tmp/restore.dump
```

Exigir código de salida cero. El procedimiento no usa `--clean` ni borra una base existente: si aparecen conflictos de objetos, detenerse y verificar que el destino era nuevo.

El respaldo incluye usuarios, contraseñas cifradas y sesiones de la empresa. Mantener el ensayo accesible solo a personal autorizado. El JWT de ensayo debe ser diferente, por lo que los tokens emitidos por producción no deben reutilizarse. El administrador de bootstrap no sustituye a los usuarios restaurados.

## 4. Restaurar documentos en su volumen separado

Crear el contenedor backend sin iniciarlo; esto permite identificar exactamente su volumen de documentos:

```powershell
docker @restoreCompose create backend
$restoreBackend = (docker @restoreCompose ps --all --quiet backend).Trim()
docker inspect $restoreBackend
```

En `Mounts`, localizar el volumen cuyo `Destination` es `/app/data/files`. Comprobar que las etiquetas del contenedor y del volumen pertenecen a `ng-tintoreria-restauracion`. **No seleccionar por parecido del nombre** ni usar un volumen de la empresa.

Montar ese volumen nuevo en un contenedor temporal y extraer `files.tar.gz` en su raíz. Ejemplo, sustituyendo la ruta y el nombre por los ya verificados:

```powershell
$restoreFilesVolume = 'ng-tintoreria-restauracion_enterprise_files'
$restoreArchiveDir = 'C:\Recuperacion'
docker volume inspect $restoreFilesVolume
docker run --rm --network none --mount "type=volume,src=$restoreFilesVolume,dst=/target" --mount "type=bind,src=$restoreArchiveDir,dst=/backup,readonly" postgres:16-alpine sh -c 'cd /target && tar -xzf /backup/files.tar.gz'
```

Detenerse ante un error. No eliminar archivos de ningún volumen para resolver un conflicto. Comprobar que el usuario del backend pueda leer y escribir sus archivos restaurados sin abrir permisos a todos los usuarios.

## 5. Arrancar y validar

```powershell
docker @restoreCompose up -d backend frontend
docker @restoreCompose ps
```

Comprobar:

- Inicio de sesión con una cuenta autorizada, roles y rechazo de tokens del entorno real.
- Datos de clientes, pedidos, producción y saldos de inventario según el momento del respaldo.
- Apertura del logo, documentos y evidencias referenciados en la base; validar muestras de archivos grandes y pequeños.
- Integridad de los totales y relaciones de al menos un flujo completo, sin registrar documentos fiscales reales.
- Reinicio de los contenedores y persistencia de los archivos.
- Ausencia de envíos externos, notificaciones reales o escritura a la base productiva.

Registrar el paquete y hashes usados, versión de código/esquema, fecha, responsable, duración, resultado y diferencias encontradas. No marcar una restauración como exitosa solo porque `pg_restore` terminó.

Después del ensayo se puede detener ese proyecto con `docker @restoreCompose stop`. Conservar la evidencia y resolver explícitamente la retención de la copia; no eliminar datos de otras instancias.

## Límites de esta entrega

El script de copia realiza verificaciones de configuración e integridad; el procedimiento de recuperación debe ejecutarse y evidenciarse en Docker/Windows con datos de ensayo. El paquete no incluye secretos privados del host, la configuración de la VPN, TLS, tareas programadas ni los servicios de Render. Esos elementos necesitan su propia custodia y recuperación.

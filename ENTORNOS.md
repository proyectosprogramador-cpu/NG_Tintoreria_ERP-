# Entornos de NG Tintorería ERP

## Decisión para la siguiente etapa

La empresa necesita trabajar en planta cuando se interrumpe Internet y acceder desde otros lugares cuando hay conexión. La propuesta inicial usa **un servidor en planta como fuente principal de los datos**, con acceso por LAN, acceso remoto controlado y respaldos externos. La edición académica permanece separada.

Este cambio prepara la configuración. No instala un servidor, una VPN, HTTPS, respaldos programados ni la integración SUNAT. Tampoco implementa dos bases de datos que acepten cambios y se sincronicen entre sí.

| Entorno | Finalidad | Datos y configuración |
| --- | --- | --- |
| Académico en Render | Conservar la demostración sustentada | Servicios y base propios. `frontend/nginx.conf` conserva la API académica. |
| Local existente | Compatibilidad con la instalación anterior | `docker-compose.yml`, `.env` y los nombres de contenedor/volumen actuales. El frontend ahora usa `nginx.local.conf` y su backend local. |
| Ensayo empresarial | Validar actualizaciones y restauraciones | `compose.enterprise.yml`, archivo de variables privado, nombre de proyecto y puerto exclusivos. Datos sintéticos o copias autorizadas y protegidas. |
| Empresa en planta | Operación diaria, una vez aceptada | El mismo archivo empresarial con otro nombre de proyecto, claves, usuarios y volúmenes. Perfil `prod`, carga de demostración desactivada. |

Una rama Git separa el trabajo sobre el código. **Los proyectos, bases, volúmenes, usuarios y secretos separados son los que aíslan los datos.** Una nueva rama no clona ni protege por sí sola la base activa.

## Corrección del entorno local existente

El `docker-compose.yml` original conserva sus nombres y volúmenes para no desconectar instalaciones que ya tengan información. Ahora monta `frontend/nginx.local.conf` y declara `PORT=80`; las solicitudes `/api/` y `/actuator/` se dirigen al servicio `backend:8080` del mismo proyecto.

No se modifican el destino de la API en `frontend/nginx.conf` ni la forma de construir los servicios de Render. Ambos proxies admiten solicitudes de hasta 11 MB, en línea con el límite multipart del backend; cada archivo continúa sujeto a su límite de 10 MB y a límites específicos menores cuando existan.

Los accesos directos `INICIAR_*_WINDOWS.bat` y `scripts/start.ps1` siguen destinados al entorno local anterior. **No son el procedimiento de arranque empresarial**: el iniciador anterior puede generar un `.env` con perfil `demo`.

## Preparar una instancia empresarial o de ensayo

Requisitos: Docker con Compose v2, espacio para la base y los documentos, copia del código que se vaya a validar y un responsable de operación. La construcción inicial descarga imágenes y dependencias; debe terminar antes de ensayar una desconexión.

1. Copiar `deploy/enterprise.env.example` a `.env.enterprise` y completar las claves y el correo del administrador. El archivo privado está ignorado por Git.
2. Usar un `ERP_INSTANCE_NAME` exclusivo. Ejemplos: `ng-tintoreria-ensayo`, `ng-tintoreria-empresa` y `ng-tintoreria-restauracion`. No cambiar el nombre de una instancia activa como forma de actualizarla: apuntaría a otros volúmenes.
3. Crear secretos aleatorios diferentes para cada instancia. El JWT debe tener al menos 32 bytes; la contraseña del administrador debe cumplir la política del sistema y cambiarse después del primer acceso. No usar los textos del ejemplo como contraseñas.
4. Definir `ERP_PUBLIC_BASE_URL` para los enlaces de recuperación de acceso. Si se usa acceso local y remoto, planificar una URL que resuelva correctamente desde ambos lugares.
5. Validar la configuración sin imprimir los secretos:

```powershell
docker compose --env-file .env.enterprise --file compose.enterprise.yml config --quiet
```

6. En una instancia nueva de ensayo, construir e iniciar:

```powershell
docker compose --env-file .env.enterprise --file compose.enterprise.yml up -d --build
docker compose --env-file .env.enterprise --file compose.enterprise.yml ps
```

El puerto del ejemplo es `127.0.0.1:8090`; inicialmente solo se accede desde el servidor. Antes del uso por otros equipos, definir el acceso LAN/HTTPS y el cortafuegos. Para acceso remoto, configurar VPN o un acceso privado equivalente con autenticación y controles de entrada. No publicar PostgreSQL en Internet. El archivo no publica ni PostgreSQL ni el backend directamente.

El perfil `prod` y `APP_DEMO_SEED=false` están fijados en el archivo empresarial. La instalación crea el esquema y el administrador inicial; los catálogos operativos, saldos iniciales y datos de la empresa deben cargarse y verificarse como trabajo de puesta en marcha.

**Cambiar una contraseña en el archivo de variables no cambia automáticamente la contraseña de una base PostgreSQL ya inicializada.** Una rotación requiere el procedimiento coordinado sobre la base y el backend.

## Trabajo local, remoto y reconexión

| Situación | Comportamiento objetivo y verificación |
| --- | --- |
| Internet interrumpido, LAN y servidor disponibles | Cotizaciones, pedidos, recepción, producción, calidad, inventario y consultas deben funcionar contra la API local. Probar un inicio de sesión nuevo y recargar las pantallas, no solo mantener una sesión abierta. |
| Servidor o red local fuera de servicio | La operación local no estará disponible. Definir respaldo eléctrico, recuperación y procedimiento manual temporal. |
| Acceso desde otra sede con conexión en planta | Acceder al mismo servidor a través del canal remoto controlado. Los roles y auditoría deben ser los mismos que en la LAN. |
| Internet interrumpido en planta | Los usuarios externos no podrán llegar al servidor por ese enlace. Mantener operación externa durante ese corte exige otra solución, por ejemplo enlace de respaldo o una arquitectura de replicación diseñada y probada. |
| Internet restablecido | Las futuras integraciones externas deben reintentar su cola persistente sin duplicar comprobantes ni cobros. Esta cola fiscal todavía es un módulo por implementar. |

Los recursos principales del frontend se empaquetan con Vite y se sirven desde Nginx; no se detectó una dependencia de CDN para cargar la aplicación. El envío por WhatsApp, correo, proveedor fiscal y cualquier IA externa sigue requiriendo sus respectivos servicios. Un documento pendiente de envío no debe mostrarse como aceptado por SUNAT.

Las notificaciones automáticas y el LLM externo se dejan desactivados en la configuración empresarial inicial. La comprobación de salud SMTP está excluida en el backend; después se validará la recuperación de contraseñas y el envío con un servidor de correo autorizado.

## Copias y recuperación

El respaldo incluye **PostgreSQL y documentos/evidencias/logo**. Tener solamente un dump de la base no recupera los archivos físicos.

El script `scripts/backup-enterprise.ps1` selecciona explícitamente el archivo de entorno y el proyecto de Compose. Comprueba el esquema de ERP y las etiquetas del contenedor y el volumen, pausa solo los servicios de aplicación que estaban en ejecución y los reanuda al finalizar. Genera un dump en formato personalizado, un archivo de documentos, un manifiesto y un SHA-256 del paquete.

```powershell
powershell -NoProfile -File scripts\backup-enterprise.ps1 `
  -EnvironmentFile .env.enterprise `
  -ProjectName ng-tintoreria-empresa `
  -Destination D:\Respaldos\NGTintoreria
```

El nombre pasado debe corresponder a la instalación real seleccionada. Para una instalación de ensayo se usa su propio nombre y archivo. El script implica una breve interrupción de la aplicación: programarlo en un horario acordado después de medirlo.

El estado `VERIFIED` solo indica las comprobaciones de integridad del paquete. El manifiesto mantiene `restore_tested=false` y el historial indica que la restauración está pendiente. **Solo una recuperación ensayada y documentada permite afirmar que el sistema es recuperable.**

Los scripts anteriores `backup.ps1` y `restore-backup.ps1` pertenecen al Compose anterior y usan sus contenedores fijos. No deben aplicarse a la instancia empresarial. Ver [procedimiento de recuperación empresarial](docs/RECUPERACION_EMPRESARIAL.md).

Antes de operar con datos reales: fijar frecuencia y retención, una copia protegida fuera del servidor, responsable de revisión, límite de pérdida aceptable y tiempo máximo de recuperación. Medir también el tamaño y duración de los paquetes; el empaquetado ZIP de PowerShell debe revisarse cuando el volumen de documentos crezca y antes de superar los límites de la herramienta.

## Actualizaciones y evidencias de salida

- Revisar las migraciones, construir y probar primero en una copia aislada; no borrar ni reescribir migraciones aplicadas.
- Respaldar la versión y los datos antes de actualizar. Una imagen anterior no revierte por sí sola una migración de base de datos.
- Verificar ingreso por rol, circuitos completos, recepciones parciales, Kardex, reprocesos, documentos, reinicio de servicios y persistencia.
- Ensayar corte y regreso de Internet, incluyendo acceso local nuevo, operaciones pendientes y acceso remoto. Registrar las limitaciones observadas.
- Probar restauración aislada de base y archivos; registrar fecha, paquete, hashes, duración y validación funcional.
- Confirmar HTTPS, permisos, credenciales, almacenamiento, capacidad, respaldo y responsables antes de activar usuarios reales.

No ejecutar `docker compose down -v`, eliminar volúmenes ni restaurar una prueba encima de la instalación real. Esta configuración y sus pruebas estáticas no sustituyen las comprobaciones en el equipo de planta.

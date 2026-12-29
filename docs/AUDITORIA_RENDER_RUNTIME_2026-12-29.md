# Auditoría operativa de NG Tintorería ERP — 29/12/2026

**Alcance:** comprobaciones de solo lectura, sin sesión administrativa, sin crear o cambiar servicios, sin emitir comprobantes, sin ejecutar migraciones, sin cambiar datos de Qromotex.

## Resultados contrastados

- Frontend Render `ng-tintoreria-demo`: despliegue `30d848a16219cfa7dc10522391fddcc42cf8b4ad` en estado **Live**, servicio no suspendido, una instancia activa en la última hora.
- Backend Render `ng-tintoreria-api`: despliegue `5fba15007d5cfdb838fb1f6148f463727542d396` en estado **Live**, servicio no suspendido, una instancia activa en la última hora.
- PostgreSQL Render `ng-tintoreria-db`: disponible, PostgreSQL **16.16**, base `ng_tintoreria` de aproximadamente **16 MB**, último Flyway **V31**, cero migraciones fallidas.
- CPU y memoria de frontend/backend: sin picos ni degradación manifiesta durante los puntos disponibles de la última hora. Backend alrededor de 405 MB, frontend alrededor de 10,6 MB. Estas mediciones no sustituyen indicadores de salud a largo plazo.
- PostgreSQL: conexiones activas y **cero deadlocks registrados** en las estadísticas revisadas.
- Tráfico: los indicadores HTTP de Render consultados son escasos; no permiten estimar disponibilidad histórica ni porcentaje de errores. La consulta de logs del frontend devolvió **503 de la plataforma de logs** y no permitió una auditoría de excepciones.
- **Prueba externa HTTPS por GitHub Actions #52580675144 — SUCCESS:** portada HTTP 200, JS generado HTTP 200, salud Spring Boot `UP`, versión `0.13.2-R2` concordante en API y proxy web; rutas privadas sin token devuelven 401: `/api/auth/me`, `/api/system/status`, `/api/clients`, `/api/finance/accounts` y `/api/hr/employees`.
- **No se ha probado login real**, ni flujo transaccional end-to-end con un rol autenticado, ni envío de correo/WhatsApp, ni operaciones bancarias o SUNAT. Es incorrecto declarar “todas las funciones probadas” solo por el diagnóstico HTTP.

## Hallazgo importante de respaldos

Consulta de `system_backup_history` en PostgreSQL:
- Copias registradas: **0**.
- Último respaldo registrado: **sin fecha**.
- Última verificación registrada: **sin fecha**.
- Última restauración registrada: **sin fecha**.

Esto **no significa** que Render no conserve snapshots o backups administrados fuera del ERP. Solo indica que **no existe evidencia de respaldo/restauración en el historial del ERP** consultado. No se debe asumir que un historial vacío prueba pérdida de datos.

Antes de Go-Live financiero o de una nueva tintorería:
1. Identificar la política y retención actual de backups gestionados por Render de la base PostgreSQL. Confirmarla en el panel de Render o contrato del plan vigente.
2. Inventariar dónde se almacenan logos, evidencias y documentos y si el backend tiene **disco persistente** asociado. La API de consulta del servicio no confirmó la existencia de un disco; el código usa `/app/data/files` como ruta, que por sí sola no garantiza persistencia.
3. Generar un respaldo independiente completo, verificando el archivo y la versión Flyway antes de restaurar en ambiente aislado. **No restaurar sobre producción**.
4. Realizar una restauración de prueba **de base y archivos**, con usuario limitado y documento de evidencia. Validar logins, trazabilidad, pedidos, versiones documentales y hashes.
5. Definir objetivos de tiempo y pérdida de datos (RTO/RPO), frecuencia de respaldo, responsables, alertas y procedimiento de recuperación.
6. Registrar aceptación del responsable de la empresa antes de habilitar V32+.

## Estado del desarrollo pendiente

- Código de Finanzas y Tesorería **V32–V38**, Gestión de Personal **V39**, configuración empresarial **V40**: ramas/PR en borrador, **no desplegados** en Render. La base activa sigue V31.
- La instalación de Qromotex tiene declarado **Régimen Especial (RER)** según el usuario; el régimen debe validarse con el contador y no es una opción global para todas las empresas.
- El PR #12 (fundamentos contables) aparece con **conflicto de integración** respecto de la rama `cloud-full`, después de las actualizaciones visuales recientes. Debe reconciliarse preservando catálogo y rutas antes de cualquier migración productiva.
- El PR #24 es una **plantilla** de recursos aislados para nuevas tintorerías. Las pruebas YAML y build pasaron, pero no se aprovisionó una empresa adicional ni se probó el flujo completo en un cliente nuevo.

## Monitoreo repetible

En una rama de revisión se preparó:

```powershell
py scripts/render/check_live_runtime.py
```

El script solo usa bibliotecas estándar Python y comprobaciones GET HTTPS: web principal, bundle JS, health, concordancia API/proxy y 401 sin sesión. Está restringido a los dos dominios conocidos de Render. GitHub Actions puede ejecutarlo en runner aislado sin credenciales. **No realizarlo con tokens reales ni usarlo para registrar operaciones.**

### Estado general

- **Operación HTTP pública y PostgreSQL: verificados y operativos** en el momento de la revisión.
- **Seguridad anónima de rutas seleccionadas: verificada** (401).
- **Restauración de backups, persistencia de archivos, sesiones reales y todas las transacciones: pendientes de evidencia**, no declarar “Go-Live integral” hasta completarlas.

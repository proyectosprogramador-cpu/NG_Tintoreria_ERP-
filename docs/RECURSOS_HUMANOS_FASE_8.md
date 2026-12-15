# Gestión de Personal — Fase 8 (NG Tintorería ERP)

## Propósito y límites

Base funcional de Recursos Humanos para una tintorería industrial: fichas de trabajadores, cargos y áreas, turnos, contratos, asistencia e incidencias con aprobación. **Sin cálculo de planillas ni remuneraciones**, sin boletas de pago, AFP/ONP, EsSalud, CTS, vacaciones devengadas, gratificaciones, PLAME o T-Registro. Las clasificaciones de contratos y ausencias son administrativas y no determinan por sí mismas el régimen jurídico aplicable.

La instalación actual es **una empresa por instancia/base de datos**. El selector empresarial del frontend de Render es una demostración ficticia: no cambia el `company_id` del servidor y no proporciona aislamiento multiempresa real. Los datos personales de RR. HH. necesitan medidas de acceso y conservación específicas.

## Migración V39

- `hr_positions`: catálogo de cargos y áreas.
- `hr_employees`: ficha, documento, cargo, fecha de ingreso y estado. Único por tipo/número de documento; la desactivación no elimina historial.
- `hr_shifts`: turnos con hora inicial/final y descanso. No infiere horas extra ni cálculo remunerativo.
- `hr_contracts`: registros de contratos; un solo contrato administrativo activo por trabajador. Los históricos se conservan.
- `hr_attendance`: un registro por trabajador/día con estado, horas y autor de registro. Ausencias/descansos no admiten horas de marcación.
- `hr_incidents`: tardanzas, ausencias, permisos, vacaciones y observaciones; revisión con justificación, autor y fecha. No genera descuentos ni provisiones.

Permisos: `HR_READ`, `HR_WRITE`, `HR_ATTENDANCE_WRITE`, `HR_INCIDENT_WRITE`, `HR_INCIDENT_REVIEW`, concedidos a ADMIN/HR. Ningún otro rol recibe acceso por defecto. Las rutas HR emplean `@PreAuthorize` y `AuditService`. Revisar acceso, retención y minimización de datos personales antes de habilitar en producción.

## Flujo esperado

1. Configurar cargos y áreas.
2. Crear fichas de trabajadores.
3. Configurar horarios/turnos (si procede).
4. Registrar un contrato administrativo; no crear otro vigente mientras el anterior siga activo.
5. Registrar una asistencia por trabajador y día; los duplicados se rechazan.
6. Registrar una incidencia y revisar/aprobar/rechazar con justificación. Una decisión final no puede cambiarse silenciosamente.
7. Cerrar contrato antes de desactivar al trabajador; conservar el historial.

## Pruebas y criterios de aceptación

- Flyway V1–V39 sobre PostgreSQL 16 en un esquema temporal, sin modificar Render.
- Alta y unicidad de documento de trabajador; validaciones de fechas, correo y campos.
- Un solo contrato activo y desactivación controlada.
- Asistencia obligatoria con marcación para PRESENT; rechazo de duplicado por día.
- Revisión de incidencias irreversible y auditada.
- Cero asientos de mayor o documentos de planilla creados por RR. HH.
- Navegación solo HR_READ; acciones protegidas por permisos específicos.
- Pruebas React/TypeScript y Playwright con API ficticia sin exposición de empleados reales.

## Publicación y reusabilidad

Este PR **depende de la rama de Finanzas V32–V38**. No fusionar V39 directamente en `cloud-full` con PostgreSQL productivo V31: primero se debe consolidar el orden de migraciones, resolver conflictos de la demo multiempresa ya publicada, confirmar respaldo/restauración, RLS/roles si se adopta SaaS y ejecutar aceptación con responsables. Alternativamente, preparar una versión independiente de RR. HH. reordenando cuidadosamente migraciones pendientes antes de cualquier aplicación en producción.

Para distintas tintorerías: utilizar por ahora una **instancia y base separadas por cliente** con configuración y usuarios propios; no habilitar multi-tenant con el simple selector visual de demo.

**Siguiente incremento:** documentos laborales controlados, historial de cambios por trabajador y políticas de privacidad. El cálculo de planillas exige régimen laboral y reglas aprobadas por especialista.

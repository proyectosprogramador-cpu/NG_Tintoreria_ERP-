# NG Tintorería ERP — Configuración real y despliegue para múltiples tintorerías

**Estado de esta entrega:** implementación V40 para una instalación por empresa (single-company), no un SaaS multiempresa. El selector de empresas de Render es solo una demostración visual. Las fases financieras V32–V38 y RR. HH. V39 siguen en revisión; la BD de Render continúa en V31.

## Objetivo

Usar el mismo repositorio/código para diferentes clientes sin compartir ni filtrar los datos de clientes, trabajadores, órdenes, inventarios, finanzas, archivos, reportes, auditorías o claves.

Cada tintorería debe tener **identidad, usuarios, configuración y datos propios**. Cambiar RUC o nombre comercial en la instalación actual no convierte la BD compartida en una BD multiempresa.

## Qué incorpora V40

- `erp_installation_configuration`: **una única fila por instalación** (restricción `id=1`). `installation_key` identifica internamente el despliegue pero NO es una barrera de aislamiento entre empresas.
- Régimen tributario declarado (`UNCONFIRMED`, `RMT`, `GENERAL`, `RER`, `OTHER`), régimen laboral declarado (`UNCONFIRMED`, `GENERAL`, `MICRO`, `SMALL`, `OTHER`) y plan contable declarado (`UNCONFIRMED`, `PCGE`, `CUSTOM`).
- Referencias de validación por contador y especialista laboral, referencia de saldos iniciales y observaciones. **No almacenar contraseñas SOL, claves bancarias o datos de trabajadores en estas observaciones.**
- Estados de configuración `DRAFT` y `REVIEW_REQUESTED`. Una revisión solicitada **no equivale a una aprobación jurídica/tributaria**.
- Historial de cambios versionado, usuario/fecha y protección optimista frente a dos ediciones concurrentes.
- `COMPANY_CONFIG_READ/WRITE/REVIEW`: permisos concedidos solamente a `ADMIN`. Los roles de finanzas o personal no obtienen automáticamente permiso de edición.
- `/api/company/installation`, `/readiness`, `/history`, `/request-review`: solo consulta o declaración. No existe endpoint de activación real.
- Las columnas `tenant_mode='SINGLE_COMPANY'`, `module_activation_status='LOCKED'`, `fiscal_issuance_status='DISABLED'` y `payroll_calculation_status='DISABLED'` **no permiten activación por esta API**.
- Defensa adicional: filtro de servidor que responde **HTTP 423** para `/api/finance/**` y `/api/hr/**` hasta que se implemente y apruebe el flujo real de habilitación. No basta con ocultar menús.

## Procedimiento de instalación de una nueva tintorería en Render

1. Crear el servicio o proyecto para el cliente usando la **misma versión aprobada** del repositorio. No compartir la URL administrativa ni credenciales del cliente anterior.
2. Crear **PostgreSQL independiente**, con usuario/contraseña y cadena JDBC únicos por cliente. Nunca apuntar dos clientes al mismo `DATABASE_URL`/BD productiva.
3. Crear backend Spring Boot independiente y conectarlo solo a la BD del cliente. Generar secreto JWT propio, dominios/orígenes permitidos propios y contraseñas iniciales temporales (cambio obligatorio).
4. Crear frontend independiente y configurar su proxy `/api` al backend correcto; un cliente no debe poder consultar la API de otro. Considerar dominio comercial único por cliente.
5. Configurar almacenamiento persistente de logos/archivos independiente. No compartir carpetas, buckets ni claves de acceso entre clientes. Las copias y la restauración también son por cliente.
6. Migrar una **BD vacía** con Flyway; revisar historial y respaldar antes de cada salto. No copiar tablas, pedidos, trabajadores, usuarios o datos financieros de otra empresa para “clonar” el sistema.
7. Configurar datos legales de la empresa en el módulo actual `Datos de la empresa`. Registrar régimen tributario y laboral preliminar en `Configuración y activación`, adjuntar referencias y solicitar revisión. Estos datos **no activan** comprobantes ni planillas.
8. Revisar usuarios, roles, listas de precios, servicios industriales, máquinas, almacenes, políticas de aprobación, saldos de apertura y controles. Probar aislamiento con dos usuarios y dos instalaciones distintas.
9. Verificar copia de seguridad **y una restauración completa de base y archivos** en un entorno aislado. Hacer pruebas de recepción, producción, despacho, costos, trazabilidad y cierre en datos de prueba.
10. Solo después de aceptación documentada, desarrollar y autorizar por separado la habilitación técnica de cada módulo. **SUNAT** requerirá modalidad/serie/certificados/credenciales y comprobación legal que corresponda. **Planillas** requiere régimen laboral y cálculos aprobados por especialista.

## Reglas importantes de seguridad

- El frontend no puede decidir por sí solo el estado `ACTIVE`, `PILOT` ni `ENABLED` de un módulo. El servidor debe rechazar operaciones no autorizadas.
- La configuración de régimen es una **declaración administrativa**, no un motor tributario ni una verificación en SUNAT.
- Las estructuras financieras y de RR. HH. existentes **aún no contienen `tenant_id`** de aislamiento multiempresa. No permitir acceso compartido por RUC o selector visual.
- Mantener el código, migraciones y CI versionados; realizar copias independientes previas a actualizar cada cliente.
- Evitar exponer DNI, cuentas y contratos en capturas públicas. Usar datos sintéticos para las demos.
- El filtro HTTP 423 se mantendrá aunque se fusionen las tablas V32–V40; se retirará/reemplazará únicamente con una **autorización operativa server-side probada**, previa confirmación humana.

## Pruebas de esta entrega

1. PostgreSQL V1–V40 en esquema temporal: configuración inicial bloqueada, actualización con versión, revisión solo con identidad/sustentos, historial y rechazo de cambios desactualizados.
2. Java: asegurar que el bloqueo 423 impide llamadas a `/api/finance/**` y `/api/hr/**`, pero no afecta Ventas, Almacén ni Configuración.
3. React/Playwright con datos ficticios: guardar borrador, solicitar revisión y verificar que los módulos sigan bloqueados; usuario sin permisos no puede escribir.
4. Verificar que Render no recibe V40 hasta resolver las dependencias V32–V39 y el checklist de preproducción.

## Siguiente decisión arquitectónica

**Recomendado para las primeras tintorerías clientes:** un despliegue por empresa con base de datos separada. Permite comercializar el software compartiendo las actualizaciones de código sin mezclar datos. Un SaaS multiempresa real requerirá migración de llaves, constraints, API, seguridad, almacenamiento, reportes y procesos en todas las tablas (y pruebas de aislamiento), no solo la tabla de configuración.

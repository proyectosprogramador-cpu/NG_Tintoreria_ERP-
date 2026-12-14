# NG Tintorería ERP — Demostración web, configuración y despliegue multiempresa

Fecha: 13 de diciembre de 2026 (propuesta técnica). Plataforma operativa actual: React + Spring Boot + PostgreSQL en Render.

## 1. Qué se ha implementado ahora

La ruta administrativa **Inicio → Demo empresarial** presenta ejemplos ficticios y configuraciones temporales de distintas tintorerías, con pantallas informativas para Contabilidad, Cajas/Bancos, Letras, Planillas, comprobantes y guías. Se puede cambiar la empresa ilustrativa y navegar módulos sin realizar ninguna solicitud al backend financiero.

**Límites importantes:**
- La demo es exclusivamente **frontend**; los cambios no se persisten, no se envían por API ni alteran la empresa de Render.
- No hay datos de trabajadores/clientes reales, RUC válidos, credenciales SOL, bancos conectados, XML ni CDR.
- Las funciones financieras (V32–V38) permanecen en **PR independientes de borrador** y **no se despliegan** solo por habilitar una vista previa.
- La demo no habilita roles, facturación ni reglas de impuestos/sueldos. Elegir un régimen en el formulario solo cambia texto local y no valida la elegibilidad.
- Seleccionar otra “empresa” muestra **otra colección sintética**, no un inquilino real.

## 2. Modelo comercial/operativo previsto

La solución se proyecta como **producto parametrizable para varias tintorerías industriales**, no como una única base de datos compartida que cambia de razón social. Cada empresa necesita:
- Identidad: razón social, RUC verificado, nombre comercial, sede, actividad, logo y direcciones.
- Moneda de operación, listas de precios, unidades, máquinas, almacenes, costos de planta, servicios.
- Régimen tributario vigente confirmado por contador; plan contable, cuentas, comprobantes, series y correlativos por empresa, reglas fiscales versionadas por fecha.
- Régimen laboral y contratos confirmados por especialista, trabajadores y centros de costo, políticas de asistencia, planillas y beneficios aplicables.
- Usuarios y roles propios, trazabilidad, aprobaciones, controles de seguridad y archivos; copias y recuperación individual.
- Integraciones SUNAT, bancos y transporte **deshabilitadas por defecto**, habilitadas solo tras validaciones.

## 3. Aislamiento de datos indispensable antes de dar acceso a otras empresas

La instalación actual es **single-company**. La tabla de perfil y muchas relaciones no tienen todavía `tenant_id`. **No es seguro** permitir que un usuario seleccione dos empresas reales compartiendo esta base sin rediseñarla.

Dos estrategias futuras posibles:
1. **Primera versión de venta: instancia por tintorería.** Un PostgreSQL, backend, frontend, almacenamiento de adjuntos y copias aislados por empresa. Un mismo repositorio y versiones desplegadas a cada cliente. Coste de infraestructura separado; evita migrar inmediatamente toda la BD a multi-tenant.
2. **SaaS multiempresa posterior:** `company_id/tenant_id` obligatorio en registros, sesiones y llaves; restricciones e índices compuestos, autorización de pertenencia a empresa, RLS cuando proceda, archivos bajo prefijo de empresa y consultas filtradas. Pruebas de aislamiento para cada endpoint, exportación, backup y proceso asíncrono. Migración auditada y segregación irreversible de datos.

**No se deben introducir accesos multiempresa reales mediante cambios de la UI únicamente.**

## 4. Estados de activación previstos por empresa y módulo

- **DEMO**: fichas y registros sintéticos, sin escritura real.
- **BLOQUEADO** (predeterminado): función de código pendiente o sin permisos/datos validados.
- **PILOTO**: entorno aislado con usuarios autorizados, operaciones controladas y respaldo recuperable.
- **ACTIVO**: habilitación por módulo y empresa, solo después de verificaciones técnicas, contables y legales y autorización explícita.
- **SUSPENDIDO**: conserva lectura y auditoría conforme a políticas; bloquea nuevas operaciones.

Las transiciones deberán protegerse en el **backend**, no solo con botones deshabilitados. Para facturación electrónica, aun cuando el módulo esté técnicamente activo, el envío requiere credenciales, certificado, series, modalidad y estado fiscal válidos. Para planilla, no activar cálculos hasta confirmar régimen y reglas vigentes con asesoría especializada.

## 5. Mínimos de una futura tabla de configuración

`companies(id, tenant_key, legal_name, tax_id, trade_name, fiscal_address, timezone, currency, status)`

`company_capabilities(company_id, module_key, status, enabled_by, enabled_at, audited_reason)`

`company_tax_profiles(company_id, tax_regime, valid_from, valid_to, accountant_approved_by, approved_at)`

`company_labor_profiles(company_id, labor_regime, valid_from, valid_to, verified_by, verified_at)`

`company_document_series(company_id, document_type, series, next_sequence, status)`

`user_company_membership(user_id, company_id, role, status)`

La estructura definitiva dependerá de la estrategia de aislamiento elegida. La configuración nunca debe incluir secretos en el frontend ni exponer claves SOL.

## 6. Lista de aceptación para la primera empresa real

1. Confirmar ficha RUC y régimen con contador, documentos laborales con especialista.
2. Validar plan contable, saldos de apertura, cuentas, bancos y auxiliares.
3. Probar con dos cuentas de usuario real los permisos, idempotencia, concurrencia y auditoría.
4. Verificar que documentos ficticios de la demo no aparezcan en la contabilidad o reportes reales.
5. Restaurar respaldo de BD **y archivos** en entorno separado y registrar evidencia.
6. Verificar emisión fiscal con entorno apropiado y credenciales correctas antes de habilitarla.
7. Autorizar cada módulo por separado y documentar responsable y fecha.

## 7. Siguiente implementación: Gestión de Personal

Se puede crear el módulo base de **colaboradores, puestos, contratos, turnos e incidencias** con permisos y archivos protegidos, pero sin cálculo de planilla ni obligaciones laborales hasta recibir el régimen confirmado. La demo empresarial ya presenta la vista de ejemplo correspondiente. La fase productiva debe implementarse y probarse independientemente del despliegue informativo de Render.

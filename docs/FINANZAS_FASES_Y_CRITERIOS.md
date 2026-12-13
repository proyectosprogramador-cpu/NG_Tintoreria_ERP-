# Ampliación financiera empresarial de NG Tintorería ERP

Fecha de definición: 13 de diciembre de 2026.
Desarrollo activo: `feature/finance-foundation-20261213`.
**Ámbito:** Render es la plataforma web. La instalación local se pospuso por solicitud del usuario.

## Principio fundamental

La emisión electrónica a SUNAT es una integración externa **separada** del registro contable, el manejo de cajas y bancos, cuentas por cobrar/pagar, letras y planillas. El RUC comunicado para Qromotex es `20615392392`, **pendiente de validación formal de razón social, régimen y configuración** con el contador. No se cargan claves SOL, certificados, series ni reglas tributarias definitivas.

La ampliación avanza por entregas operables, con pruebas, sin publicar accesos vacíos ni simular comunicaciones con SUNAT. Una orden de compra, factura de proveedor, recepción de insumo, compromiso y pago son hechos distintos: no duplicar asientos ni saldos.

## Fases y alcance

| Fase | Módulos | Entregables/controles | Estado |
| --- | --- | --- | --- |
| 1 | Plan de cuentas y períodos | Cuentas configurables, períodos abiertos/cerrados, autorizaciones, trazabilidad | Código inicial preparado |
| 1 | Asientos y mayor | Diario, partida doble, importes PEN, sumas por cuenta, vínculo con origen y auditoría | Código inicial preparado; reversión y mayor aún pendientes |
| 1 | Cajas y bancos | Cuentas de tesorería vinculadas a activo contable, movimientos internos con asiento, prevención de duplicados y saldos | Código inicial preparado; arqueo/conciliación pendientes |
| 2 | Cuentas por cobrar | Obligaciones internas, saldos y vencimientos de clientes, abonos parciales vinculados a tesorería | Primera implementación en PR #13; cuotas, conciliación completa y fiscalidad pendientes |
| 2 | Cuentas por pagar | Obligaciones de proveedores, vínculos con OC y pagos parciales desde caja/banco | Primera implementación en PR #13; facturas de proveedor, impuestos y anticipos pendientes |
| 2 | Tesorería avanzada | Transferencias, fondos a rendir, arqueo de caja, conciliación bancaria, diferencias de cambio | Pendiente |
| 3 | Letras | Letras por cobrar/pagar, canje, vencimientos, renovación, cobranza y cancelación sin duplicar deudas | Pendiente |
| 4 | Planillas | Trabajadores, remuneraciones, asistencia, incidencias, descuentos, beneficios, boletas de pago y asientos | Pendiente del régimen laboral y validación de cálculos |
| 5 | Comprobantes internos y fiscalidad | Registro de facturas/boletas externas, notas de crédito/débito, comprobantes electrónicos, XML y CDR | Pendiente del contador y modalidad de emisión |
| 5 | Guías y transporte | Guía de remisión remitente/transportista, traslado, vehículos, choferes, rutas y sustentos; futura emisión GRE | Pendiente de configuración SUNAT; documentos internos no son GRE |
| 5 | Tickets | Comprobantes internos de atención/caja, vouchers y documentos emitibles solo según naturaleza habilitada | Pendiente |
| 6 | Cierre, libros y gerencia | Conciliación de auxiliares, estados financieros, reportes, libros y registros aplicables | Pendiente |

## Fase 1: límites actuales
- **Solo PEN** por ahora. No se acepta conversión sin tipo de cambio verificado y registrado.
- No se fijan tasas, cuentas PCGE específicas ni tratamiento de IGV por defecto. Se configura el catálogo bajo responsabilidad contable.
- Los asientos confirmados no se pueden modificar mediante API; **falta desarrollar asientos de reversión formales** antes de habilitar un uso contable productivo.
- Los ingresos/egresos internos generan asientos transaccionales; **no hacen depósitos/transferencias en un banco real** y no sustituyen la conciliación bancaria.
- La función de impedir saldos de caja/banco negativos debe revisarse para casos legítimos de bancos con sobregiro o ajustes.
- El saldo contable de caja/banco se obtiene de movimientos creados por el módulo; es necesario validar contra el mayor y corregir cualquier operación fuera de este flujo.
- No se han habilitado comprobantes SUNAT ni automatizado facturación, guías o libros.

## Seguridad, idempotencia y trazabilidad
Permisos de consulta, configuración, registro, cierre y tesorería se otorgan inicialmente a roles FINANCE y ADMIN. Se deben probar roles reales antes del entorno empresarial.

La clave única de movimiento protege el mismo intento de un doble registro. **Todavía falta cubrir formalmente reintentos concurrentes cruzando diferentes cuentas** y un mecanismo estable de reversión con auditoría. En producción es obligatorio:
1. Registrar el documento original una vez (clave por emisor, tipo, serie y número).
2. Exigir una clave de idempotencia en los comandos financieros críticos.
3. Evitar edición o borrado de movimientos confirmados, preferir anulación/reversión trazable.
4. Guardar referencia del documento origen y autor, estado contable, momento y motivo.
5. Probar cortes, sesiones simultáneas, reintentos, bloqueo de períodos y restauración integral.

## Primera validación de aceptación
- Abrir período y registrar cuentas sin duplicados.
- Rechazar asientos sin partida doble balanceada.
- Postear asiento y verificar sumas por cuenta.
- Rechazar contabilizar con período cerrado.
- Crear caja y banco con cuentas de activo distintas.
- Registrar un ingreso de prueba y confirmar que genera exactamente un asiento.
- Repetir petición con la misma clave sin duplicar saldo.
- Rechazar egreso superior al disponible.
- Denegar acceso financiero a usuarios sin autorización.
- Conservar el estado de Render actual y PostgreSQL intacto mientras se ensaya la migración con base temporal.

## Información pendiente del contador (a partir del lunes 14/12/2026)
Ficha RUC y régimen, plan de cuentas y saldos de apertura, series/documentos externos,
tratamiento de detracciones y retenciones, obligaciones laborales, configuraciones de SUNAT
y tipo de emisión. Ninguno de estos datos se inventará en el sistema.

**Implementación por fases:** esta rama es revisión de la Fase 1. No se fusionará ni desplegará hasta aprobar CI, migraciones, permisos y pruebas operativas con datos ficticios. La entrega anterior en Render se conserva.

## Fase 2 — primer alcance CxC/CxP (PR #13)

Migración V33 con auxiliares de obligaciones (AR/AP) y aplicaciones. Las obligaciones pueden registrarse como control interno, saldo de apertura o **comprobante externo informado manualmente**. La opción externa no emite comprobantes ni verifica su estado SUNAT; además, la deuda se registra como auxiliar sin generar automáticamente asiento de devengo. Requiere que el responsable contable reconcilie el auxiliar con mayor, documentos y asientos de apertura.

- La relación con el cliente o proveedor es obligatoria; pedido/OC es opcional, pero se comprueba la propiedad si se vincula.
- Los importes actuales son exclusivamente **PEN** y se conserva el total original. Los abonos parciales reducen el saldo, sin editar el documento histórico.
- La aplicación de un cobro o pago genera un asiento de tesorería contra una cuenta de control seleccionada; la cuenta por cobrar debe ser activo, la por pagar pasivo.
- El sistema rechaza pagos superiores al saldo y reintentos con la misma clave que cambian de importe, entidad, caja o fecha.
- Todo cobro/pago se asocia a un movimiento de caja/banco y a una persona responsable. Se respetan períodos contables cerrados y disponibilidad de fondos.
- No se incluyen créditos con cronograma de cuotas, registro automático de IGV/detracción/retención, facturación electrónica, intercambio de XML/CDR, conciliación bancaria ni anticipos; esas funciones necesitan sus propios modelos y pruebas.
- Validación imprescindible: doble solicitud concurrente y situaciones de error de red, reversión de cobro/pago y compensación de notas de crédito. No utilizar todavía este auxiliar como contabilidad definitiva.


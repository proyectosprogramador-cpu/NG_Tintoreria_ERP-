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



## Fase 5 — Compensación de cobros y pagos aplicada (PR #17)

El núcleo de reversión manual (PR #16) solo puede revertir asientos de origen MANUAL. Una aplicación de CxC/CxP implica simultáneamente un saldo auxiliar, un movimiento de caja/banco y un asiento contable, por lo que requiere compensación integral en lugar de borrar o modificar el registro original.

La migración V36 implementa fin_allocation_compensations, con relación unívoca a cada aplicación original, motivo y sustento, movimiento monetario de contrapartida, fecha y responsable. La API solo admite correcciones cuando el usuario confirma que la **devolución real al cliente** (CxC) o la **recuperación real desde el proveedor** (CxP) ya ocurrió, y aporta una referencia comprobable. El ERP no ejecuta pagos externos.

Reglas críticas:
- Se bloquea la obligación antes de mover fondos; después se registra el asiento monetario contrario usando exactamente la misma cuenta de control, importe y caja/banco.
- Para un cobro CxC originalmente ingresado a caja/banco se registra una salida; si no existen fondos suficientes se rechaza la operación sin alterar el auxiliar.
- Para un pago CxP originalmente egresado de caja/banco se registra una entrada únicamente al confirmar que se recuperó el dinero.
- Una aplicación no puede compensarse más de una vez. Repetir exactamente la misma clave y datos devuelve el registro existente sin crear otro movimiento. Reutilizar la clave en otra aplicación se rechaza.
- Se respeta fecha posterior o igual a la aplicación y el bloqueo de períodos cerrados. La corrección puede efectuarse en un período posterior que esté abierto.
- El registro original y sus asientos son inmutables. La compensación genera un nuevo movimiento, un nuevo asiento, disminuye el valor aplicado y restaura el saldo pendiente.
- El historial muestra ambos movimientos, motivo, referencia del sustento y responsable; solo los roles con RECEIVABLES_COMPENSATE o PAYABLES_COMPENSATE, FINANCE_POST y TREASURY_WRITE pueden ejecutar la API.
- **No modifica ni anula facturas/boletas, no emite notas de crédito/débito, no cancela documentos SUNAT ni modifica los extractos bancarios**. Es una reversión de cobro/pago interno, no una reversión fiscal.

Pruebas obligatorias con PostgreSQL y datos ficticios: CxC con dos cobros y compensación de uno, CxP recuperado, reintento exacto, misma clave con otros datos, fondos insuficientes para devolución, período cerrado, confirmación ausente y fecha anterior al pago. La prueba del navegador comprueba que el botón no aparece tras una compensación y que no se envían peticiones a SUNAT.

Pendientes antes del Go-Live financiero: revisión de estados y auxiliares con el contador, autorización por roles reales, conciliación con pruebas de dinero efectivamente devuelto/recuperado, transacciones concurrentes en distintas sesiones, validez de sustentos, reversión de transferencias entre bancos, conciliación bancaria real y recuperación de backups. Mantener el PR en borrador y la versión financiera sin desplegar en Render hasta su aceptación.


## Fase 6 — Extractos bancarios y cierre diario de caja (PR #18)

La migración **V37** incorpora extractos cargados con una plantilla CSV controlada
(`fecha;referencia;concepto;tipo;importe`), conciliación uno a uno entre línea bancaria
y movimiento interno del ERP, y cierre diario de caja con diferencias documentadas.
Esta fase **no conecta con entidades bancarias ni SUNAT**.

### Conciliación bancaria interna
- Solo bancos activos en PEN; el usuario debe adaptar los datos del banco a la plantilla
  indicada. La aplicación no interpreta archivos nativos ni descarga extractos automáticamente.
- Se exige que las líneas de ingreso y egreso expliquen exactamente el saldo final
  del extracto, incluyendo el saldo inicial. No se permite una referencia duplicada
  dentro del extracto.
- Cada línea bancaria puede relacionarse con **un solo movimiento interno**
  del mismo banco, importe y sentido, con diferencia máxima de 31 días.
  Un movimiento del ERP no puede conciliarse contra varias líneas o extractos.
- El extracto solo se puede marcar *conciliado* cuando todas sus líneas están vinculadas.
  Una vez confirmado no se editan sus asociaciones mediante la API.
- El proceso no crea asientos, no importa automáticamente saldos al ERP y no
  representa una confirmación del banco; verifica correspondencia documental.
- Un saldo de apertura incorrecto o movimiento bancario faltante debe investigarse,
  no compensarse automáticamente.
- Permisos segregados `BANK_STATEMENTS_READ` y `BANK_STATEMENTS_WRITE`.

### Cierre diario de caja
- Solo cajas activas en PEN; es obligatorio confirmar el conteo físico.
- El servidor calcula el saldo por los movimientos de la caja con fecha de operación
  **igual o anterior a la fecha del cierre**, y conserva el valor contado y la diferencia.
  No se modifica el saldo para ocultar diferencias; una diferencia requiere explicación.
- Los cierres son únicos por caja/fecha y la clave de operación impide duplicarlos.
- Para conservar la secuencia, no se puede registrar un cierre retroactivo
  cuando ya existen movimientos posteriores ni cerrar un día anterior al último cierre.
- Después del cierre, movimientos directos, aplicaciones CxC/CxP, compensaciones
  y traspasos internos que afecten esa caja en fecha cerrada se rechazan.
- Las operaciones bancarias (no caja) continúan sujetas al período contable.
- Permisos segregados `CASH_CLOSURE_READ` y `CASH_CLOSURE_WRITE`.

**Limitaciones:** no incluye conciliación bancaria automática con bancos,
integración de cuentas en USD, ajuste contable automático de diferencias,
asientos de devengo fiscal, SUNAT ni reabrir caja cerrada.
Los cierres con diferencias deben ser investigados y autorizados antes de
registrar asientos correctivos. Deben probarse operaciones concurrentes,
continuidad durante fallas, copias de seguridad y recuperación.

**Estado:** código para revisión, base temporal PostgreSQL y pruebas.
La BD activa de Render permanece en V31 hasta completar aceptación.


## Fase 7 — Letras por Cobrar y por Pagar (PR #19)

La migración **V38** introduce un auxiliar de **letras de control interno** vinculadas a una obligación preexistente (`fin_obligations`). No constituye ni emite automáticamente un título valor legal; los documentos o firmas reales y sus requisitos se gestionarán después, con verificación del responsable.

- **No duplicar deuda:** cada letra enlaza un único documento CxC/CxP y no genera otra obligación ni asiento de devengo. La suma no aplicada de letras activas se reserva dentro del saldo original; los pagos directos solo pueden usar el importe no reservado.
- **Alta idempotente:** la clave única de registro evita generar dos letras por un reintento. El principal total de letras registradas/aceptadas no puede superar el saldo disponible de la deuda original; una duplicación de clave con datos diferentes se rechaza.
- **Estados:** registrada, aceptada administrativamente, pago parcial, pagada, cancelada o renovada. La aceptación es **interna**, no una aceptación legal automática del título por el deudor.
- **Pagos:** exclusivamente sobre letras aceptadas y con fecha válida; cada abono reduce el saldo de la letra **y** el saldo de la obligación original mediante una sola aplicación CxC/CxP y un solo asiento de tesorería. Las claves idempotentes garantizan que repetir la solicitud no registre otro cobro/pago.
- **Compensaciones:** cuando se compensa un cobro/pago de letra, el servicio registra el movimiento y asiento inversos y restaura tanto el saldo de la deuda como el de la letra, enlazando el sustento de corrección. La operación requiere confirmación de movimiento monetario inverso efectivamente realizado.
- **Cancelación interna:** solo cuando la letra no tiene abonos. No anula comprobantes ni modifica saldos de la obligación; libera el importe reservado.
- **Renovación simplificada:** únicamente letras aceptadas **sin abonos** y con vencimiento posterior. Marca el instrumento anterior como renovado y crea una nueva referencia al mismo documento y por el mismo principal, sin duplicar la reserva ni la deuda. Las letras parcialmente pagadas **no pueden renovarse** hasta incorporar un flujo formal de canje que conserve su historial y las correcciones monetarias.
- **Permisos:** `LETTERS_READ`, `LETTERS_WRITE`, `LETTERS_SETTLE` se combinan con permisos de CxC o CxP, y los pagos además exigen `TREASURY_WRITE` y `FINANCE_POST`. La navegación requiere lectura de Letras y el auxiliar correspondiente.

Pendiente: reglas y documentos de emisión/aceptación de títulos valores, impresión o generación documental formal, protestos, descuentos bancarios, endoso, canjes con abonos parciales, renovación legal, intereses/moras, monedas USD, reportes gerenciales y bancos externos. **No hay emisión SUNAT ni afectación de Render en esta etapa.**

### Escenarios de pruebas
Registro con deuda existente; reservas por importe; dos letras sobre un mismo documento; bloqueo de abonos directos que invaden letras; aceptación, abonos parciales y totales, idempotencia y rechazo de sobrepagos; cancelación y liberación de reserva; renovación sin abonos; compensación de letra con restauración de saldos y soporte de testigos; roles y vista React sobre API ficticia. Confirmar en CI PostgreSQL 16 aislado antes de fusionar.

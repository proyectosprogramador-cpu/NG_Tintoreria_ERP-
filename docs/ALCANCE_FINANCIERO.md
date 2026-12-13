# NG Tintorería: alcance empresarial y financiero

**Revisión:** 13 de diciembre de 2026, America/Lima.
**Estado:** propuesta de diseño y criterios de aceptación. La entrega actual estabiliza la base operativa; este documento no implementa ni certifica los módulos fiscales, contables, bancarios o laborales descritos.

## 1. Punto de partida y decisiones comunicadas

- La sustentación académica fue aprobada. El siguiente objetivo es utilizar el ERP en la operación real de la tintorería.
- El usuario solicita corregir el flujo existente y ordenar las vistas antes de ampliar contabilidad, bancos, cajas, letras, planillas, facturas, boletas y notas de crédito/débito.
- Se requiere trabajar por **LAN aun sin internet**, con acceso remoto cuando exista conexión. Cualquier sincronización adicional entre servidores se diseñará por separado. La infraestructura y la estrategia de recuperación siguen pendientes de validar.
- Actualmente los comprobantes se emiten desde el **portal SUNAT**. La primera convivencia debe registrar los documentos ya emitidos y sus evidencias, evitando volver a emitirlos.
- El usuario proporcionó el **RUC 20615392392** para **Químicos Qromotex** (13 de diciembre de 2026). Directorios públicos basados en datos de SUNAT lo asocian a «QUIMICOS QROMOTEX SOCIEDAD ANONIMA CERRADA»; la ficha oficial y el nombre legal definitivo se verificarán con el contador antes de configurar el emisor fiscal. Este dato registrado es preliminar y **no habilita emisión de comprobantes**.
- Régimen tributario, régimen laboral, obligaciones de libros y configuración de detracciones/retenciones permanecen pendientes de revisión con el responsable contable.

La versión académica puede conservarse como referencia. Datos reales, credenciales, archivos y configuración empresarial deben tener un entorno independiente. Las pruebas sobre inventarios, pagos y comprobantes deben usar datos aislados hasta aprobar la puesta en marcha.

## 2. Prioridad inmediata: operación confiable y pantallas claras

La fase inicial comprende recepción de telas, laboratorio, programación, consumos, compras, calidad, reproceso, despacho y trazabilidad. Debe comprobarse que estados, cantidades, unidades y permisos siguen siendo consistentes al operar desde varias sesiones.

Las pantallas deben agruparse por tarea y puesto de trabajo. Cada una necesita una acción principal reconocible, campos obligatorios visibles, mensajes junto al dato que falla y detalles secundarios accesibles sin recargar la vista. No deben exponerse menús de módulos futuros como si ya estuvieran operativos.

El checklist de puesta en marcha y el preflight deben evaluar el mismo ciclo y las mismas reglas. Un punto validado requiere responsable, evidencia, usuario validador y fecha. «No aplica» necesita justificación. La validación del checklist no sustituye una prueba funcional ni una revisión del entorno real.

Una carpeta escribible no demuestra persistencia frente a un reinicio o despliegue. Un archivo de respaldo con hash correcto no demuestra por sí solo que se pueda recuperar la base y sus documentos. Ambas capacidades requieren pruebas documentadas en un entorno aislado.

## 3. Secuencia de entregas

| Etapa | Resultado | Criterio de aceptación |
|---|---|---|
| 0. Base empresarial | Instalación independiente, correcciones, navegación, permisos y recuperación | Flujos críticos documentados, respaldo restaurado y responsables definidos |
| 1. Núcleo financiero | Empresa, monedas, períodos, plan de cuentas, centros de costo, documentos relacionados y saldos iniciales | Asientos balanceados, trazabilidad y protección de períodos cerrados |
| 2. Comprobantes y obligaciones | Registro de documentos SUNAT actuales, compras facturadas, cuentas por cobrar/pagar; después integración de emisión | Sin duplicación de documentos ni saldos; integración fiscal probada antes de activarse |
| 3. Tesorería y letras | Cajas, bancos, cobros, pagos, rendiciones, conciliación y cartera | Arqueos reproducibles, pagos aplicados una vez y deudas sin duplicación |
| 4. Planillas | Trabajadores, incidencias, cálculo por régimen, boletas y pagos | Casos contrastados con el responsable laboral/contable |
| 5. Cierre y análisis | Diario, mayor, balances, costos y soporte de libros/registros aplicables | Cierre mensual conciliado y aprobado, con diferencias explicadas |

El núcleo contable debe diseñarse desde la primera etapa financiera. Los estados financieros completos se entregan cuando los módulos origen y sus conciliaciones estén funcionando; no conviene construir cada módulo con saldos independientes.

## 4. Diseño común

Se propone mantener un **monolito modular Spring Boot/PostgreSQL**, con límites claros entre operación, facturación, tesorería, contabilidad y planillas. No se requiere dividir inmediatamente el sistema en microservicios.

Reglas compartidas:

1. Identidad única de terceros y documentos, preservando las relaciones con los clientes/proveedores existentes.
2. Importes decimales, moneda original y tipo de cambio histórico con fuente y fecha; no recalcular operaciones antiguas usando la cotización actual.
3. Reglas de impuestos, planilla e imputación con período de vigencia y responsable de su aprobación.
4. Documento origen y referencias entre pedido, OP, recepción, comprobante, nota, cobro, pago, letra y asiento.
5. Borradores editables y operaciones confirmadas corregidas mediante acciones trazables; cierre y reapertura de períodos con permisos específicos.
6. Protección contra duplicados y reintentos: un doble clic o corte de internet no debe duplicar inventario, emisión, pago o asiento.
7. Copia histórica de datos relevantes del documento para que editar un maestro no cambie comprobantes anteriores.
8. Separación de permisos para registrar, aprobar, pagar, contabilizar, cerrar y consultar remuneraciones.
9. Respaldo coherente de PostgreSQL y de XML, CDR, PDF, estados bancarios, constancias y sustentos.

El PCGE del MEF establece el uso de partida doble y la igualdad entre cargos y abonos. Las cuentas y políticas concretas deben configurarse para la empresa con revisión contable [S1].

### 4.1. Operación local y acceso remoto

El diseño debe tener una fuente principal de escritura definida. Se propone operar en el servidor de planta y elegir después entre acceso remoto seguro al mismo servidor, una réplica de consulta o una sincronización controlada. Una copia en la nube no debe empezar a aceptar movimientos independientes sin resolver correlativos, conflictos, reintentos y recuperación.

Las operaciones locales que no necesitan un servicio externo deben continuar en LAN. Las tareas que sí dependen de internet tendrán estados visibles y una cola duradera. El usuario debe poder distinguir entre «guardado localmente», «pendiente de transmitir» y «confirmado por el servicio externo».

Antes de activar una segunda sede o escritura desde la nube, probar caída de internet, reinicio del servidor, reenvío duplicado, conflicto de edición y recuperación. Este documento no implementa todavía replicación ni garantiza operación simultánea en dos servidores desconectados.

## 5. Facturación y comprobantes

### 5.1. Convivencia con el portal SUNAT

La primera entrega financiera debe permitir registrar los comprobantes emitidos en el portal, vinculándolos al pedido y a la cuenta por cobrar. Se deben conservar RUC emisor, tipo, serie, correlativo, fecha, moneda, importes, estado y documentos disponibles.

El origen debe quedar identificado como externo. Registrar o importar esos datos no debe consumir otro correlativo ni enviar una nueva emisión. También hace falta conciliar los documentos registrados con lo efectivamente emitido fuera del ERP.

### 5.2. Integración futura

El alcance incluye factura, boleta de venta, notas de crédito/débito vinculadas, contado/crédito, cuotas, anticipos, consulta y documentos electrónicos. Debe elegirse el mecanismo de emisión —integración propia o proveedor compatible— y sus condiciones antes de programar el adaptador final.

La representación PDF, el documento electrónico y la respuesta fiscal tienen funciones diferentes. El ERP debe conservar XML firmado y respuestas según el sistema elegido. SUNAT distingue aceptación, aceptación con observaciones y rechazo; una falla de transporte no equivale a un rechazo [S2].

El modelo debe mantener separados:

- Estado de preparación del comprobante.
- Estado del envío y respuesta fiscal.
- Entrega o puesta a disposición del cliente.
- Estado de cobro.
- Estado de contabilización.

Para crédito, el cronograma de cuotas debe coincidir con los montos y vencimientos informados en el comprobante y usados en cobranzas [S3].

### 5.3. Comprobantes pendientes cuando no hay internet

Requisito futuro: cola persistente de transmisiones en el servidor, intentos registrados, identificador único, control de correlativos y recuperación del resultado de envíos cuya respuesta se perdió. El reintento conserva la identidad del documento; no genera una nueva emisión a ciegas.

La pantalla mostrará los pendientes, el motivo y el próximo paso. Nunca mostrará «aceptado» antes de contar con la respuesta correspondiente. La emisión o preparación sin conexión debe ajustarse a la modalidad elegida y a sus plazos y reglas vigentes. Una cola no autoriza a enviar indefinidamente tarde ni reemplaza el procedimiento de contingencia aplicable.

La integración futura debe probarse con entornos/documentos de prueba antes de usar los datos fiscales de la empresa. El portal SUNAT sigue siendo el mecanismo actual hasta completar ese cambio.

### 5.4. Retenciones y detracciones

Ser una empresa de servicios no determina automáticamente que la tintorería sea agente de retención. SUNAT designa a los agentes; también puede ocurrir que un cliente designado retenga al pagar a la tintorería. La aplicación depende de las condiciones y excepciones de la operación [S4].

La detracción es otro mecanismo: corresponde a determinados bienes y servicios y puede involucrar depósito en una cuenta del Banco de la Nación. Su clasificación, porcentaje y condiciones deben revisarse con el contador según la operación real. No se configurará una tasa universal de «servicios» ni una retención y una detracción simultáneas por defecto [S5].

El ERP deberá registrar, cuando corresponda, datos de cuenta, tipo de operación, base, porcentaje con vigencia, monto y constancia; distinguir la aplicación del saldo comercial del registro del depósito o retención. Falta confirmar la configuración concreta del RUC.

## 6. Compras y cuentas por pagar

Documentos distintos y relacionados: solicitud, orden de compra, recepción física y comprobante del proveedor. El sistema debe comparar cantidades e importes sin contabilizar el mismo hecho varias veces.

Alcance:

- Recepciones y facturas parciales; diferencias de precio/cantidad e impuestos.
- Servicios y gastos que no ingresan al almacén.
- Notas del proveedor, anticipos, vencimientos y pagos parciales.
- Control de duplicación por proveedor, tipo, serie y número.
- Trazabilidad al lote, insumo, recepción y OP cuando corresponda.

Una cotización o una OC no genera automáticamente el mismo asiento que una factura. La contabilización se define según el hecho económico y las reglas aprobadas, conservando los compromisos operativos por separado.

## 7. Cajas, bancos, cobros y pagos

- Apertura y cierre de caja, arqueos, diferencias y responsables.
- Caja chica, entregas a rendir, sustentos y reposiciones.
- Cuentas bancarias por moneda y transferencias entre cuentas.
- Aplicación de un cobro/pago a documentos o cuotas, incluyendo parciales.
- Importación de estados de cuenta y conciliación con propuesta y revisión.
- Comisiones, diferencias de cambio, anticipos y devoluciones.
- Calendario de vencimientos y flujo de caja.

Una venta a crédito puede aumentar el saldo por cobrar sin producir entrada de caja. Los reportes deben distinguir ventas, cobros, deudas, disponibilidad y utilidad. Registrar una orden de pago no debe presentarse como transferencia bancaria ejecutada.

## 8. Letras

Confirmar si se necesitan letras de cambio por cobrar, por pagar o ambas, y si se utilizan cobranza bancaria, descuento o renovación.

Alcance propuesto: documentos origen, partes, importe, moneda, emisión, aceptación, vencimiento, evidencia, custodia, envío a cobranza, renovación, cancelación e incidencias. La renovación conservará la relación con la letra sustituida.

El canje debe evitar que permanezca duplicada una deuda como factura y letra. El estado de cobranza y su efecto contable deben seguir reglas revisadas por el contador. Una ficha o PDF creado por el ERP no sustituye por sí solo las formalidades de emisión o aceptación del título.

## 9. Planillas

El régimen tributario y el régimen laboral son datos diferentes. Se necesita confirmar los regímenes y condiciones de los trabajadores antes de definir fórmulas.

Alcance:

- Trabajador, contrato, período laboral y régimen.
- Sueldo/jornal, conceptos, asistencia, horas, faltas, licencias y vacaciones.
- Aportes, descuentos, anticipos y préstamos.
- Beneficios, provisiones y liquidaciones que correspondan.
- Boletas de pago, registro de pago y contabilización.
- Preparación de información compatible con T-Registro/PLAME y los mecanismos aplicables.
- Acceso restringido a remuneraciones, identificación y cuentas bancarias.

La boleta de pago del trabajador debe diferenciarse claramente de la boleta de venta. SUNAT señala que PLAME utiliza información de T-Registro; sus formatos y versiones deben verificarse al implementar y mantener el módulo [S6]. No se fija en el código una tasa laboral o versión de declaración sin vigencia y fuente.

## 10. Contabilidad, costos y libros

Alcance: plan contable, asientos automáticos/manuales con sustento, centros de costo, ajustes, conciliaciones, activos/depreciación según necesidad, diario, mayor, balance, estados financieros y cierre.

Para la tintorería deben distinguirse telas de clientes en custodia de insumos propios. El costo por OP debe mostrar consumos, reprocesos, máquina, mano de obra, agua, energía y otros costos definidos. «Venta menos insumos» no debe etiquetarse como utilidad completa si faltan componentes y gastos.

La obligación de libros/registros depende del régimen y de otros datos de la empresa, incluidos ingresos. SIRE cubre RVIE/RCE y dispone de servicios de integración. Otros libros pueden requerir mecanismos como PLE. El ERP debe preparar, conciliar y conservar evidencias; no se presentarán declaraciones ni se aceptarán propuestas fiscales automáticamente sin el procedimiento autorizado [S7–S9].

## 11. Pruebas de aceptación financiera

1. Documento externo del portal registrado dos veces: segunda carga detectada, sin reemisión ni doble saldo.
2. Venta a crédito: cuotas, cobro parcial, conciliación y saldo coincidentes.
3. Nota de crédito sobre venta parcialmente cobrada: saldo y devolución/compensación coherentes.
4. Compra con recepción parcial, factura y pago: cantidades y asientos sin duplicación.
5. Caída de internet y reinicio: cola recuperada, reintento identificable y resultado sin doble emisión.
6. Transferencia entre cuentas: movimientos relacionados y disponibilidad consolidada correcta.
7. Canje a letra y posterior cancelación: deuda única con historial completo.
8. Planilla contrastada con casos del contador: cálculo, boletas, obligaciones, pagos y asiento coincidentes.
9. Cierre: auxiliares de bancos, inventario, clientes, proveedores y personal conciliados con contabilidad.
10. Restauración aislada: base y documentos recuperados, incluyendo XML/CDR y sustentos.

Estas pruebas se consideran pendientes hasta disponer de resultados y evidencias de la versión que vaya a utilizarse. La aprobación académica y la compilación del código no las sustituyen.

## 12. Información necesaria para concretar las siguientes entregas

| Información | Motivo |
|---|---|
| RUC `20615392392` recibido; confirmar razón social exacta y ficha oficial con contador | Identificar la entidad que emitirá y llevará los registros; no habilitar emisión todavía |
| Régimen tributario, contador y obligaciones actuales | Definir libros, parámetros, cierres e integraciones |
| Series y documentos emitidos desde SUNAT | Importar referencias y planificar continuidad sin duplicados |
| Tratamiento de las operaciones de teñido | Determinar con sustento detracciones/retenciones y demás condiciones |
| Monedas, bancos, cajas, crédito y uso de letras | Diseñar tesorería y saldos iniciales |
| Trabajadores y regímenes laborales | Definir fórmulas, conceptos y exportaciones de planillas |
| Servidor, red, acceso remoto y disponibilidad de internet | Resolver operación LAN, conexión y recuperación |
| Fecha de inicio y saldos/documentos pendientes | Preparar migración y conciliación de apertura |

Las claves SOL, certificados y credenciales de servicios se configurarán mediante un mecanismo seguro cuando corresponda; no deben añadirse al repositorio ni a documentos de planificación.

## 12.1. Pendientes fiscales acordados para el lunes 14 de diciembre de 2026

El responsable contable estará disponible a partir del lunes 14 de diciembre de 2026. Hasta que confirme los parámetros y documentos de la empresa, quedan **pendientes y sin habilitar para emisión real** la factura electrónica, boleta de venta, nota de crédito, nota de débito y las guías de remisión electrónica ante SUNAT.

Por confirmar con el contador: ficha RUC y razón social legal, domicilio y establecimientos que correspondan, régimen tributario y obligaciones, series/correlativos y emisor actual, tipo de guía y sujetos obligados, operaciones afectas a detracción o retención, medio de emisión futuro, certificados y permisos, saldos/documentos vigentes y procedimiento autorizado de contingencia.

**Continuar sin esperar esos datos:** seguridad y permisos, formularios, navegación, red local, prueba de corte de internet, recepción–Kardex, programación, calidad, restauración de respaldos y arquitectura contable. No introducir credenciales SOL ni certificados en GitHub. Para su validación posterior, utilizar [Consulta RUC oficial de SUNAT](https://e-consultaruc.sunat.gob.pe/cl-ti-itmrconsruc/jcrS00Alias).

## 13. Fuentes primarias revisadas

Fecha de consulta: 13 de diciembre de 2026. Las reglas aplicables y las especificaciones del proveedor elegido deben volver a comprobarse al implementar la integración.

- **[S1] MEF:** [Plan Contable General Empresarial Modificado 2019](https://www.mef.gob.pe/contenidos/conta_publ/documentac/PCGE_2019.pdf).
- **[S2] SUNAT:** [Sistema de Emisión del Contribuyente](https://cpe.sunat.gob.pe/sistema_emision/see_contribuyente) y [certificado digital](https://cpe.sunat.gob.pe/certificado-digital).
- **[S3] SUNAT:** [Factura y formas de pago](https://emprender.sunat.gob.pe/comprobantes-libros/comprobantes-pago/factura).
- **[S4] SUNAT:** [Régimen de Retenciones del IGV](https://orientacion.sunat.gob.pe/71-regimen-de-retenciones-del-igv) y [preguntas frecuentes](https://orientacion.sunat.gob.pe/06-preguntas-frecuentes-regimen-de-retenciones).
- **[S5] SUNAT:** [Sistema de detracciones del IGV](https://emprender.sunat.gob.pe/principales-impuestos/impuesto-general-las-ventas-igv/sistema-detracciones-igv) y [factura con detracción](https://cpe.sunat.gob.pe/factura-con-detraccion).
- **[S6] SUNAT:** [PDT-PLAME](https://orientacion.sunat.gob.pe/pdt-plame) y [datos del trabajador en T-Registro](https://www.sunat.gob.pe/ayuda/tributos/tregistro-E-P/T-RegistroTrabajadorPrivado-H04.html).
- **[S7] SUNAT:** [Libros y registros obligatorios](https://orientacion.sunat.gob.pe/libros-y-registros-obligatorios).
- **[S8] SUNAT:** [SIRE: preguntas frecuentes](https://cpe.sunat.gob.pe/node/131) y [acceso y API](https://cpe.sunat.gob.pe/node/158).
- **[S9] SUNAT:** [Programa de Libros Electrónicos](https://emprender.sunat.gob.pe/librosple).

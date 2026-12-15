export type NavigationItem = {
  route: string;
  label: string;
  permission: string;
  /** Additional permissions required along with permission; admins bypass. */
  permissionsAll?: readonly string[];
  help: string;
  keywords?: string;
};

export type NavigationGroup = {
  id: string;
  label: string;
  items: NavigationItem[];
};

// Only operable routes belong here. The admin-only catalog shows future modules
// separately, without granting route access or backend permissions.
const navigation: NavigationGroup[] = [
  {id: 'overview', label: 'Inicio', items: [
    {route: 'dashboard', label: 'Resumen del negocio', permission: 'DASHBOARD_READ', help: 'Revise los indicadores y pendientes. El período elegido se aplica al análisis; los pedidos abiertos y las alertas muestran la situación actual.', keywords: 'inicio tablero dashboard indicadores'},
    {route: 'module-catalog', label: 'Mapa completo del ERP', permission: 'ROLE_ADMIN', help: 'Revise las funciones operativas y el avance de los módulos futuros. Las funciones en pruebas o pendientes se muestran bloqueadas y no registran operaciones.', keywords: 'modulos catalogo avance finanzas contabilidad sunat planillas facturas bancos letras'},
  ]},
  {id: 'commercial', label: 'Ventas y clientes', items: [
    {route: 'quotes', label: 'Cotizaciones y proformas', permission: 'QUOTES_READ', help: 'Registre la propuesta, revise cantidades y precios, y confirme la aprobación antes de generar el pedido.', keywords: 'cotización venta propuesta presupuesto'},
    {route: 'orders', label: 'Pedidos', permission: 'ORDERS_READ', help: 'Consulte lo acordado con el cliente y abra el recorrido del pedido para revisar su avance.', keywords: 'orden venta cliente pedido'},
    {route: 'clients', label: 'Clientes', permission: 'CLIENTS_READ', help: 'Mantenga actualizados el documento, los datos de contacto y las condiciones de cada cliente.', keywords: 'ruc contacto cliente'},
    {route: 'pricing', label: 'Listas de precios', permission: 'PRICING_READ', help: 'Administre las tarifas que se utilizan al preparar cotizaciones.', keywords: 'tarifa precio cotización'},
  ]},
  {id: 'plant', label: 'Producción y calidad', items: [
    {route: 'receptions', label: 'Recepción de telas', permission: 'RECEPTIONS_READ', help: 'Vincule la recepción al pedido, registre rollos y pesos, y complete la inspección de entrada.', keywords: 'recepción ingreso tela rollos peso'},
    {route: 'laboratory', label: 'Laboratorio de color', permission: 'LAB_REQUESTS_READ', help: 'Registre las alternativas y recetas. La aprobación del cliente y la liberación de la receta habilitan el siguiente paso de producción.', keywords: 'lab color receta muestra'},
    {route: 'formulas', label: 'Fórmulas base', permission: 'FORMULAS_READ', help: 'Mantenga las fórmulas y sus componentes como referencia para la preparación técnica.', keywords: 'fórmula receta dosificación'},
    {route: 'production', label: 'Programación y producción', permission: 'PRODUCTION_ORDERS_READ', help: 'Asigne máquina y horario, revise las reservas de insumos y registre el avance y consumo de cada orden.', keywords: 'op orden producción programación máquina consumo'},
    {route: 'quality', label: 'Inspección de calidad', permission: 'QUALITY_READ', help: 'Complete y guarde los controles de la inspección. Después finalice la inspección y registre la decisión de liberación, observación o reproceso.', keywords: 'calidad inspección liberar finalizar reproceso'},
    {route: 'maintenance', label: 'Mantenimiento de máquinas', permission: 'MAINTENANCE_READ', help: 'Revise la disponibilidad de las máquinas y registre sus intervenciones de mantenimiento.', keywords: 'máquina mantenimiento disponibilidad'},
  ]},
  {id: 'supply', label: 'Almacén y compras', items: [
    {route: 'inventory', label: 'Insumos, kardex y compras', permission: 'INVENTORY_READ', help: 'Use las pestañas para consultar existencias y movimientos, gestionar solicitudes y órdenes de compra, o registrar recepciones de insumos.', keywords: 'almacén kardex stock insumos inventario compras solicitudes órdenes oc recepción'},
    {route: 'suppliers', label: 'Proveedores', permission: 'SUPPLIERS_READ', help: 'Registre proveedores, contactos y condiciones de pago para utilizarlos en las compras.', keywords: 'proveedor compra ruc contacto'},
  ]},
  {id: 'delivery', label: 'Entregas y seguimiento', items: [
    {route: 'dispatch', label: 'Despachos y entregas', permission: 'DISPATCH_READ', help: 'Prepare el despacho de la producción liberada, confirme la salida y registre la entrega al cliente.', keywords: 'despacho entrega salida guía'},
    {route: 'returns', label: 'Devoluciones y reproceso', permission: 'RETURNS_READ', help: 'Registre la devolución del cliente, evalúe su motivo y documente la resolución o el reproceso correspondiente.', keywords: 'devolución devolución cliente reproceso reclamo'},
    {route: 'order-traceability', label: 'Recorrido del pedido', permission: 'ORDERS_READ', help: 'Busque un pedido para consultar su línea de tiempo, desde la cotización hasta la entrega.', keywords: 'trazabilidad recorrido historial pedido línea tiempo'},
    {route: 'documents', label: 'Documentos y evidencias', permission: 'DOCUMENTS_READ', help: 'Seleccione el proceso y el registro al que pertenece el archivo. Puede consultar sus documentos y versiones según sus permisos.', keywords: 'documental documento archivo adjunto evidencia'},
  ]},
  {id: 'management', label: 'Análisis y control', items: [
    {route: 'costing', label: 'Costos de producción', permission: 'COSTING_READ', help: 'Revise los costos industriales de las órdenes y los componentes utilizados en su cálculo.', keywords: 'costeo costo industrial rentabilidad margen'},
    {route: 'client-analytics', label: 'Estadísticas de clientes', permission: 'ORDERS_READ', help: 'Analice los pedidos por cliente y período; desde cada resultado puede abrir el recorrido del pedido.', keywords: 'estadística cliente frecuencia pedidos'},
    {route: 'reports', label: 'Reportes', permission: 'REPORTS_READ', help: 'Seleccione el reporte y el formato disponible para su rol. Compruebe el período y los filtros antes de descargarlo.', keywords: 'reporte informe excel pdf'},
    {route: 'communications', label: 'Alertas y comunicaciones', permission: 'NOTIFICATIONS_READ', help: 'Consulte contactos, reglas y registros de alertas. Revise el modo de envío antes de realizar una prueba.', keywords: 'comunicación alertas notificación correo whatsapp ia'},
  ]},
  {id: 'finance', label: 'Finanzas y tesorería', items: [
    {route: 'finance-ledger', label: 'Contabilidad', permission: 'FINANCE_READ', help: 'Configure cuentas y períodos, registre asientos balanceados y consulte las sumas. La emisión SUNAT y los libros electrónicos aún no están habilitados.', keywords: 'finanzas contabilidad asiento mayor diario balance plan contable pcge'},
    {route: 'finance-receivables', label: 'Cuentas por cobrar', permission: 'RECEIVABLES_READ', help: 'Controle documentos de clientes, vencimientos y abonos parciales. Registrar una factura externa no significa emitirla en SUNAT.', keywords: 'cuentas cobrar cxc clientes factura saldo cartera cobranza recibos'},
    {route: 'finance-payables', label: 'Cuentas por pagar', permission: 'PAYABLES_READ', help: 'Controle deudas de proveedores, vencimientos y pagos parciales. Cada salida de caja se vincula con su asiento.', keywords: 'cuentas pagar cxp proveedores deuda facturas vencimientos'},
    {route: 'finance-letters-ar', label: 'Letras por cobrar', permission: 'LETTERS_READ', permissionsAll: ['RECEIVABLES_READ'], help: 'Registre letras internas vinculadas a cuentas por cobrar. Controle aceptación, vencimientos y abonos sin crear una segunda deuda ni emitir títulos legales.', keywords: 'letras por cobrar títulos cobranza vencimiento canje cartera clientes'},
    {route: 'finance-letters-ap', label: 'Letras por pagar', permission: 'LETTERS_READ', permissionsAll: ['PAYABLES_READ'], help: 'Gestione letras internas de proveedores vinculadas a cuentas por pagar, pagos, vencimientos y renovación sin duplicar obligaciones.', keywords: 'letras por pagar proveedores vencimientos pagos renovación cartera'},
    {route: 'finance-treasury', label: 'Cajas y bancos', permission: 'TREASURY_READ', help: 'Registre cajas y cuentas bancarias con cuentas contables asociadas. Los ingresos y egresos crean asientos; todavía no son transferencias bancarias reales.', keywords: 'tesorería caja banco efectivo ingreso egreso pago cobro movimiento'},
  ]},
  {id: 'hr', label: 'Gestión de Personal', items: [
    {route: 'hr-personnel', label: 'Trabajadores y asistencia', permission: 'HR_READ',
      help: 'Registre los trabajadores, cargos, contratos, turnos, asistencia e incidencias con sus permisos. El módulo no calcula planillas ni genera documentos laborales oficiales.',
      keywords: 'recursos humanos personal trabajadores rrhh cargos turnos contratos asistencia incidencias vacaciones permisos'},
  ]},
  {id: 'administration', label: 'Configuración', items: [
    {route: 'company', label: 'Datos de la empresa', permission: 'COMPANY_READ', help: 'Configure la identificación, el logo y los datos que aparecerán en los documentos de la empresa.', keywords: 'empresa razón social ruc identidad logo'},
    {route: 'company-installation', label: 'Configuración y activación', permission: 'COMPANY_CONFIG_READ',
      help: 'Declare regímenes fiscal y laboral, registre referencias de sustento y solicite revisión de la instalación. No se activan módulos por guardar esta información.',
      keywords: 'empresa instalación configuración parámetros régimen tributario laboral contable revisión activación aislamiento'},
    {route: 'masters', label: 'Catálogos y máquinas', permission: 'MASTERS_READ', help: 'Configure telas, colores, procesos, acabados, unidades y máquinas. Verifique las capacidades antes de programar producción.', keywords: 'maestro catálogo máquina tela color proceso acabado unidad'},
    {route: 'users', label: 'Usuarios y roles', permission: 'USERS_READ', help: 'Asigne a cada persona los permisos necesarios para su trabajo y revise las cuentas activas.', keywords: 'usuario rol permiso acceso'},
    {route: 'security', label: 'Seguridad y respaldos', permission: 'SECURITY_READ', help: 'Revise la seguridad, las sesiones y los registros de respaldo disponibles para esta instalación.', keywords: 'seguridad respaldo backup sesión contraseña'},
    {route: 'audit', label: 'Auditoría de cambios', permission: 'AUDIT_READ', help: 'Consulte quién realizó cada operación y cuándo, para investigar cambios o incidencias.', keywords: 'auditoría historial cambio registro'},
  ]},
  {id: 'setup', label: 'Puesta en marcha', items: [
    {route: 'imports', label: 'Carga inicial de datos', permission: 'DATA_IMPORT_READ', help: 'Utilice las plantillas y revise los resultados de validación antes de importar información.', keywords: 'carga inicial importar excel datos migración'},
    {route: 'pilot', label: 'Validación del piloto', permission: 'PILOT_READ', help: 'Registre el responsable y las evidencias de cada comprobación; haga seguimiento de las incidencias antes de aprobar la puesta en marcha.', keywords: 'piloto checklist validación evidencia producción real'},
    {route: 'systemhealth', label: 'Estado de la instalación', permission: 'SYSTEM_HEALTH_READ', help: 'Consulte las comprobaciones técnicas y sus observaciones. El resultado debe acompañarse de pruebas operativas y de recuperación.', keywords: 'estado sistema salud preflight diagnóstico instalación'},
  ]},
];

export function visibleNavigation(authorities: ReadonlySet<string>): NavigationGroup[] {
  return navigation.map(group => ({...group, items: group.items.filter(item =>
    authorities.has('ROLE_ADMIN') || (authorities.has(item.permission)
      && (item.permissionsAll||[]).every(permission=>authorities.has(permission))),
  )})).filter(group => group.items.length > 0);
}

function normalize(value: string): string {
  return value.normalize('NFD').replace(/[\u0300-\u036f]/g, '').toLocaleLowerCase('es').trim();
}

export function searchNavigation(groups: NavigationGroup[], query: string): NavigationGroup[] {
  const words = normalize(query).split(/\s+/).filter(Boolean);
  if (words.length === 0) return groups;
  return groups.map(group => ({...group, items: group.items.filter(item => {
    const haystack = normalize(`${group.label} ${item.label} ${item.keywords || ''}`);
    return words.every(word => haystack.includes(word));
  })})).filter(group => group.items.length > 0);
}

export function availableRoute(groups: NavigationGroup[], route: string): boolean {
  return groups.some(group => group.items.some(item => item.route === route));
}

export function resolveRoute(groups: NavigationGroup[], requested: string): string {
  return availableRoute(groups, requested) ? requested : groups[0]?.items[0]?.route || '';
}

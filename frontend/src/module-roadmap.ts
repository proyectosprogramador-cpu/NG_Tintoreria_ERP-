/**
 * Roadmap visible únicamente como catálogo informativo. No crea rutas,
 * permisos nuevos, llamadas a API ni operaciones tributarias.
 *
 * "review" significa código en PR no fusionado, NO "disponible".
 */
export type RoadmapStatus = 'review' | 'planned' | 'fiscal';

export type RoadmapModule = {
  id: string;
  title: string;
  status: RoadmapStatus;
  summary: string;
  plannedFeatures: readonly string[];
};

export type RoadmapGroup = {
  id: string;
  title: string;
  modules: readonly RoadmapModule[];
};

export const roadmapStatus: Readonly<Record<RoadmapStatus,{label:string;short:string;explanation:string}>> = {
  review: {
    label: 'Desarrollado · pendiente de integrar',
    short: 'En pruebas',
    explanation: 'Existe código separado en GitHub, pero no está integrado en el backend de Render ni autorizado para operaciones reales.',
  },
  planned: {
    label: 'Por implementar',
    short: 'Próximamente',
    explanation: 'Funcionalidad prevista; aún no existe un módulo utilizable ni una fecha confirmada de habilitación.',
  },
  fiscal: {
    label: 'Pendiente de configuración fiscal',
    short: 'Sin habilitar',
    explanation: 'Requiere validación de datos y régimen con el contador, integración técnica con SUNAT y pruebas antes de emitir documentos reales.',
  },
};

export const roadmapGroups: readonly RoadmapGroup[] = [
  {
    id:'finance-roadmap',title:'Finanzas y tesorería',modules:[
      {id:'accounting',title:'Contabilidad',status:'review',summary:'Plan de cuentas, períodos y asientos de partida doble.',
        plannedFeatures:['Plan de cuentas y naturaleza contable','Períodos abiertos/cerrados','Asientos balanceados y balance de comprobación']},
      {id:'cash-banks',title:'Cajas y bancos',status:'review',summary:'Cuentas de tesorería y movimientos internos vinculados a asientos.',
        plannedFeatures:['Cajas y cuentas bancarias en soles','Ingresos y egresos con asiento','Historial y saldos internos']},
      {id:'receivables',title:'Cuentas por cobrar',status:'review',summary:'Control de deudas de clientes y aplicaciones parciales.',
        plannedFeatures:['Documentos y vencimientos','Cobros parciales y totales','Historial asociado a caja o banco']},
      {id:'payables',title:'Cuentas por pagar',status:'review',summary:'Obligaciones de proveedores y pagos parciales.',
        plannedFeatures:['Vínculo con proveedor y OC','Vencimientos y saldos','Aplicación de pagos y trazabilidad']},
      {id:'transfers',title:'Transferencias internas',status:'review',summary:'Traspasos registrados entre cuentas del ERP; no movimientos bancarios externos.',
        plannedFeatures:['Una partida doble por traspaso','Salida y entrada relacionadas','Bloqueo de duplicados']},
      {id:'cash-counts',title:'Arqueos de caja',status:'review',summary:'Comparación del efectivo contado frente al saldo registrado.',
        plannedFeatures:['Saldo esperado y efectivo contado','Diferencias y observaciones','Sin ajustes automáticos']},
      {id:'reconciliation',title:'Conciliación bancaria',status:'planned',summary:'Conciliación de extractos con movimientos del ERP.',
        plannedFeatures:['Importación de movimientos bancarios','Propuestas de conciliación','Aprobación de diferencias']},
      {id:'bills',title:'Letras por cobrar y pagar',status:'planned',summary:'Canjes, vencimientos, renovaciones y cancelaciones.',
        plannedFeatures:['Emisión y aceptación documental','Vencimientos y renovaciones','Vinculación con deuda original']},
    ],
  },
  {
    id:'billing-roadmap',title:'Facturación y documentos',modules:[
      {id:'invoices',title:'Facturas electrónicas',status:'fiscal',summary:'Emisión y control fiscal integrado con SUNAT.',
        plannedFeatures:['Series y correlativos','XML firmado y respuestas fiscales','Cuentas por cobrar vinculadas']},
      {id:'sales-receipts',title:'Boletas de venta',status:'fiscal',summary:'Comprobantes de venta electrónicos y su estado fiscal.',
        plannedFeatures:['Emisión por operación autorizada','Consulta y conservación de respuesta','Registro comercial y contable']},
      {id:'credit-notes',title:'Notas de crédito',status:'fiscal',summary:'Correcciones documentales vinculadas con comprobantes existentes.',
        plannedFeatures:['Referenciar comprobante origen','Control del motivo','Recalcular saldo sin duplicar cobros']},
      {id:'debit-notes',title:'Notas de débito',status:'fiscal',summary:'Ajustes adicionales autorizados sobre comprobantes anteriores.',
        plannedFeatures:['Motivo y referencia al comprobante','Aumento controlado de deuda','Registro del resultado fiscal']},
      {id:'transport-guides',title:'Guías de remisión electrónica',status:'fiscal',summary:'Traslados de telas, insumos o productos según el tipo de guía aplicable.',
        plannedFeatures:['Remitente o transportista según corresponda','Vehículo, conductor, partida y llegada','Envío y seguimiento GRE']},
      {id:'internal-tickets',title:'Tickets y documentos internos',status:'planned',summary:'Constancias internas de caja, entrega o atención; no equivalen a comprobantes tributarios.',
        plannedFeatures:['Ticket de atención o control','Formato imprimible','Referencia a operación interna']},
      {id:'tax-config',title:'Retenciones y detracciones',status:'fiscal',summary:'Reglas que dependen de la operación y de los datos fiscales de la empresa.',
        plannedFeatures:['Tipo de operación y vigencia de reglas','Constancias y pagos','Conciliación con obligaciones']},
    ],
  },
  {
    id:'hr-roadmap',title:'Personal y planillas',modules:[
      {id:'employees',title:'Trabajadores',status:'review',summary:'Fichas, cargos y áreas implementados en rama de revisión, aún no habilitados para datos laborales reales.',
        plannedFeatures:['Ficha de trabajador y cargo','Documento e ingreso laboral','Desactivación controlada y permisos HR']},
      {id:'contracts-shifts',title:'Contratos y turnos',status:'review',summary:'Contratos administrativos y horarios con historial y restricciones de vigencia, sin cálculos de planilla.',
        plannedFeatures:['Registro y cierre de contratos','Turnos y descansos por área','Historial conservado de trabajadores']},
      {id:'attendance',title:'Asistencia e incidencias',status:'review',summary:'Marcaciones, permisos y revisión de incidencias implementados para pruebas, sin descuentos automáticos.',
        plannedFeatures:['Registro diario de asistencia','Incidencias y justificantes','Aprobación y auditoría de decisiones']},
      {id:'payroll',title:'Planillas y beneficios',status:'planned',summary:'Cálculo de remuneraciones según el régimen laboral confirmado.',
        plannedFeatures:['Conceptos y descuentos','Beneficios y provisiones aplicables','Asientos y exportaciones']},
      {id:'payslips',title:'Boletas de pago',status:'planned',summary:'Documentos de remuneraciones distintos de las boletas de venta.',
        plannedFeatures:['Detalle de remuneraciones','Historial por trabajador','Entrega y acceso privado']},
    ],
  },
  {
    id:'analysis-roadmap',title:'Cierre y control financiero',modules:[
      {id:'ledger-books',title:'Libros y mayor contable',status:'planned',summary:'Consultas por período y formatos contables aplicables.',
        plannedFeatures:['Libro diario y mayor por cuenta','Sustentos por asiento','Exportaciones sujetas a validación']},
      {id:'financial-statements',title:'Estados financieros',status:'planned',summary:'Reportes balanceados tras conciliación de auxiliares y cierres.',
        plannedFeatures:['Balance y resultados','Períodos comparables','Cierre mensual documentado']},
    ],
  },
];

export const roadmapModuleCount = roadmapGroups.reduce((total,group)=>total+group.modules.length,0);

function normalize(value:string):string{
  return value.normalize('NFD').replace(/[\u0300-\u036f]/g,'').toLocaleLowerCase('es').trim();
}

export function filterRoadmap(groups:readonly RoadmapGroup[],query:string):RoadmapGroup[]{
  const words=normalize(query).split(/\s+/).filter(Boolean);
  if(!words.length)return groups.map(group=>({...group,modules:[...group.modules]}));
  return groups.map(group=>({...group,modules:group.modules.filter(module=>
    words.every(word=>normalize(`${group.title} ${module.title} ${module.summary} ${module.plannedFeatures.join(' ')}`).includes(word))
  )})).filter(group=>group.modules.length>0);
}

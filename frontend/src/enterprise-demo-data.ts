import {roadmapGroups, type RoadmapModule, type RoadmapGroup} from './module-roadmap.ts';

export type DemoCompany={
  id:string;name:string;city:string;activity:string;
  taxIdLabel:string;invoicePrefix:string;currency:'PEN';
  customers:number;openOrders:number;employees:number;cashAmount:number;
};

export const demoCompanies:readonly DemoCompany[]=[
  {id:'demo-industrial',name:'Tintorería Industrial Ejemplo',city:'Lima, Perú',
   activity:'Teñido y acabado textil',taxIdLabel:'RUC ficticio · sin validez',
   invoicePrefix:'DEMO-A',currency:'PEN',customers:24,openOrders:16,employees:12,cashAmount:18500},
  {id:'demo-acabados',name:'Acabados Textiles de Muestra',city:'Arequipa, Perú',
   activity:'Lavado, acabado y servicios textiles',taxIdLabel:'RUC ficticio · sin validez',
   invoicePrefix:'DEMO-B',currency:'PEN',customers:18,openOrders:9,employees:8,cashAmount:9250},
  {id:'demo-laboratorio',name:'Laboratorio Color de Prueba',city:'Trujillo, Perú',
   activity:'Muestras, formulación y teñido',taxIdLabel:'RUC ficticio · sin validez',
   invoicePrefix:'DEMO-C',currency:'PEN',customers:11,openOrders:7,employees:5,cashAmount:6100},
];

export type DemoSettings={
  brand:string;
  taxRegime:string;
  laborRegime:string;
  accountingPlan:string;
  electronicProvider:string;
  series:string;
  openingBalances:string;
  rolesPolicy:string;
};
export const demoSettingsDefault=(c:DemoCompany):DemoSettings=>({
  brand:c.name,taxRegime:'PENDIENTE',laborRegime:'PENDIENTE',
  accountingPlan:'PENDIENTE',electronicProvider:'PENDIENTE',series:'',
  openingBalances:'PENDIENTE',rolesPolicy:'PENDIENTE'
});

export const taxOptions=[
  {value:'PENDIENTE',label:'Por validar con el contador'},
  {value:'RMT',label:'Régimen MYPE Tributario (solo vista preliminar)'},
  {value:'RG',label:'Régimen General (solo vista preliminar)'},
  {value:'RER',label:'Régimen Especial (solo vista preliminar)'},
];
export const laborOptions=[
  {value:'PENDIENTE',label:'Por validar con asesor laboral'},
  {value:'GENERAL',label:'Régimen laboral general (referencial)'},
  {value:'MICRO',label:'Microempresa inscrita: por validar'},
  {value:'PEQUENA',label:'Pequeña empresa inscrita: por validar'}
];
export const pendingOptions=[
  {value:'PENDIENTE',label:'Pendiente de verificación'},
  {value:'EN_REVISION',label:'Información en revisión'},
  {value:'REVISADO',label:'Marcado como revisado solo en esta demostración'}
];

export type DemoRow={label:string;detail:string;amount:string;status:string};
export type DemoPreview={description:string;columns:readonly [string,string,string,string];rows:readonly DemoRow[];footnote:string};

const financial:DemoPreview={
 description:'Ejemplo de registro financiero interno y control de saldos; sin transacciones.',
 columns:['Referencia ficticia','Concepto de ejemplo','Importe referencial','Estado de demostración'],
 rows:[
  {label:'DEMO-CXC-001',detail:'Saldo de cliente por servicio textil',amount:'S/ 2,500.00',status:'Pendiente'},
  {label:'DEMO-ING-001',detail:'Cobro parcial vinculado a caja',amount:'S/ 1,000.00',status:'Aplicado (ejemplo)'},
  {label:'DEMO-CXP-001',detail:'Compra de insumos químicos',amount:'S/ 780.00',status:'Pendiente'},
 ],
 footnote:'Los importes no proceden de la base de datos. No se registran cobros, asientos ni bancos reales.'
};
const treasury:DemoPreview={
 description:'Ejemplo de caja, bancos, conciliación de extractos y control diario.',
 columns:['Referencia ficticia','Movimiento ilustrativo','Importe de prueba','Estado de demostración'],
 rows:[
  {label:'DEMO-CAJA-01',detail:'Efectivo contado para el cierre del día',amount:'S/ 1,250.00',status:'Revisión ilustrativa'},
  {label:'DEMO-BCO-02',detail:'Movimiento bancario por conciliar',amount:'S/ 350.00',status:'Sin conciliar'},
  {label:'DEMO-TRF-03',detail:'Transferencia entre cuentas del ERP',amount:'S/ 200.00',status:'Simulado'},
 ],
 footnote:'No consulta entidades bancarias, no acepta archivos reales y no modifica saldos.'
};
const letters:DemoPreview={
 description:'Letras vinculadas a documentos originales, con vencimientos y pagos parciales simulados.',
 columns:['Letra de prueba','Deuda que representa','Principal ficticio','Estado de demostración'],
 rows:[
  {label:'DEMO-LC-001',detail:'Cuenta por cobrar DEMO-CXC-001',amount:'S/ 1,500.00',status:'Aceptación simulada'},
  {label:'DEMO-LP-002',detail:'Cuenta por pagar DEMO-CXP-001',amount:'S/ 780.00',status:'Por vencer'},
 ],
 footnote:'No genera títulos valores legales, firmas, pagarés ni cobros. Una letra no suma una segunda deuda.'
};
const hr:DemoPreview={
 description:'Vista inicial de gestión de personal, contratos, turnos y asistencia ficticios.',
 columns:['Trabajador ficticio','Puesto simulado','Referencia de horario','Estado de demostración'],
 rows:[
  {label:'Colaborador DEMO-01',detail:'Operador de máquina de teñido',amount:'Turno mañana',status:'Activo (ejemplo)'},
  {label:'Colaborador DEMO-02',detail:'Laboratorio y control de color',amount:'Turno tarde',status:'Activo (ejemplo)'},
  {label:'Colaborador DEMO-03',detail:'Almacén de insumos',amount:'Turno mañana',status:'Asistencia simulada'},
 ],
 footnote:'No se muestran personas reales ni DNI; no existen fichas laborales reales ni marcaciones.'
};
const payroll:DemoPreview={
 description:'Maqueta de planillas sin cálculo de derechos, aportes, retenciones ni beneficios.',
 columns:['Referencia ficticia','Concepto ilustrativo','Importe de ejemplo','Validación'],
 rows:[
  {label:'DEMO-PLAN-12',detail:'Remuneración bruta de un caso ficticio',amount:'S/ 1,800.00',status:'Cálculo deshabilitado'},
  {label:'DEMO-DESC-01',detail:'Descuentos y aportes según régimen',amount:'Por configurar',status:'Sin reglas aprobadas'},
  {label:'DEMO-BOLETA',detail:'Boleta de pago de trabajador',amount:'No emitida',status:'Bloqueada'},
 ],
 footnote:'Estos importes no constituyen una liquidación laboral. Se necesita régimen laboral validado.'
};
const fiscal:DemoPreview={
 description:'Ejemplo del circuito de comprobantes, guías, series y respuestas SUNAT.',
 columns:['Documento ficticio','Operación prevista','Importe de ejemplo','Estado fiscal'],
 rows:[
  {label:'DEMO-F001-000001',detail:'Factura de servicio de teñido',amount:'S/ 1,500.00',status:'No emitida'},
  {label:'DEMO-B001-000001',detail:'Boleta de venta',amount:'S/ 80.00',status:'No emitida'},
  {label:'DEMO-GRE-000001',detail:'Guía de remisión para traslado de rollos',amount:'Sin importe',status:'No emitida'},
 ],
 footnote:'Los números son falsos: no existen XML firmados, CDR ni comprobantes enviados a SUNAT.'
};
const operational:DemoPreview={
 description:'Ejemplos de órdenes y trazabilidad para una tintorería industrial.',
 columns:['Referencia de prueba','Etapa operativa','Cantidad ficticia','Estado de demostración'],
 rows:[
  {label:'DEMO-OP-001',detail:'Teñido de tela poliéster',amount:'620 kg',status:'Programada'},
  {label:'DEMO-LAB-002',detail:'Receta para muestra de color',amount:'2 muestras',status:'En revisión'},
  {label:'DEMO-ENT-003',detail:'Despacho de rollos liberados',amount:'18 rollos',status:'Pendiente'},
 ],
 footnote:'Este tablero es demostrativo. Los módulos operativos reales continúan separados.'
};

export function previewFor(moduleId:string):DemoPreview{
 if(['employees','attendance'].includes(moduleId))return hr;
 if(['payroll','payslips'].includes(moduleId))return payroll;
 if(['reconciliation','cash-counts','transfers','cash-banks'].includes(moduleId))return treasury;
 if(['bills','letters'].includes(moduleId))return letters;
 if(['invoices','sales-receipts','credit-notes','debit-notes','transport-guides','tax-config','internal-tickets'].includes(moduleId))return fiscal;
 if(['accounting','receivables','payables','ledger-books','financial-statements'].includes(moduleId))return financial;
 return operational;
}

export function allDemoModules():readonly RoadmapModule[]{
 return roadmapGroups.flatMap(group=>group.modules);
}
export function demoGroupFor(moduleId:string):RoadmapGroup|undefined{
 return roadmapGroups.find(group=>group.modules.some(m=>m.id===moduleId));
}

export const activationChecklist=[
 {key:'identity',label:'Identidad y RUC verificados de la empresa',help:'Razón social, dirección fiscal y actividad económica.'},
 {key:'tenant',label:'Aislamiento de datos por empresa',help:'Base de datos/almacenamiento/usuarios y copias separadas.'},
 {key:'regimes',label:'Régimen tributario y laboral validados',help:'Documentación y cálculos aceptados por el contador y asesor laboral.'},
 {key:'finance',label:'Saldos de apertura y plan contable revisados',help:'Auxiliares, bancos, cuentas, moneda y diferencias conciliadas.'},
 {key:'fiscal',label:'Series, certificado y conexión tributaria',help:'Solo cuando se habilite emisión SUNAT de forma segura.'},
 {key:'qa',label:'Pruebas, permisos y recuperación aprobados',help:'Pruebas con personal, autorizaciones, respaldo restaurado y aceptación.'}
] as const;

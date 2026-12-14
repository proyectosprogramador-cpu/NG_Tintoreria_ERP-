import React,{useEffect,useMemo,useState} from 'react';
import {roadmapGroups,roadmapStatus,type RoadmapModule} from './module-roadmap';
import {
  activationChecklist,demoCompanies,demoSettingsDefault,
  laborOptions,pendingOptions,previewFor,taxOptions,type DemoSettings
} from './enterprise-demo-data';
import './enterprise-demo.css';

type DemoSection='modules'|'company'|'activation';
type Props={
  initialModule?:string;
  onReturnToCatalog:()=>void;
};

const PEN=(value:number)=>new Intl.NumberFormat('es-PE',{style:'currency',currency:'PEN',maximumFractionDigits:0}).format(value);
const all=roadmapGroups.flatMap(group=>group.modules);
const demoGroupFor=(moduleId:string)=>roadmapGroups.find(group=>group.modules.some(m=>m.id===moduleId));

function DemoFlag(){
 return <span className="enterprise-demo-flag" aria-label="Demostración con datos ficticios">DEMO · DATOS FICTICIOS</span>;
}

export function EnterpriseDemo({initialModule,onReturnToCatalog}:Props){
 const [companyId,setCompanyId]=useState(demoCompanies[0].id);
 const company=demoCompanies.find(c=>c.id===companyId)??demoCompanies[0];
 const [settings,setSettings]=useState<DemoSettings>(()=>demoSettingsDefault(demoCompanies[0]));
 const [section,setSection]=useState<DemoSection>('modules');
 const [moduleId,setModuleId]=useState(initialModule&&all.some(x=>x.id===initialModule)?initialModule:'accounting');
 const [moduleQuery,setModuleQuery]=useState('');
 const [showSettingsPreview,setShowSettingsPreview]=useState(false);
 const selectedModule=all.find(x=>x.id===moduleId)??all[0];
 const group=demoGroupFor(selectedModule.id);
 const preview=previewFor(selectedModule.id);
 const matches=useMemo(()=>{
  const needle=moduleQuery.normalize('NFD').replace(/[\u0300-\u036f]/g,'').toLocaleLowerCase('es').trim();
  return roadmapGroups.map(g=>({...g,modules:g.modules.filter(m=>{
   const label=(m.title+' '+m.summary+' '+m.plannedFeatures.join(' ')).normalize('NFD')
     .replace(/[\u0300-\u036f]/g,'').toLocaleLowerCase('es');
   return label.includes(needle);
  })})).filter(g=>g.modules.length>0);
 },[moduleQuery]);

 useEffect(()=>{
  if(initialModule&&all.some(x=>x.id===initialModule)){
   setModuleId(initialModule);
   setSection('modules');
  }
 },[initialModule]);

 function changeCompany(nextId:string){
  const next=demoCompanies.find(c=>c.id===nextId);
  if(!next)return;
  setCompanyId(next.id);
  setSettings(demoSettingsDefault(next));
  setSection('modules');
  setModuleId('accounting');
  setModuleQuery('');
  setShowSettingsPreview(false);
 }
 function openModule(id:string){
  setModuleId(id);setSection('modules');
 }
 function update<K extends keyof DemoSettings>(name:K,value:DemoSettings[K]){
  setSettings(previous=>({...previous,[name]:value}));
 }
 const cards=[
  {label:'Pedidos en ejemplo',value:String(company.openOrders),detail:'No son pedidos de producción'},
  {label:'Clientes ficticios',value:String(company.customers),detail:'Sin datos personales reales'},
  {label:'Colaboradores ficticios',value:String(company.employees),detail:'Sin expedientes laborales'},
  {label:'Saldo ilustrativo',value:PEN(company.cashAmount),detail:'No representa caja o banco real'},
 ];
 const previewTags=[
  {label:'Régimen tributario',value:taxOptions.find(x=>x.value===settings.taxRegime)?.label||'Pendiente'},
  {label:'Régimen laboral',value:laborOptions.find(x=>x.value===settings.laborRegime)?.label||'Pendiente'},
  {label:'Plan contable',value:pendingOptions.find(x=>x.value===settings.accountingPlan)?.label||'Pendiente'},
  {label:'Emisión electrónica',value:pendingOptions.find(x=>x.value===settings.electronicProvider)?.label||'Pendiente'},
 ];

 return <div className="enterprise-demo" data-testid="enterprise-demo" data-mode="simulation">
  <section className="enterprise-demo-banner">
   <div className="enterprise-demo-intro">
    <DemoFlag/>
    <h2>Explorador empresarial de NG Tintorería ERP</h2>
    <p>Recorre las pantallas y configura escenarios sin registrar información real.
     La demostración no utiliza módulos financieros del servidor, no emite comprobantes
     y nunca modifica la configuración de la empresa instalada.</p>
   </div>
   <div className="enterprise-demo-company-choice">
    <label htmlFor="demo-company-choice">Empresa ficticia que desea visualizar</label>
    <select id="demo-company-choice" value={company.id} onChange={event=>changeCompany(event.target.value)}>
     {demoCompanies.map(c=><option key={c.id} value={c.id}>{c.name} · DEMO</option>)}
    </select>
    <small>{company.city} · {company.activity}</small>
   </div>
  </section>

  <div className="enterprise-demo-tabs" role="tablist" aria-label="Secciones de la demostración">
   {[
    {id:'modules',label:'Explorar módulos'},
    {id:'company',label:'Configurar empresa · simulación'},
    {id:'activation',label:'Requisitos de activación'}
   ].map(tab=><button key={tab.id} type="button" role="tab" aria-selected={section===tab.id}
     className={section===tab.id?'selected':''} onClick={()=>setSection(tab.id as DemoSection)}>{tab.label}</button>)}
  </div>

  <div className="enterprise-demo-metrics" aria-label="Indicadores de prueba, no reales">
   {cards.map(card=><div className="enterprise-demo-stat" key={card.label}>
    <span>{card.label}</span><strong>{card.value}</strong><small>{card.detail}</small>
   </div>)}
  </div>

  {section==='modules'&&<div className="enterprise-demo-layout">
   <aside className="enterprise-demo-directory" aria-label="Menú de módulos de demostración">
     <label htmlFor="demo-module-search">Buscar módulo en la demostración</label>
     <input id="demo-module-search" type="search" placeholder="Contabilidad, planillas, guías..."
       value={moduleQuery} onChange={event=>setModuleQuery(event.target.value)}/>
     <div className="enterprise-demo-dir-scroll">
      {matches.map(g=><div key={g.id} className="enterprise-demo-menu-group">
       <h3>{g.title}</h3>
       {g.modules.map(m=><button key={m.id} type="button"
         className={m.id===moduleId?'enterprise-demo-dir-item active':'enterprise-demo-dir-item'}
         aria-current={m.id===moduleId?'page':undefined}
         onClick={()=>openModule(m.id)}>
         <span>{m.title}</span><small>{roadmapStatus[m.status].short}</small>
       </button>)}
      </div>)}
      {!matches.length&&<p>No hay módulos que coincidan con la búsqueda.</p>}
     </div>
   </aside>
   <section className="enterprise-demo-workspace" aria-label="Vista ilustrativa del módulo">
    <div className="enterprise-demo-workspace-head">
     <div><small>{group?.title||'ERP empresarial'} · vista de ejemplo</small>
      <h3>{selectedModule.title}</h3><p>{selectedModule.summary}</p>
     </div>
     <span className="enterprise-demo-state">Solo visualización</span>
    </div>
    <div className="enterprise-demo-datalabel">
     <span>Datos completamente ficticios</span>
     <span>No conectado a Render PostgreSQL</span>
    </div>
    <div className="enterprise-demo-preview-description">{preview.description}</div>
    <div className="enterprise-demo-table-scroll">
     <table className="enterprise-demo-table"><thead><tr>
      {preview.columns.map((col,i)=><th key={i}>{col}</th>)}
     </tr></thead><tbody>
      {preview.rows.map((row,i)=><tr key={i}>
       <td><strong>{row.label}</strong></td><td>{row.detail}</td>
       <td>{row.amount}</td><td><span className="enterprise-demo-row-state">{row.status}</span></td>
      </tr>)}
     </tbody></table>
    </div>
    <p className="enterprise-demo-footnote">{preview.footnote}</p>
    <div className="enterprise-demo-actions">
     <button type="button" disabled aria-label={'Registrar en '+selectedModule.title+' no disponible'}>+ Registrar operación real</button>
     <button type="button" disabled aria-label={'Activar '+selectedModule.title+' no disponible'}>Activar módulo</button>
     <button type="button" className="enterprise-demo-textaction" onClick={()=>setSection('activation')}>Ver requisitos de activación</button>
    </div>
    <div className="enterprise-demo-coming">
     <h4>Qué contempla este módulo</h4>
     <ul>{selectedModule.plannedFeatures.map(x=><li key={x}>{x}</li>)}</ul>
    </div>
   </section>
  </div>}

  {section==='company'&&<section className="enterprise-demo-config">
   <div className="enterprise-demo-config-header">
    <div><h3>Ficha de configuración por empresa</h3>
     <p>Visualiza cómo se personalizaría la misma aplicación para una tintorería diferente.
      Los cambios de esta ficha existen únicamente mientras permaneces en la vista.</p>
    </div>
    <span className="enterprise-demo-state">No guarda datos</span>
   </div>
   <div className="enterprise-demo-config-grid">
    <label>Nombre comercial (solo maqueta)
     <input value={settings.brand} maxLength={100} onChange={e=>update('brand',e.target.value)}
       placeholder="Tintorería de demostración"/></label>
    <label>Identificación fiscal
     <input disabled value={company.taxIdLabel} aria-label="RUC sin datos reales"/></label>
    <label>Régimen tributario ilustrativo
     <select value={settings.taxRegime} onChange={e=>update('taxRegime',e.target.value)}>
      {taxOptions.map(x=><option value={x.value} key={x.value}>{x.label}</option>)}
     </select></label>
    <label>Régimen laboral ilustrativo
     <select value={settings.laborRegime} onChange={e=>update('laborRegime',e.target.value)}>
      {laborOptions.map(x=><option value={x.value} key={x.value}>{x.label}</option>)}
     </select></label>
    <label>Plan contable y saldos iniciales
     <select value={settings.accountingPlan} onChange={e=>update('accountingPlan',e.target.value)}>
      {pendingOptions.map(x=><option value={x.value} key={x.value}>{x.label}</option>)}
     </select></label>
    <label>Proveedor / modalidad de comprobantes
     <select value={settings.electronicProvider} onChange={e=>update('electronicProvider',e.target.value)}>
      {pendingOptions.map(x=><option value={x.value} key={x.value}>{x.label}</option>)}
     </select></label>
    <label>Revisión de saldos de apertura
     <select value={settings.openingBalances} onChange={e=>update('openingBalances',e.target.value)}>
      {pendingOptions.map(x=><option value={x.value} key={x.value}>{x.label}</option>)}
     </select></label>
    <label>Política de usuarios, roles y autorizaciones
     <select value={settings.rolesPolicy} onChange={e=>update('rolesPolicy',e.target.value)}>
      {pendingOptions.map(x=><option value={x.value} key={x.value}>{x.label}</option>)}
     </select></label>
    <label>Series de comprobantes (solo ejemplo)
     <input value={settings.series} maxLength={25}
       onChange={e=>update('series',e.target.value.replace(/[^a-zA-Z0-9,\- ]/g,''))}
       placeholder="No configurar series reales aquí"/></label>
   </div>
   <div className="enterprise-demo-config-actions">
    <button type="button" onClick={()=>setShowSettingsPreview(v=>!v)}>
     {showSettingsPreview?'Ocultar vista previa':'Ver resumen de configuración ficticia'}
    </button>
    <button type="button" disabled aria-label="Guardar configuración empresarial real no disponible">Guardar configuración real</button>
    <button type="button" onClick={()=>{setSettings(demoSettingsDefault(company));setShowSettingsPreview(false)}}>Restablecer ejemplo</button>
   </div>
   {showSettingsPreview&&<div className="enterprise-demo-config-summary" role="status">
     <h4>{settings.brand.trim()||'Empresa ficticia sin nombre'}</h4>
     <div>{previewTags.map(x=><p key={x.label}><strong>{x.label}:</strong> {x.value}</p>)}</div>
     <p>Serie ilustrativa: {settings.series.trim()||'Sin configurar'}.</p>
     <p className="enterprise-demo-footnote">Las selecciones no validan elegibilidad de un régimen, no calculan tributos o beneficios y nunca activan los módulos.</p>
   </div>}
  </section>}

  {section==='activation'&&<section className="enterprise-demo-activation">
   <div className="enterprise-demo-config-header">
    <div><h3>Antes de activar una empresa real</h3>
     <p>El mismo código podrá adaptarse a varias tintorerías, pero los datos, usuarios,
      archivos, permisos y configuraciones deben quedar aislados antes de habilitar el servicio.</p>
    </div>
   </div>
   <div className="enterprise-demo-activation-grid">
    {activationChecklist.map((item,index)=><div key={item.key} className="enterprise-demo-gate">
     <span className="enterprise-demo-gate-number">{String(index+1).padStart(2,'0')}</span>
     <div><strong>{item.label}</strong><p>{item.help}</p></div>
     <span className="enterprise-demo-gate-status">Pendiente</span>
    </div>)}
   </div>
   <div className="enterprise-demo-important">
     <h4>La activación está bloqueada deliberadamente</h4>
     <p>Este entorno web es una aplicación de una sola empresa. El selector de arriba cambia
      únicamente ejemplos. **No existe todavía un administrador de empresas reales ni aislamiento
      multiempresa de base de datos en producción.**</p>
     <p>Una empresa nueva necesitará su instalación o espacio de datos aislado, usuarios propios,
      respaldo, parámetros contables y laborales aprobados, permisos y pruebas antes del Go-Live.</p>
     <button type="button" disabled aria-label="Activar empresa en producción no disponible">Activar esta empresa en producción</button>
    </div>
  </section>}

  <div className="enterprise-demo-footer">
   <span>Modo demostración · Información ficticia · Sin escritura en servicios reales</span>
   <button type="button" onClick={onReturnToCatalog}>Regresar al mapa completo del ERP</button>
  </div>
 </div>;
}

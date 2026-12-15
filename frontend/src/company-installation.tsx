import React,{useEffect,useState} from 'react';
import './company-installation.css';

type Row=Record<string,any>;
type Props={canWrite:boolean;canReview:boolean;canOpenCompany:boolean;onError:(message:string)=>void;onNavigateCompany:()=>void};
type FormData={
  installationKey:string;taxRegime:string;laborRegime:string;accountingPlan:string;
  taxEvidenceReference:string;laborEvidenceReference:string;
  openingBalancesReference:string;configurationNotes:string;
};
const initial:FormData={
 installationKey:'',taxRegime:'UNCONFIRMED',laborRegime:'UNCONFIRMED',
 accountingPlan:'UNCONFIRMED',taxEvidenceReference:'',laborEvidenceReference:'',
 openingBalancesReference:'',configurationNotes:''
};
const tax=[
  ['UNCONFIRMED','Por confirmar con contador'],['RMT','Régimen MYPE Tributario (declarado)'],
  ['GENERAL','Régimen General (declarado)'],['RER','Régimen Especial (declarado)'],
  ['OTHER','Otro (requiere sustento)']
];
const labor=[
  ['UNCONFIRMED','Por confirmar con especialista'],['GENERAL','General (declarado)'],
  ['MICRO','Microempresa (declarado)'],['SMALL','Pequeña empresa (declarado)'],
  ['OTHER','Otro (requiere sustento)']
];
const charts=[['UNCONFIRMED','Pendiente'],['PCGE','PCGE (referencial)'],['CUSTOM','Personalizado (por revisar)']];
async function api(path:string,opts:RequestInit={}):Promise<any>{
  const token=localStorage.getItem('ngerp_token')||'';
  const headers:Record<string,string>={'Content-Type':'application/json'};
  if(token)headers.Authorization='Bearer '+token;
  const response=await fetch('/api/company/installation'+path,{...opts,headers});
  const raw=await response.text();let data:any;
  try{data=raw?JSON.parse(raw):null}catch{data=raw}
  if(!response.ok)throw new Error(data?.message||data?.error||raw||'Error consultando instalación');
  return data;
}
function formFrom(c:Row):FormData{
 return {
  installationKey:c.installation_key||'',taxRegime:c.tax_regime||'UNCONFIRMED',
  laborRegime:c.labor_regime||'UNCONFIRMED',accountingPlan:c.accounting_plan||'UNCONFIRMED',
  taxEvidenceReference:c.tax_evidence_reference||'',laborEvidenceReference:c.labor_evidence_reference||'',
  openingBalancesReference:c.opening_balances_reference||'',configurationNotes:c.configuration_notes||''
 };
}

export function CompanyInstallation({canWrite,canReview,canOpenCompany,onError,onNavigateCompany}:Props){
 const [profile,setProfile]=useState<Row|null>(null);
 const [readiness,setReadiness]=useState<Row|null>(null);
 const [history,setHistory]=useState<Row[]>([]);
 const [form,setForm]=useState<FormData>(initial);
 const [busy,setBusy]=useState(false);
 const [message,setMessage]=useState('');
 const [dirty,setDirty]=useState(false);

 const refresh=async()=>{
  const [c,r,h]=await Promise.all([api(''),api('/readiness'),api('/history')]);
  setProfile(c);setReadiness(r);setHistory(h);setForm(formFrom(c));setDirty(false);
 };
 useEffect(()=>{refresh().catch((e:Error)=>onError(e.message))},[]);
 function change(name:keyof FormData,value:string){
  setForm(v=>({...v,[name]:value}));setDirty(true);
 }
 async function action(fn:()=>Promise<unknown>,text:string){
  if(busy)return;
  try{
   setBusy(true);setMessage('');
   await fn();await refresh();setMessage(text);
  }catch(err:any){setMessage('Error: '+(err?.message||'No se guardó la configuración'))}
  finally{setBusy(false)}
 }
 const save=(e:React.FormEvent)=>{e.preventDefault();if(!profile||!canWrite)return;
   void action(()=>api('',{method:'PUT',body:JSON.stringify({version:profile.version,...form})}),
     'Configuración guardada como borrador. Ningún módulo se ha activado.');
 };
 const requestReview=()=>{
  if(!profile||!canReview||dirty)return;
  void action(()=>api('/request-review',{method:'POST',body:JSON.stringify({version:profile.version})}),
    'Revisión solicitada. Finanzas, Recursos Humanos, Planillas y SUNAT permanecen bloqueados.');
 };

 const ready:readonly [string,string,string][]=[
  ['identityEntered','Datos legales de la empresa','Razón social, RUC y dirección del registro real.'],
  ['taxRegimeSelected','Régimen tributario propuesto','Validación externa pendiente del contador.'],
  ['laborRegimeSelected','Régimen laboral propuesto','Elegibilidad pendiente de especialista laboral.'],
  ['accountingPlanSelected','Plan contable seleccionado','Debe reconciliarse con saldos de apertura.'],
  ['taxEvidenceEntered','Referencia tributaria registrada','Debe corresponder a una verificación documentada.'],
  ['laborEvidenceEntered','Referencia laboral registrada','Requiere documentación de respaldo.'],
  ['openingBalancesReferenceEntered','Referencia de apertura financiera','No implica saldos conciliados ni aceptados.']
 ];
 return <div className="enterprise-setup">
  <div className="enterprise-setup-header">
   <div><h2>Configuración empresarial de la instalación</h2>
    <p>Defina parámetros que serán revisados antes de activar servicios en esta tintorería.</p>
   </div>
   <span className="enterprise-setup-lock">Módulos sensibles bloqueados</span>
  </div>
  <div className="enterprise-setup-warning">
    <strong>Una instalación, una empresa.</strong> Estos datos pertenecen a la base de esta tintorería.
    No es un selector de empresas reales. Elegir regímenes o solicitar revisión no verifica
    información ante SUNAT ni habilita emisión, contabilidad, planillas o pagos.
  </div>
  {message&&<div className={message.startsWith('Error:')?'enterprise-setup-message error':'enterprise-setup-message'} role="status">{message}</div>}
  <div className="enterprise-setup-grid">
   <section className="enterprise-setup-panel">
    <div className="enterprise-setup-section-title"><h3>Parámetros de la instalación</h3>
     {canOpenCompany&&<button type="button" onClick={onNavigateCompany}>Abrir datos legales</button>}
    </div>
    <form className="enterprise-setup-form" onSubmit={save}>
     <label>Código interno de instalación *
      <input required value={form.installationKey} maxLength={40}
       onChange={e=>change('installationKey',e.target.value.toUpperCase().replace(/[^A-Z0-9_-]/g,''))}
       disabled={!canWrite}/></label>
     <label>Régimen tributario declarado
      <select value={form.taxRegime} onChange={e=>change('taxRegime',e.target.value)} disabled={!canWrite}>
       {tax.map(([key,label])=><option key={key} value={key}>{label}</option>)}
      </select></label>
     <label>Régimen laboral declarado
      <select value={form.laborRegime} onChange={e=>change('laborRegime',e.target.value)} disabled={!canWrite}>
       {labor.map(([key,label])=><option key={key} value={key}>{label}</option>)}
      </select></label>
     <label>Plan contable de referencia
      <select value={form.accountingPlan} onChange={e=>change('accountingPlan',e.target.value)} disabled={!canWrite}>
       {charts.map(([key,label])=><option key={key} value={key}>{label}</option>)}
      </select></label>
     <label>Referencia del sustento tributario
      <input value={form.taxEvidenceReference} maxLength={160} disabled={!canWrite}
       onChange={e=>change('taxEvidenceReference',e.target.value)}
       placeholder="Documento, acta o consulta del contador"/></label>
     <label>Referencia del sustento laboral
      <input value={form.laborEvidenceReference} maxLength={160} disabled={!canWrite}
       onChange={e=>change('laborEvidenceReference',e.target.value)}
       placeholder="Acta o documento de verificación laboral"/></label>
     <label>Referencia de saldos iniciales
      <input value={form.openingBalancesReference} maxLength={160} disabled={!canWrite}
       onChange={e=>change('openingBalancesReference',e.target.value)}
       placeholder="Informe de apertura contable"/></label>
     <label className="enterprise-setup-full">Observaciones internas
      <textarea value={form.configurationNotes} maxLength={500} rows={3}
       disabled={!canWrite} onChange={e=>change('configurationNotes',e.target.value)}/></label>
     <div className="enterprise-setup-actions">
      {canWrite&&<button className="primary" type="submit" disabled={!dirty||busy||form.installationKey.length<4}>
        {busy?'Guardando…':'Guardar borrador'}
      </button>}
      {canReview&&<button type="button" onClick={requestReview}
         disabled={dirty||busy||!profile||profile.review_status==='REVIEW_REQUESTED'}>
         Solicitar revisión
       </button>}
     </div>
    </form>
    <p className="enterprise-setup-meta">
      Estado: <strong>{profile?.review_status==='REVIEW_REQUESTED'?'Revisión solicitada':'Borrador'}</strong>
      {' · '}Versión {profile?.version||'—'}
      {' · '}Última actualización: {profile?.updated_by||'—'}
    </p>
   </section>
   <section className="enterprise-setup-panel">
    <h3>Preparación y restricciones</h3>
    <p className="enterprise-setup-explain">Los indicadores muestran datos introducidos,
      no certifican que el régimen elegido sea correcto.</p>
    <div className="enterprise-setup-checks">
      {ready.map(([key,label,help])=><div key={key} className="enterprise-setup-check">
       <span className={readiness?.[key]?'enterprise-setup-mark yes':'enterprise-setup-mark'}>{readiness?.[key]?'✓':'○'}</span>
       <div><strong>{label}</strong><p>{help}</p></div>
      </div>)}
    </div>
    <h4>Estado real de los módulos</h4>
    {(readiness?.modules||[]).map((module:Row)=><div className="enterprise-setup-module" key={module.module}>
     <span>{module.module.replaceAll('_',' ')}</span><strong>Bloqueado</strong>
     <small>{module.reason}</small>
    </div>)}
    <p className="enterprise-setup-explain"><strong>Activación:</strong> no existe aún un
      botón de habilitación. Se requiere un flujo posterior con autorización, aislamiento
      de datos, permisos, pruebas y copia de seguridad restaurable.</p>
   </section>
  </div>
  <section className="enterprise-setup-panel">
    <h3>Historial de configuración</h3>
    <div className="tablewrap"><table><thead><tr>
     <th>Versión</th><th>Evento</th><th>Usuario</th><th>Estado</th><th>Fecha</th>
    </tr></thead><tbody>
     {history.map((h:Row)=><tr key={h.version}>
       <td>{h.version}</td><td>{h.event==='REQUEST_REVIEW'?'Revisión solicitada':'Actualización'}</td>
       <td>{h.actor}</td><td>{h.review_status}</td><td>{String(h.created_at||'').replace('T',' ').slice(0,19)}</td>
     </tr>)}
    </tbody></table></div>
    {!history.length&&<p>Esta instalación todavía no tiene cambios documentados.</p>}
  </section>
 </div>;
}

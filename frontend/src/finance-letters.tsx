import React,{useEffect,useMemo,useState} from 'react';
import './finance.css';

type Row=Record<string,any>;
type Side='AR'|'AP';
type Props={side:Side;canWrite:boolean;canPay:boolean;onError:(message:string)=>void};
const today=()=>new Date().toLocaleDateString('en-CA',{timeZone:'America/Lima'});
const plusDays=(days:number)=>{const d=new Date(today()+'T12:00:00');d.setDate(d.getDate()+days);return d.toLocaleDateString('en-CA',{timeZone:'America/Lima'})};
const PEN=(v:any)=>new Intl.NumberFormat('es-PE',{style:'currency',currency:'PEN'}).format(Number(v||0));
const statuses:Record<string,string>={REGISTERED:'Registrada',ACCEPTED:'Aceptada',PARTIAL:'Pago parcial',
 PAID:'Pagada',CANCELLED:'Cancelada',RENEWED:'Renovada'};
const initial=()=>({obligationId:'',issueDate:today(),dueDate:plusDays(30),principal:'',notes:'',requestKey:crypto.randomUUID()});
const payBlank=()=>({walletId:'',date:today(),amount:'',requestKey:crypto.randomUUID()});
const renewBlank=()=>({issueDate:today(),dueDate:plusDays(30),reason:''});
const validPositive=(raw:string)=>/^\d+(?:\.\d{1,2})?$/.test(raw)&&Number(raw)>0;
async function api(path:string,opts:RequestInit={}):Promise<any>{
 const t=localStorage.getItem('ngerp_token')||'';
 const headers:Record<string,string>={'Content-Type':'application/json'};
 if(t)headers.Authorization='Bearer '+t;
 const response=await fetch(path,{...opts,headers});
 const txt=await response.text();let body:any=null;
 try{body=txt?JSON.parse(txt):null}catch{body=txt}
 if(!response.ok)throw new Error(body?.message||body?.error||txt||'No se pudo procesar la operación');
 return body;
}

export function FinanceLetters({side,canWrite,canPay,onError}:Props){
 const ar=side==='AR',url='/api/finance/letters/'+(ar?'receivables':'payables');
 const aux='/api/finance/'+(ar?'receivables':'payables');
 const [letters,setLetters]=useState<Row[]>([]),[obligations,setObligations]=useState<Row[]>([]),[wallets,setWallets]=useState<Row[]>([]);
 const [selected,setSelected]=useState<Row|null>(null),[form,setForm]=useState(initial),[payment,setPayment]=useState(payBlank);
 const [reason,setReason]=useState(''),[renew,setRenew]=useState(renewBlank);
 const [action,setAction]=useState<'pay'|'cancel'|'renew'|null>(null),[creating,setCreating]=useState(false);
 const [statusFilter,setStatusFilter]=useState('ALL'),[query,setQuery]=useState(''),[busy,setBusy]=useState(false),[message,setMessage]=useState('');
 const refresh=async()=>{
  const [ls,auxiliaries,available]=await Promise.all([
   api(url),api(aux),canPay?api('/api/finance/wallets'):Promise.resolve([])
  ]);
  setLetters(ls);setObligations(auxiliaries);setWallets(available);
 };
 useEffect(()=>{
   setSelected(null);setMessage('');setCreating(false);setAction(null);setForm(initial());setPayment(payBlank());
   refresh().catch((e:Error)=>onError(e.message));
 },[side]);
 const availableDebts=useMemo(()=>obligations.filter(o=>Number(o.outstanding)>0),[obligations]);
 const selectedDebt=availableDebts.find(o=>o.id===form.obligationId);
 const entries=useMemo(()=>letters.filter(l=>{
  const text=[l.letter_number,l.party_name,l.document_reference,l.obligation_number].join(' ').toLocaleLowerCase('es');
  return (statusFilter==='ALL'||l.effective_status===statusFilter)&&text.includes(query.trim().toLocaleLowerCase('es'));
 }),[letters,query,statusFilter]);
 const loadOne=async(id:string)=>{
   try{setSelected(await api(url+'/'+id));setAction(null);setPayment(payBlank());setReason('');setRenew(renewBlank());setMessage('')}
   catch(e:any){onError(e.message)}
 };
 async function actionRequest(endpoint:string,body:any|undefined,done:string,after?:'new'){
  if(busy)return;
  try{
   setBusy(true);setMessage('');
   const response=await api(endpoint,{method:'POST',...(body===undefined?{}:{body:JSON.stringify(body)})});
   await refresh();
   if(after==='new'){setForm(initial());setCreating(false)}
   setSelected(response);
   setAction(null);setPayment(payBlank());setRenew(renewBlank());setReason('');
   setMessage(done);
  }catch(e:any){setMessage('Error: '+(e.message||'No se guardó el cambio'))}
  finally{setBusy(false)}
 }
 const newLetter=(e:React.FormEvent)=>{e.preventDefault();void actionRequest(url,{
    ...form,principal:Number(form.principal)
 },'Letra de control interno registrada. No se emitió título valor ni se creó una nueva deuda.', 'new')};
 const accept=()=>selected&&actionRequest(url+'/'+selected.id+'/accept',undefined,
   'Letra aceptada administrativamente. La aceptación legal fuera del ERP debe documentarse por separado.');
 const cancel=(e:React.FormEvent)=>{e.preventDefault();if(selected)void actionRequest(url+'/'+selected.id+'/cancel',
   {reason},'Letra cancelada administrativamente; el importe vuelve a estar libre en la misma obligación.')};
 const renewLetter=(e:React.FormEvent)=>{e.preventDefault();if(selected)void actionRequest(url+'/'+selected.id+'/renew',
   {...renew},'Nueva letra interna creada con vencimiento extendido; conserva la misma cuenta por cobrar/pagar.')};
 const apply=(e:React.FormEvent)=>{e.preventDefault();if(selected)void actionRequest(url+'/'+selected.id+'/payments',
   {...payment,amount:Number(payment.amount)},'Abono registrado una sola vez en Tesorería y en la obligación original.')};
 const validForm=Boolean(form.obligationId&&validPositive(form.principal)&&form.issueDate&&form.dueDate>=form.issueDate
   &&form.issueDate>=String(selectedDebt?.issue_date||'')&&Number(form.principal)<=Number(selectedDebt?.outstanding||0));
 const letterStatus=selected?.effective_status||'';
 const active=letterStatus==='ACCEPTED'||letterStatus==='PARTIAL';
 const noPayment=selected&&Number(selected.applied)===0;
 return <div className="fin-page fin-letters">
   <div className="sales-head">
    <div><h2>{ar?'Letras por cobrar':'Letras por pagar'}</h2>
     <p>Seguimiento de documentos internos de cartera vinculados a {ar?'clientes':'proveedores'} y sus saldos reales.</p>
    </div>
    {canWrite&&<button type="button" className="primary" onClick={()=>{setCreating(v=>!v);setSelected(null);setAction(null)}}>
      {creating?'Cerrar formulario':'+ Registrar letra'}
    </button>}
   </div>
   <div className="fin-notice"><b>Control interno de cartera en soles.</b> Una letra no crea otra deuda ni un asiento de devengo.
    El registro y la aceptación de esta pantalla no sustituyen la suscripción ni la aceptación legal de un título valor;
    tampoco se envían documentos a SUNAT.</div>
   {message&&<p className={message.startsWith('Error:')?'fin-message error':'fin-message'} role="status">{message}</p>}

   {creating&&canWrite&&<section className="panel">
    <div className="panelhead"><h3>Registrar letra vinculada</h3></div>
    <form className="fin-form" onSubmit={newLetter}>
      <label>Deuda original *<select required value={form.obligationId}
        onChange={e=>setForm({...form,obligationId:e.target.value,issueDate:today()})}>
        <option value="">Seleccione documento…</option>
        {availableDebts.map(o=><option key={o.id} value={o.id}>
         {o.reference_number} · {o.party_name} · saldo {PEN(o.outstanding)}
        </option>)}
      </select></label>
      <label>Fecha de registro *<input type="date" required min={selectedDebt?.issue_date}
        value={form.issueDate} onChange={e=>setForm({...form,issueDate:e.target.value})}/></label>
      <label>Vencimiento *<input type="date" required min={form.issueDate}
        value={form.dueDate} onChange={e=>setForm({...form,dueDate:e.target.value})}/></label>
      <label>Principal (S/) *<input type="number" required min="0.01" step="0.01"
        max={selectedDebt?.outstanding} value={form.principal}
        onChange={e=>setForm({...form,principal:e.target.value})}/></label>
      <label className="fin-wide">Observaciones<input maxLength={500}
       value={form.notes} onChange={e=>setForm({...form,notes:e.target.value})}/></label>
      <button type="submit" className="primary" disabled={busy||!validForm}>Guardar letra interna</button>
    </form>
    {availableDebts.length===0&&<p>Primero debe registrar una cuenta por cobrar o por pagar con saldo disponible.</p>}
   </section>}
   <section className="panel">
    <div className="panelhead"><h3>Letras registradas y vencimientos</h3></div>
    <div className="fin-filters">
     <label>Buscar<input type="search" value={query} onChange={e=>setQuery(e.target.value)} placeholder="Número, documento o tercero"/></label>
     <label>Estado<select value={statusFilter} onChange={e=>setStatusFilter(e.target.value)}>
       <option value="ALL">Todos</option>{Object.entries(statuses).map(([key,text])=><option key={key} value={key}>{text}</option>)}
     </select></label>
    </div>
    <div className="tablewrap"><table><thead><tr>
     <th>Letra</th><th>{ar?'Cliente':'Proveedor'}</th><th>Documento</th><th>Vencimiento</th>
     <th>Principal</th><th>Abonado</th><th>Pendiente</th><th>Estado</th><th/>
    </tr></thead><tbody>
    {entries.map(l=><tr key={l.id}>
     <td>{l.letter_number}</td><td>{l.party_name}</td><td>{l.document_reference}</td>
     <td>{l.due_date}</td><td>{PEN(l.principal)}</td><td>{PEN(l.applied)}</td><td>{PEN(l.remaining)}</td>
     <td>{statuses[l.effective_status]||l.effective_status}</td>
     <td><button type="button" onClick={()=>void loadOne(l.id)}>Ver</button></td>
    </tr>)}
    </tbody></table></div>
    {entries.length===0&&<p>No hay letras que coincidan con los filtros.</p>}
   </section>

   {selected&&<section className="panel fin-letter-detail">
     <div className="panelhead">
       <div><h3>{selected.letter_number} · {selected.party_name}</h3>
        <p>Deuda: {selected.obligation_number} · vencimiento {selected.due_date} · estado {statuses[letterStatus]||letterStatus}</p>
       </div>
       <button type="button" onClick={()=>{setSelected(null);setAction(null)}}>Cerrar detalle</button>
     </div>
     <div className="fin-letter-summary">
       <div><small>Principal de la letra</small><strong>{PEN(selected.principal)}</strong></div>
       <div><small>Abonado a la letra</small><strong>{PEN(selected.applied)}</strong></div>
       <div><small>Saldo de la letra</small><strong>{PEN(selected.remaining)}</strong></div>
       <div><small>Deuda original pendiente</small><strong>{PEN(selected.obligation_outstanding)}</strong></div>
     </div>
     <h4>Historial de aplicaciones a Tesorería</h4>
     <div className="tablewrap"><table><thead><tr>
       <th>Fecha</th><th>Movimiento</th><th>Caja/Banco</th><th>Importe</th><th>Estado</th><th>Sustento corrección</th>
     </tr></thead><tbody>
     {(selected.payments||[]).map((p:Row)=><tr key={p.id}>
       <td>{p.applied_date}</td><td>{p.movement_number}</td><td>{p.wallet_name}</td>
       <td>{PEN(p.amount)}</td><td>{p.compensation_id?'Compensado':'Aplicado'}</td>
       <td>{p.compensation_evidence||'—'}</td>
     </tr>)}
     </tbody></table></div>
     {(selected.payments||[]).length===0&&<p>Esta letra todavía no tiene abonos.</p>}

     <div className="fin-letter-actions">
       {canWrite&&selected.status==='REGISTERED'&&
         <button type="button" className="primary" disabled={busy} onClick={()=>void accept()}>Aceptar internamente</button>}
       {canPay&&active&&Number(selected.remaining)>0&&
         <button type="button" disabled={busy} onClick={()=>setAction('pay')}>Registrar abono</button>}
       {canWrite&&noPayment&&(['REGISTERED','ACCEPTED'].includes(selected.status))&&
         <button type="button" disabled={busy} onClick={()=>setAction('cancel')}>Cancelar registro</button>}
       {canWrite&&noPayment&&selected.status==='ACCEPTED'&&
         <button type="button" disabled={busy} onClick={()=>setAction('renew')}>Renovar vencimiento</button>}
     </div>
     {action==='pay'&&<form className="fin-letter-form" onSubmit={apply}>
       <h4>{ar?'Cobro':'Pago'} de letra · saldo {PEN(selected.remaining)}</h4>
       <div className="fin-form">
         <label>Caja/Banco *<select required value={payment.walletId}
           onChange={e=>setPayment({...payment,walletId:e.target.value})}>
           <option value="">Seleccione…</option>{wallets.filter(w=>w.active).map(w=>
             <option key={w.id} value={w.id}>{w.code} · {w.name} · saldo {PEN(w.balance)}</option>)}
         </select></label>
         <label>Fecha *<input type="date" required min={selected.issue_date} value={payment.date}
           onChange={e=>setPayment({...payment,date:e.target.value})}/></label>
         <label>Importe (S/) *<input type="number" required min="0.01" max={Number(selected.remaining)}
           step="0.01" value={payment.amount} onChange={e=>setPayment({...payment,amount:e.target.value})}/></label>
       </div>
       <p>El abono se registra una sola vez en la deuda original y en Tesorería.</p>
       <button type="submit" className="primary" disabled={busy||!payment.walletId||!validPositive(payment.amount)
         ||Number(payment.amount)>Number(selected.remaining)}>Registrar abono</button>
     </form>}
     {action==='cancel'&&<form className="fin-letter-form" onSubmit={cancel}>
       <h4>Cancelar letra sin abonos</h4>
       <label>Motivo (mínimo 10 caracteres) *<textarea required minLength={10} maxLength={500}
          value={reason} onChange={e=>setReason(e.target.value)} rows={3}/></label>
       <p>El registro original permanece en el historial y la deuda original no cambia.</p>
       <button type="submit" className="primary" disabled={busy||reason.trim().length<10}>Confirmar cancelación</button>
     </form>}
     {action==='renew'&&<form className="fin-letter-form" onSubmit={renewLetter}>
       <h4>Renovación administrativa sin abonos</h4>
       <div className="fin-form">
         <label>Nueva fecha de registro *<input type="date" required min={selected.issue_date}
           value={renew.issueDate} onChange={e=>setRenew({...renew,issueDate:e.target.value})}/></label>
         <label>Nuevo vencimiento *<input type="date" required min={selected.due_date}
           value={renew.dueDate} onChange={e=>setRenew({...renew,dueDate:e.target.value})}/></label>
         <label className="fin-wide">Motivo de renovación *<textarea required minLength={10} maxLength={500}
           rows={2} value={renew.reason} onChange={e=>setRenew({...renew,reason:e.target.value})}/></label>
       </div>
       <p>Se creará otra letra vinculada al mismo documento. Renovaciones con pagos parciales requieren un proceso de canje específico todavía pendiente.</p>
       <button type="submit" className="primary" disabled={busy||renew.reason.trim().length<10
         ||renew.dueDate<=selected.due_date||renew.dueDate<renew.issueDate}>Registrar renovación</button>
     </form>}
   </section>}
 </div>;
}

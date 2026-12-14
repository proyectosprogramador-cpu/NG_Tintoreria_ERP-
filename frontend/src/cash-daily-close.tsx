import React,{useEffect,useState} from 'react';
import './finance.css';

type Row=Record<string,any>;
type Props={wallets:Row[];canWrite:boolean;onSaved:()=>Promise<void>;onError:(message:string)=>void};
const today=()=>new Date().toLocaleDateString('en-CA',{timeZone:'America/Lima'});
const empty=()=>({walletId:'',closingDate:today(),countedAmount:'',notes:'',requestKey:crypto.randomUUID(),confirmed:false});
const PEN=(v:unknown)=>new Intl.NumberFormat('es-PE',{style:'currency',currency:'PEN'}).format(Number(v||0));
const amountValid=(v:string)=>/^\d+(?:\.\d{1,2})?$/.test(v);
async function call(path:string,options:RequestInit={}):Promise<any>{
 const token=localStorage.getItem('ngerp_token');
 const headers:Record<string,string>={'Content-Type':'application/json'};
 if(token)headers.Authorization='Bearer '+token;
 const result=await fetch('/api/finance/treasury'+path,{...options,headers});
 const text=await result.text();let body:any;
 try{body=text?JSON.parse(text):null}catch{body=text}
 if(!result.ok)throw new Error(body?.message||text||'No se pudo completar el cierre');
 return body;
}
export function CashDailyClose({wallets,canWrite,onSaved,onError}:Props){
 const [closures,setClosures]=useState<Row[]>([]);
 const [form,setForm]=useState(empty);
 const [busy,setBusy]=useState(false);
 const [message,setMessage]=useState('');
 const load=async()=>setClosures(await call('/cash-closures'));
 useEffect(()=>{load().catch((error:Error)=>onError(error.message))},[]);
 const selected=wallets.find(w=>w.id===form.walletId);
 const cashWallets=wallets.filter(w=>w.active&&w.wallet_type==='CASH');
 const estimated=selected?Number(selected.balance):0;
 const difference=amountValid(form.countedAmount)?Number(form.countedAmount)-estimated:null;
 const latest=closures.filter(c=>c.wallet_id===form.walletId).sort((a,b)=>String(b.closing_date).localeCompare(String(a.closing_date)))[0];
 const valid=Boolean(form.walletId&&form.closingDate&&form.closingDate<=today()
     &&(!latest||form.closingDate>latest.closing_date)&&amountValid(form.countedAmount)
     &&form.confirmed&&(difference===null||Math.abs(difference)<0.005||form.notes.trim().length>=10));
 const save=async(event:React.FormEvent)=>{
  event.preventDefault();if(busy||!valid)return;
  try{
   setBusy(true);setMessage('');
   await call('/cash-closures',{method:'POST',body:JSON.stringify({
    ...form,countedAmount:Number(form.countedAmount)
   })});
   setForm(empty());await Promise.all([load(),onSaved()]);
   setMessage('Cierre registrado. No se permiten movimientos de caja en fechas ya cerradas; no se ajustó el saldo automáticamente.');
  }catch(error:any){setMessage('Error: '+(error.message||'No se pudo cerrar la caja'))}
  finally{setBusy(false)}
 };
 return <section className="panel fin-cash-closure">
  <div className="panelhead"><div><h3>Cierre diario de caja</h3>
   <p>Confirme el efectivo físico, las diferencias y el responsable. El cierre bloquea nuevos movimientos con fecha igual o anterior.</p></div>
  </div>
  <div className="fin-notice"><b>Control de caja física.</b> El saldo estimado que aparece en el formulario incluye todos los movimientos registrados;
   el servidor calcula el saldo exacto de la fecha elegida. Si hay diferencias, se documentan para revisión, sin generar ajustes contables.</div>
  {message&&<p className={message.startsWith('Error:')?'fin-message error':'fin-message'} role="status">{message}</p>}
  {canWrite&&<form className="fin-cash-close-form" onSubmit={save}>
    <div className="fin-form">
      <label>Caja física *<select required value={form.walletId} onChange={e=>setForm({...form,walletId:e.target.value})}>
        <option value="">Seleccione caja…</option>{cashWallets.map(w=><option key={w.id} value={w.id}>{w.code} · {w.name}</option>)}
      </select></label>
      <label>Fecha de cierre *<input type="date" required max={today()} min={latest?.closing_date}
        value={form.closingDate} onChange={e=>setForm({...form,closingDate:e.target.value})}/></label>
      <label>Efectivo contado (S/) *<input type="number" min="0" step="0.01" required
        value={form.countedAmount} onChange={e=>setForm({...form,countedAmount:e.target.value})}/></label>
      <label className="fin-wide">Observaciones {difference!==null&&Math.abs(difference)>=0.005?'(obligatorias si hay diferencia)':''}
        <textarea rows={2} maxLength={500} value={form.notes} onChange={e=>setForm({...form,notes:e.target.value})}
         placeholder="Registre la causa de faltantes o sobrantes detectados"/></label>
    </div>
    <div className="fin-count-preview">
      <span>Saldo registrado (referencia actual): <b>{PEN(estimated)}</b></span>
      <span>Diferencia estimada: <b>{difference===null?'—':PEN(difference)}</b></span>
    </div>
    <label className="fin-check"><input type="checkbox" checked={form.confirmed}
       onChange={e=>setForm({...form,confirmed:e.target.checked})}/>
      Confirmo el conteo físico y la revisión del responsable. Entiendo que el cierre bloquea registros retroactivos.</label>
    <button type="submit" className="primary" disabled={busy||!valid}>
      {busy?'Cerrando…':'Confirmar cierre de caja'}
    </button>
  </form>}
  <h4>Cierres registrados</h4>
  <div className="tablewrap"><table><thead><tr>
   <th>Cierre</th><th>Fecha</th><th>Caja</th><th>Saldo ERP</th><th>Contado</th><th>Diferencia</th><th>Responsable</th><th>Observación</th>
  </tr></thead><tbody>
   {closures.map(c=><tr key={c.id}>
    <td>{c.closure_number}</td><td>{c.closing_date}</td><td>{c.wallet_name}</td>
    <td>{PEN(c.expected_amount)}</td><td>{PEN(c.counted_amount)}</td><td>{PEN(c.difference)}</td>
    <td>{c.closed_by}</td><td>{c.notes||'Sin diferencias'}</td>
   </tr>)}
  </tbody></table></div>
  {closures.length===0&&<p>Todavía no hay cierres diarios de caja.</p>}
 </section>;
}

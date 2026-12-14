import React,{useEffect,useMemo,useState} from 'react';
import './finance.css';

type Item=Record<string,any>;
type Props={view:'reversals'|'reconciliation';canReverse:boolean;onError:(message:string)=>void;onSaved:()=>Promise<void>};
const PEN=(number:any)=>new Intl.NumberFormat('es-PE',{style:'currency',currency:'PEN'}).format(Number(number||0));
const today=()=>new Date().toLocaleDateString('en-CA',{timeZone:'America/Lima'});

async function call(path:string,options:RequestInit={}):Promise<any>{
 const token=localStorage.getItem('ngerp_token');
 const headers:Record<string,string>={'Content-Type':'application/json'};
 if(token)headers.Authorization='Bearer '+token;
 const response=await fetch('/api/finance'+path,{...options,headers});
 const raw=await response.text();let body:any;
 try{body=raw?JSON.parse(raw):null}catch{body=raw}
 if(!response.ok)throw new Error(body?.message||body?.error||raw||'Error consultando Contabilidad');
 return body;
}

export function FinanceIntegrity({view,canReverse,onError,onSaved}:Props){
 const [entries,setEntries]=useState<Item[]>([]);
 const [selected,setSelected]=useState<Item|null>(null);
 const [reversalDate,setReversalDate]=useState(today());
 const [reason,setReason]=useState('');
 const [confirmed,setConfirmed]=useState(false);
 const [summary,setSummary]=useState<Item|null>(null);
 const [busy,setBusy]=useState(false);
 const [message,setMessage]=useState('');
 const load=async()=>{
   if(view==='reversals')setEntries(await call('/entries'));
   else setSummary(await call('/reconciliation'));
 };
 useEffect(()=>{
   setMessage('');setSelected(null);setConfirmed(false);setReason('');
   load().catch((error:Error)=>onError(error.message));
 },[view]);

 const manual=useMemo(()=>entries.filter(entry=>entry.source_type==='MANUAL'),[entries]);
 const show=async(id:string)=>{
   try{setSelected(await call('/entries/'+id));setReversalDate(today());setReason('');setConfirmed(false);setMessage('')}
   catch(error:any){onError(error.message)}
 };
 const reverse=async(event:React.FormEvent)=>{
   event.preventDefault();
   if(!canReverse||!selected||!confirmed||busy)return;
   try{
     setBusy(true);setMessage('');
     const out=await call('/entries/'+selected.id+'/reverse',{
       method:'POST',body:JSON.stringify({date:reversalDate,reason})
     });
     await Promise.all([load(),onSaved()]);
     setSelected(await call('/entries/'+selected.id));
     setConfirmed(false);setReason('');
     setMessage('Reversión contabilizada: '+String(out.entry?.entry_number||out.reversalEntryId)+'. El asiento original se conserva.');
   }catch(error:any){setMessage('Error: '+(error.message||'No se completó la reversión'))}
   finally{setBusy(false)}
 };

 return <section className="panel fin-integrity">
  {view==='reversals'?<>
   <div className="panelhead"><div><h3>Reversión auditada de asientos manuales</h3>
    <p>Un asiento incorrecto se corrige con otro asiento que invierte Debe y Haber. El original no se edita ni elimina.</p>
   </div></div>
   <div className="fin-notice"><b>Solo asientos manuales.</b> Los asientos automáticos de Caja, Bancos, CxC/CxP y transferencias deben compensarse mediante un procedimiento propio para no alterar sus saldos auxiliares.</div>
   {message&&<p role="status" className={message.startsWith('Error:')?'fin-message error':'fin-message'}>{message}</p>}
   <div className="tablewrap"><table><thead><tr><th>Asiento</th><th>Fecha</th><th>Glosa</th><th>Total</th><th>Responsable</th><th/></tr></thead>
    <tbody>{manual.map(entry=><tr key={entry.id}>
      <td>{entry.entry_number}</td><td>{entry.entry_date}</td><td>{entry.description}</td>
      <td>{PEN(entry.total)}</td><td>{entry.created_by}</td>
      <td><button type="button" onClick={()=>void show(entry.id)}>Revisar</button></td>
    </tr>)}</tbody></table></div>
   {!manual.length&&<p>No se han registrado asientos manuales.</p>}

   {selected&&<div className="fin-reversal-preview">
     <h4>{selected.entry_number} · {selected.description}</h4>
     <p>Fecha original: {selected.entry_date}. Antes de confirmar, verifique las líneas originales y el motivo.</p>
     <div className="tablewrap"><table><thead><tr><th>Cuenta</th><th>Debe</th><th>Haber</th></tr></thead><tbody>
      {(selected.lines||[]).map((line:Item)=><tr key={line.line_no}>
       <td>{line.code} · {line.name}</td><td>{PEN(line.debit)}</td><td>{PEN(line.credit)}</td>
      </tr>)}
     </tbody></table></div>
     {selected.reversal?<p className="fin-message">Este asiento ya se revirtió mediante {String(selected.reversal.reversal_entry_id).slice(0,8)}…</p>:
       canReverse?<form className="fin-reverse-form" onSubmit={reverse}>
       <label>Fecha de reversión (período abierto)
        <input type="date" required min={selected.entry_date} value={reversalDate}
          onChange={e=>setReversalDate(e.target.value)}/></label>
       <label>Motivo obligatorio
        <textarea required minLength={10} maxLength={500} rows={3} value={reason}
         onChange={e=>setReason(e.target.value)} placeholder="Justificación de la reversión; mínimo diez caracteres"/></label>
       <label className="fin-check"><input type="checkbox" checked={confirmed}
         onChange={e=>setConfirmed(e.target.checked)}/>
         Confirmo que este asiento es manual y que se generará una reversión inalterable.</label>
       <button className="primary" type="submit"
         disabled={busy||!confirmed||reason.trim().length<10||reversalDate<selected.entry_date}>
         {busy?'Contabilizando…':'Registrar reversión'}
       </button>
      </form>:<p>Solo personal con permiso de reversión puede realizar esta operación.</p>
     }
   </div>}
  </>:<>
   <div className="panelhead"><div><h3>Conciliación contable de auxiliares</h3>
    <p>Comparación diagnóstica de los saldos acumulados del ERP con el mayor; no modifica ninguna cuenta.</p>
   </div><button disabled={busy} type="button" onClick={()=>load().catch((error:Error)=>onError(error.message))}>Actualizar</button></div>
   <div className="fin-notice"><b>No sustituye una conciliación bancaria</b> con estados de cuenta externos. Los documentos CxC/CxP requieren asientos de devengo o saldos iniciales conciliados por el contador.</div>
   {summary&&<>
    <div className="fin-integrity-stats">
     <div><small>Diferencias de caja/banco</small><b>{summary.walletMismatches||0}</b></div>
     <div><small>Diferencias de CxC/CxP</small><b>{summary.obligationMismatches||0}</b></div>
     <div><small>Generado</small><span>{String(summary.generatedAt||'').replace('T',' ').slice(0,19)}</span></div>
    </div>
    <h4>Cajas y bancos: movimientos frente al mayor</h4>
    <div className="tablewrap"><table><thead><tr><th>Caja/Banco</th><th>Cuenta</th><th>Auxiliar</th><th>Mayor</th><th>Diferencia</th><th>Estado</th></tr></thead><tbody>
      {(summary.wallets||[]).map((item:Item)=><tr key={item.id}>
        <td>{item.code} · {item.name}</td><td>{item.ledger_account_code}</td>
        <td>{PEN(item.movement_balance)}</td><td>{PEN(item.ledger_balance)}</td>
        <td>{PEN(item.difference)}</td><td>{item.balanced?'Cuadra':'Revisar'}</td>
      </tr>)}
    </tbody></table></div>
    <h4>Cuentas por cobrar y por pagar: saldos frente al mayor</h4>
    <div className="tablewrap"><table><thead><tr><th>Área</th><th>Cuenta</th><th>Documentos</th><th>Pendiente</th><th>Mayor</th><th>Diferencia</th><th>Estado</th></tr></thead><tbody>
      {(summary.obligations||[]).map((item:Item)=><tr key={item.side+item.control_account_id}>
       <td>{item.side==='AR'?'Por cobrar':'Por pagar'}</td>
       <td>{item.ledger_account_code}</td><td>{item.document_count}</td>
       <td>{PEN(item.outstanding)}</td><td>{PEN(item.ledger_balance)}</td>
       <td>{PEN(item.difference)}</td><td>{item.balanced?'Cuadra':'Revisar'}</td>
      </tr>)}
    </tbody></table></div>
    <div className="fin-integrity-notes">
     {(summary.notes||[]).map((note:string,i:number)=><p key={i}>{note}</p>)}
    </div>
   </>}
  </>}
 </section>;
}

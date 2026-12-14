import React,{useEffect,useMemo,useState} from 'react';
import {bankClosingCents,decimalCents,parseBankCsv,type CsvBankRow} from './bank-csv';
import './finance.css';

type RecordRow=Record<string,any>;
type Props={wallets:RecordRow[];canWrite:boolean;onError:(message:string)=>void};
const ROOT='/api/finance/treasury';
const today=()=>new Date().toLocaleDateString('en-CA',{timeZone:'America/Lima'});
const money=(v:unknown)=>new Intl.NumberFormat('es-PE',{style:'currency',currency:'PEN'}).format(Number(v||0));
const initial=()=>({walletId:'',externalReference:'',dateFrom:today(),dateTo:today(),openingBalance:'0.00',closingBalance:'0.00'});
async function api(path:string,options:RequestInit={}):Promise<any>{
 const token=localStorage.getItem('ngerp_token');
 const headers:Record<string,string>={'Content-Type':'application/json'};
 if(token)headers.Authorization='Bearer '+token;
 const res=await fetch(ROOT+path,{...options,headers});
 const raw=await res.text();let data:any;
 try{data=raw?JSON.parse(raw):null}catch{data=raw}
 if(!res.ok)throw new Error(data?.message||raw||'Error consultando la conciliación');
 return data;
}
function errorText(err:unknown){return err instanceof Error?err.message:'No se pudo completar la operación';}

export function BankReconciliation({wallets,canWrite,onError}:Props){
 const [statements,setStatements]=useState<RecordRow[]>([]);
 const [selected,setSelected]=useState<RecordRow|null>(null);
 const [form,setForm]=useState(initial);
 const [lines,setLines]=useState<CsvBankRow[]>([]);
 const [candidateLine,setCandidateLine]=useState<string|null>(null);
 const [candidates,setCandidates]=useState<RecordRow[]>([]);
 const [busy,setBusy]=useState(false);
 const [message,setMessage]=useState('');
 const [showImport,setShowImport]=useState(false);
 const banks=wallets.filter(w=>w.active&&w.wallet_type==='BANK'&&w.currency==='PEN');
 const load=async()=>setStatements(await api('/bank-statements'));
 useEffect(()=>{load().catch((e:Error)=>onError(e.message))},[]);
 const expected=useMemo(()=>{
  try{return bankClosingCents(form.openingBalance,lines)}catch{return null}
 },[form.openingBalance,lines]);
 const balanced=useMemo(()=>{
  try{return expected!==null&&decimalCents(form.closingBalance,true)===expected}
  catch{return false}
 },[expected,form.closingBalance]);
 const eligible=lines.length>0&&balanced&&Boolean(form.walletId&&form.externalReference.trim()
   &&form.dateFrom<=form.dateTo&&lines.every(l=>l.transactionDate>=form.dateFrom&&l.transactionDate<=form.dateTo));
 const pick=async(id:string)=>{
  try{setMessage('');setSelected(await api('/bank-statements/'+id));setCandidateLine(null);setCandidates([])}
  catch(e){onError(errorText(e))}
 };
 const importCsv=async(event:React.ChangeEvent<HTMLInputElement>)=>{
  const file=event.target.files?.[0];if(!file)return;
  try{setLines(parseBankCsv(await file.text()));setMessage('Archivo de plantilla preparado; compruebe la suma antes de guardar.')}
  catch(err){setLines([]);setMessage('Error: '+errorText(err))}
  event.target.value='';
 };
 const create=async(event:React.FormEvent)=>{
  event.preventDefault();if(busy||!eligible)return;
  try{
   setBusy(true);setMessage('');
   const added=await api('/bank-statements',{method:'POST',body:JSON.stringify({
     ...form,openingBalance:decimalCents(form.openingBalance,true)/100,
     closingBalance:decimalCents(form.closingBalance,true)/100,lines
   })});
   setForm(initial());setLines([]);setShowImport(false);
   await load();setSelected(added);setCandidateLine(null);setCandidates([]);
   setMessage('Extracto registrado como documento interno. No se contabilizó dinero ni se consultó un banco externo.');
  }catch(err){setMessage('Error: '+errorText(err))}
  finally{setBusy(false)}
 };
 const fetchCandidates=async(lineId:string)=>{
  try{setCandidateLine(lineId);setCandidates(await api('/bank-statements/'+selected?.id+'/lines/'+lineId+'/candidates'))}
  catch(err){setMessage('Error: '+errorText(err))}
 };
 const match=async(lineId:string,movementId:string)=>{
  if(!selected||busy)return;
  try{
   setBusy(true);
   const next=await api('/bank-statements/'+selected.id+'/lines/'+lineId+'/match',{
     method:'POST',body:JSON.stringify({movementId})
   });
   setSelected(next);setCandidateLine(null);setCandidates([]);
   setMessage('Movimiento vinculado al extracto; saldo contable sin cambios.');
   await load();
  }catch(err){setMessage('Error: '+errorText(err))}
  finally{setBusy(false)}
 };
 const reconcile=async()=>{
  if(!selected||busy)return;
  try{
   setBusy(true);
   setSelected(await api('/bank-statements/'+selected.id+'/reconcile',{method:'POST'}));
   await load();setMessage('Extracto conciliado y bloqueado para nuevas asociaciones.');
  }catch(err){setMessage('Error: '+errorText(err))}
  finally{setBusy(false)}
 };
 return <section className="panel fin-bank-reconciliation">
   <div className="panelhead"><div><h3>Conciliación de extractos bancarios</h3>
    <p>Registre una plantilla CSV del estado de cuenta y vincule cada línea con un movimiento de banco existente en el ERP.</p>
   </div></div>
   <div className="fin-notice"><b>Conciliación interna en PEN.</b> No realiza transferencias, no carga estados de cuenta automáticamente y no modifica asientos.
    Verifique que los datos correspondan al extracto emitido por el banco antes de registrarlos.</div>
   {message&&<div role="status" className={message.startsWith('Error:')?'fin-message error':'fin-message'}>{message}</div>}
   {canWrite&&<button type="button" className="primary" onClick={()=>setShowImport(v=>!v)}>
     {showImport?'Cerrar importación':'+ Registrar extracto CSV'}
   </button>}
   {showImport&&canWrite&&<form className="fin-bank-import" onSubmit={create}>
     <div className="fin-form">
      <label>Banco *<select required value={form.walletId} onChange={e=>setForm({...form,walletId:e.target.value})}>
       <option value="">Seleccione banco…</option>{banks.map(w=><option key={w.id} value={w.id}>{w.code} · {w.name}</option>)}
      </select></label>
      <label>Referencia del estado de cuenta *<input required maxLength={100}
       value={form.externalReference} onChange={e=>setForm({...form,externalReference:e.target.value})}
       placeholder="Ej.: BCP-DIC-2026-001"/></label>
      <label>Desde *<input type="date" required value={form.dateFrom} onChange={e=>setForm({...form,dateFrom:e.target.value})}/></label>
      <label>Hasta *<input type="date" required min={form.dateFrom} value={form.dateTo} onChange={e=>setForm({...form,dateTo:e.target.value})}/></label>
      <label>Saldo inicial (S/) *<input required value={form.openingBalance}
       onChange={e=>setForm({...form,openingBalance:e.target.value})} placeholder="0.00"/></label>
      <label>Saldo final informado (S/) *<input required value={form.closingBalance}
       onChange={e=>setForm({...form,closingBalance:e.target.value})} placeholder="0.00"/></label>
     </div>
     <div className="fin-csv-help">
       <strong>Formato de plantilla CSV separado por punto y coma</strong>
       <code>fecha;referencia;concepto;tipo;importe</code>
       <code>2026-12-13;MOV-001;Depósito cliente;IN;250.00</code>
       <small>Fecha AAAA-MM-DD; tipo IN/OUT. No cargue el CSV nativo del banco sin adaptarlo a esta plantilla. Máximo 500 líneas.</small>
     </div>
     <label>Archivo CSV de plantilla<input type="file" accept=".csv,text/csv,text/plain" onChange={importCsv}/></label>
     <div className="fin-csv-balance">
       <span>Líneas importadas: <b>{lines.length}</b></span>
       <span>Saldo calculado: <b>{expected===null?'—':money(expected/100)}</b></span>
       <span className={balanced?'fin-balanced':'fin-unbalanced'}>
        {balanced?'Saldo cuadrado':'Saldo sin cuadrar'}
       </span>
     </div>
     <button type="submit" className="primary" disabled={busy||!eligible}>
       {busy?'Registrando…':'Guardar extracto para conciliación'}
     </button>
   </form>}

   <div className="tablewrap"><table><thead><tr><th>Número</th><th>Banco</th><th>Referencia</th><th>Desde–Hasta</th><th>Saldo final</th><th>Coincidencias</th><th>Estado</th><th/></tr></thead>
    <tbody>{statements.map(s=><tr key={s.id}>
      <td>{s.statement_number}</td><td>{s.wallet_name}</td><td>{s.external_reference}</td>
      <td>{s.date_from} – {s.date_to}</td><td>{money(s.closing_balance)}</td>
      <td>{s.matched_count}/{s.line_count}</td><td>{s.status==='RECONCILED'?'Conciliado':'Pendiente'}</td>
      <td><button type="button" onClick={()=>void pick(s.id)}>Ver</button></td>
    </tr>)}</tbody></table></div>
   {statements.length===0&&<p>No hay extractos registrados.</p>}

   {selected&&<div className="fin-bank-details">
     <div className="panelhead"><div><h4>{selected.statement_number} · {selected.external_reference}</h4>
      <p>{selected.wallet_name} · {selected.status==='RECONCILED'?'Conciliado':'Pendiente'} · {selected.matchedCount}/{selected.lineCount} líneas conciliadas</p>
     </div><button onClick={()=>{setSelected(null);setCandidateLine(null)}} type="button">Cerrar detalle</button></div>
     <div className="tablewrap"><table><thead><tr><th>Fecha</th><th>Referencia</th><th>Concepto</th><th>Tipo</th><th>Importe</th><th>Movimiento ERP</th><th/></tr></thead>
      <tbody>{(selected.lines||[]).map((line:RecordRow)=><tr key={line.id}>
       <td>{line.transaction_date}</td><td>{line.external_reference}</td><td>{line.description}</td>
       <td>{line.direction==='IN'?'Ingreso':'Egreso'}</td><td>{money(line.amount)}</td>
       <td>{line.movement_number||'Sin conciliar'}</td>
       <td>{selected.status==='OPEN'&&canWrite&&!line.matched_movement_id&&
           <button type="button" onClick={()=>void fetchCandidates(line.id)}>Buscar coincidencia</button>}</td>
      </tr>)}</tbody></table></div>
     {candidateLine&&<div className="fin-bank-candidates">
       <h4>Movimientos ERP compatibles</h4>
       {candidates.length===0?<p>No hay movimientos sin conciliar con importe, sentido y fecha compatibles (±31 días).</p>:
        <div className="tablewrap"><table><thead><tr><th>Movimiento</th><th>Fecha</th><th>Descripción</th><th>Importe</th><th/></tr></thead><tbody>
          {candidates.map(m=><tr key={m.id}><td>{m.movement_number}</td><td>{m.movement_date}</td><td>{m.description}</td>
             <td>{money(m.amount)}</td><td><button type="button" disabled={busy} onClick={()=>void match(candidateLine,m.id)}>Vincular</button></td></tr>)}
         </tbody></table></div>}
     </div>}
     {canWrite&&selected.status==='OPEN'&&<button className="primary" type="button"
       disabled={busy||!selected.lineCount||selected.matchedCount!==selected.lineCount}
       onClick={()=>void reconcile()}>Finalizar conciliación</button>}
   </div>}
 </section>;
}

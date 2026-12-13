import React,{useEffect,useState} from 'react';
import './finance.css';

type Row=Record<string,any>;
type Props={
  view:'transfers'|'counts';
  wallets:Row[];
  canWrite:boolean;
  onSaved:()=>Promise<void>;
  onError:(message:string)=>void;
};
const PEN=(value:unknown)=>new Intl.NumberFormat('es-PE',{style:'currency',currency:'PEN'}).format(Number(value||0));
const TODAY=()=>new Date().toLocaleDateString('en-CA',{timeZone:'America/Lima'});
const transferBlank=()=>({originWalletId:'',destinationWalletId:'',date:TODAY(),amount:'',description:'',requestKey:crypto.randomUUID()});
const countBlank=()=>({walletId:'',date:TODAY(),countedAmount:'',notes:'',requestKey:crypto.randomUUID()});
const positive=(value:string)=>/^\d+(?:\.\d{1,2})?$/.test(value)&&Number(value)>0;
const nonnegative=(value:string)=>/^\d+(?:\.\d{1,2})?$/.test(value)&&Number(value)>=0;
async function api(path:string,options:RequestInit={}):Promise<any>{
  const token=localStorage.getItem('ngerp_token');
  const headers:Record<string,string>={'Content-Type':'application/json'};
  if(token)headers.Authorization='Bearer '+token;
  const response=await fetch('/api/finance/treasury'+path,{...options,headers});
  const source=await response.text();let payload:any=null;
  try{payload=source?JSON.parse(source):null}catch{payload=source}
  if(!response.ok)throw new Error(payload?.message||'No se pudo guardar el movimiento');
  return payload;
}

export function TreasuryOperations({view,wallets,canWrite,onSaved,onError}:Props){
  const [records,setRecords]=useState<Row[]>([]);
  const [transfer,setTransfer]=useState(transferBlank);
  const [count,setCount]=useState(countBlank);
  const [busy,setBusy]=useState(false);
  const [message,setMessage]=useState('');
  const load=async()=>setRecords(await api(view==='transfers'?'/transfers':'/cash-counts'));
  useEffect(()=>{setMessage('');load().catch((e:Error)=>onError(e.message));},[view]);
  const active=wallets.filter(w=>w.active);
  const origin=wallets.find(w=>w.id===transfer.originWalletId);
  const cashWallet=wallets.find(w=>w.id===count.walletId);
  const expected=Number(cashWallet?.balance||0);
  const variance=nonnegative(count.countedAmount)?Number(count.countedAmount)-expected:null;
  const validTransfer=Boolean(transfer.originWalletId&&transfer.destinationWalletId
        &&transfer.originWalletId!==transfer.destinationWalletId&&transfer.date
        &&positive(transfer.amount)&&transfer.description.trim().length>0);
  const validCount=Boolean(count.walletId&&count.date&&nonnegative(count.countedAmount)
        &&(variance===null||Math.abs(variance)<0.005||count.notes.trim()));
  async function saveTransfer(e:React.FormEvent){
    e.preventDefault();if(!validTransfer||busy)return;
    try{
      setBusy(true);setMessage('');
      await api('/transfers',{method:'POST',body:JSON.stringify({...transfer,amount:Number(transfer.amount)})});
      setTransfer(transferBlank());await Promise.all([onSaved(),load()]);
      setMessage('Traspaso registrado: una partida contable y dos movimientos vinculados. No se ejecutó transferencia bancaria externa.');
    }catch(err:any){setMessage('Error: '+(err.message||'No se registró la transferencia'))}
    finally{setBusy(false)}
  }
  async function saveCount(e:React.FormEvent){
    e.preventDefault();if(!validCount||busy)return;
    try{
      setBusy(true);setMessage('');
      await api('/cash-counts',{method:'POST',body:JSON.stringify({
        ...count,countedAmount:Number(count.countedAmount)
      })});
      setCount(countBlank());await Promise.all([onSaved(),load()]);
      setMessage('Arqueo registrado. Las diferencias requieren revisión y no alteran automáticamente el saldo de caja.');
    }catch(err:any){setMessage('Error: '+(err.message||'No se registró el arqueo'))}
    finally{setBusy(false)}
  }
  return <section className="panel fin-treasury-operation">
   <div className="panelhead"><div>
     <h3>{view==='transfers'?'Transferencias internas entre cuentas':'Arqueos físicos de caja'}</h3>
     <p>{view==='transfers'
       ?'Traslada saldo entre dos cajas o bancos del ERP con un solo asiento balanceado. No envía dinero a bancos reales.'
       :'Compara el efectivo contado contra el saldo que figura en el ERP. No registra ajustes de caja automáticamente.'}</p>
   </div></div>
   {message&&<div className={message.startsWith('Error:')?'fin-message error':'fin-message'} role="status">{message}</div>}

   {view==='transfers'&&canWrite&&<form className="fin-form" onSubmit={saveTransfer}>
     <label>Desde caja/banco *<select required value={transfer.originWalletId}
       onChange={e=>setTransfer({...transfer,originWalletId:e.target.value,destinationWalletId:e.target.value===transfer.destinationWalletId?'':transfer.destinationWalletId})}>
       <option value="">Seleccione origen…</option>{active.map(w=><option key={w.id} value={w.id}>{w.code} · {w.name} · {PEN(w.balance)}</option>)}
     </select></label>
     <label>Hacia caja/banco *<select required value={transfer.destinationWalletId}
       onChange={e=>setTransfer({...transfer,destinationWalletId:e.target.value})}>
       <option value="">Seleccione destino…</option>{active.filter(w=>w.id!==transfer.originWalletId).map(w=><option key={w.id} value={w.id}>{w.code} · {w.name}</option>)}
     </select></label>
     <label>Fecha *<input required type="date" value={transfer.date}
       onChange={e=>setTransfer({...transfer,date:e.target.value})}/></label>
     <label>Monto (S/) *<input required type="number" step="0.01" min="0.01"
       max={origin?Number(origin.balance):undefined} value={transfer.amount}
       onChange={e=>setTransfer({...transfer,amount:e.target.value})}/></label>
     <label className="fin-wide">Concepto *<input required maxLength={350}
       value={transfer.description}
       onChange={e=>setTransfer({...transfer,description:e.target.value})}
       placeholder="Por ejemplo, traspaso interno para fondo de caja"/></label>
     <button className="primary" disabled={busy||!validTransfer||!origin||Number(transfer.amount)>Number(origin.balance)}>
       {busy?'Registrando…':'Confirmar traspaso interno'}
     </button>
   </form>}
   {view==='transfers'&&<div className="tablewrap"><table>
    <thead><tr><th>Movimiento</th><th>Fecha</th><th>Origen</th><th>Destino</th><th>Importe</th><th>Asiento</th><th>Responsable</th></tr></thead>
    <tbody>{records.map(item=><tr key={item.id}>
      <td>{item.transfer_number}</td><td>{item.transfer_date}</td>
      <td>{item.origin_name||item.origin_code}</td><td>{item.destination_name||item.destination_code}</td>
      <td>{PEN(item.amount)}</td><td>{String(item.entry_id).slice(0,8)}…</td><td>{item.created_by}</td>
    </tr>)}</tbody></table></div>}
   {view==='transfers'&&records.length===0&&<p>No se han registrado transferencias internas.</p>}

   {view==='counts'&&canWrite&&<form className="fin-form" onSubmit={saveCount}>
     <label>Caja física *<select required value={count.walletId} onChange={e=>setCount({...count,walletId:e.target.value})}>
      <option value="">Seleccione caja…</option>{active.filter(w=>w.wallet_type==='CASH').map(w=>
        <option key={w.id} value={w.id}>{w.code} · {w.name}</option>)}
     </select></label>
     <label>Fecha del arqueo *<input required type="date" value={count.date}
       onChange={e=>setCount({...count,date:e.target.value})}/></label>
     <label>Efectivo contado (S/) *<input required type="number" min="0" step="0.01"
       value={count.countedAmount} onChange={e=>setCount({...count,countedAmount:e.target.value})}/></label>
     <div className="fin-count-summary"><small>Saldo ERP estimado</small><strong>{PEN(expected)}</strong></div>
     <div className="fin-count-summary"><small>Diferencia estimada</small>
       <strong>{variance===null?'—':PEN(variance)}</strong></div>
     <label className="fin-wide">Observaciones {variance!==null&&Math.abs(variance)>=0.005?'(obligatorias si hay diferencia)':''}
       <input maxLength={500} value={count.notes} onChange={e=>setCount({...count,notes:e.target.value})}
         placeholder="Explique las diferencias o deje constancia del arqueo"/></label>
     <button className="primary" disabled={busy||!validCount}>{busy?'Guardando…':'Registrar arqueo'}</button>
   </form>}
   {view==='counts'&&<div className="tablewrap"><table>
     <thead><tr><th>Arqueo</th><th>Fecha</th><th>Caja</th><th>Saldo ERP</th><th>Contado</th><th>Diferencia</th><th>Responsable</th><th>Observación</th></tr></thead>
     <tbody>{records.map(item=><tr key={item.id}>
       <td>{item.count_number}</td><td>{item.count_date}</td><td>{item.wallet_name||item.wallet_code}</td>
       <td>{PEN(item.expected_amount)}</td><td>{PEN(item.counted_amount)}</td><td>{PEN(item.difference)}</td>
       <td>{item.counted_by}</td><td>{item.notes||'Sin diferencia'}</td>
     </tr>)}</tbody></table></div>}
   {view==='counts'&&records.length===0&&<p>Sin arqueos registrados.</p>}
  </section>;
}

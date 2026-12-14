import React,{useEffect,useMemo,useState} from 'react';
import './finance.css';

type Item=Record<string,any>;
type Props={side:'AR'|'AP';canWrite:boolean;canSettle:boolean;canCompensate?:boolean;onError:(s:string)=>void};
const today=()=>new Date().toLocaleDateString('en-CA',{timeZone:'America/Lima'});
const cash=(v:any)=>new Intl.NumberFormat('es-PE',{style:'currency',currency:'PEN'}).format(Number(v||0));
const dueStatus:Record<string,string>={OPEN:'Pendiente',PARTIAL:'Pago parcial',PAID:'Cancelada',OVERDUE:'Vencida'};
const sourceNames:Record<string,string>={INTERNAL:'Control interno',OPENING:'Saldo de apertura',SUNAT_REGISTERED:'Documento externo (registro manual)'};
const docTypeNames:Record<string,string>={INVOICE:'Factura registrada',RECEIPT:'Boleta registrada',OTHER:'Otro documento',INTERNAL:'Control interno',OPENING:'Saldo inicial'};
const base=(side:'AR'|'AP')=>side==='AR'?'/api/finance/receivables':'/api/finance/payables';
const initial=()=>({partyId:'',sourceKind:'INTERNAL',documentType:'INTERNAL',documentReference:'',controlAccountId:'',
 salesOrderId:'',purchaseOrderId:'',issueDate:today(),dueDate:today(),total:'',notes:''});
const initialPayment=()=>({walletId:'',date:today(),amount:'',idempotencyKey:crypto.randomUUID()});
const initialCompensation=()=>({allocationId:'',date:today(),reason:'',evidenceReference:'',requestKey:crypto.randomUUID(),confirmedCashEffect:false});
async function api(path:string,opts:RequestInit={}){
 const token=localStorage.getItem('ngerp_token')||'';
 const headers:Record<string,string>={'Content-Type':'application/json'};
 if(token)headers.Authorization='Bearer '+token;
 const res=await fetch(path,{...opts,headers});const txt=await res.text();let body:any=null;
 try{body=txt?JSON.parse(txt):null}catch{body=txt}
 if(!res.ok)throw new Error(body?.message||body?.error||txt||'Error de comunicación');
 return body;
}

export function FinanceObligations({side,canWrite,canSettle,canCompensate=false,onError}:Props){
 const isAR=side==='AR',endpoint=base(side);
 const [docs,setDocs]=useState<Item[]>([]),[summary,setSummary]=useState<Item>({}),[parties,setParties]=useState<Item[]>([]),
       [accounts,setAccounts]=useState<Item[]>([]),[orders,setOrders]=useState<Item[]>([]),[wallets,setWallets]=useState<Item[]>([]);
 const [filter,setFilter]=useState(''),[status,setStatus]=useState('ALL'),[showCreate,setShowCreate]=useState(false);
 const [form,setForm]=useState(initial),[selected,setSelected]=useState<Item|null>(null),[payment,setPayment]=useState(initialPayment);
 const [compensation,setCompensation]=useState(initialCompensation);
 const [busy,setBusy]=useState(false),[message,setMessage]=useState('');
 const load=async()=>{
   const [records,stats,people,acc,orderList,walletList]=await Promise.all([
      api(endpoint),api(endpoint+'/summary'),api(isAR?'/api/clients':'/api/suppliers'),
      api('/api/finance/accounts'),
      api(isAR?'/api/orders':'/api/purchase-orders'),
      api('/api/finance/wallets')]);
   setDocs(records);setSummary(stats);setParties(people);setAccounts(acc);setOrders(orderList);setWallets(walletList);
 };
 useEffect(()=>{setSelected(null);setShowCreate(false);setForm(initial());setPayment(initialPayment());setCompensation(initialCompensation());
   setMessage('');load().catch((e:Error)=>onError(e.message));},[side]);
 const filtered=useMemo(()=>docs.filter(d=>{
   const all=[d.reference_number,d.document_reference,d.party_name,d.source_kind].join(' ').toLocaleLowerCase('es');
   return (status==='ALL'||d.payment_status===status)&&all.includes(filter.toLocaleLowerCase('es').trim());
 }),[docs,filter,status]);
 const relevantOrders=useMemo(()=>orders.map(o=>isAR?{
    id:o.header?.id,partyId:o.header?.clientId,number:o.header?.orderNumber,status:o.header?.status
 }:{
    id:o.id,partyId:o.supplier_id,number:o.order_number,status:o.status
 }).filter(o=>o.id&&o.partyId===form.partyId&&o.status!=='CANCELLED'),[orders,isAR,form.partyId]);
 const activeControls=accounts.filter(a=>a.active&&a.kind===(isAR?'ASSET':'LIABILITY'));
 const create=async(e:React.FormEvent)=>{
  e.preventDefault();if(busy)return;
  try{
   setBusy(true);setMessage('');
   await api(endpoint,{method:'POST',body:JSON.stringify({
    ...form,salesOrderId:isAR?form.salesOrderId||null:null,
    purchaseOrderId:isAR?null:form.purchaseOrderId||null,total:Number(form.total),
   })});
   setForm(initial());setShowCreate(false);await load();
   setMessage('Obligación registrada en el auxiliar. No se emitió ningún comprobante ni se contabilizó su devengo.');
  }catch(error:any){setMessage('Error: '+(error.message||'No se registró el documento'))}
  finally{setBusy(false)}
 };
 const open=async(id:string)=>{
   try{setMessage('');setSelected(await api(endpoint+'/'+id));setPayment(initialPayment());setCompensation(initialCompensation());}
   catch(e:any){onError(e.message)}
 };
 const settle=async(e:React.FormEvent)=>{
   e.preventDefault();if(!selected||busy)return;
   try{
    setBusy(true);setMessage('');
    const result=await api(endpoint+'/'+selected.id+'/settlements',{method:'POST',body:JSON.stringify({
      ...payment,amount:Number(payment.amount)
    })});
    setSelected(result);await load();setPayment(initialPayment());
    setMessage(isAR?'Cobro aplicado y asiento de tesorería generado.':'Pago aplicado y asiento de tesorería generado.');
   }catch(error:any){setMessage('Error: '+(error.message||'No se aplicó el movimiento'))}
   finally{setBusy(false)}
 };
 const compensate=async(e:React.FormEvent)=>{
   e.preventDefault();if(!selected||busy||!canCompensate||!compensation.allocationId)return;
   try{
    setBusy(true);setMessage('');
    const result=await api(endpoint+'/'+selected.id+'/allocations/'+compensation.allocationId+'/compensations',{
      method:'POST',body:JSON.stringify({
       date:compensation.date,reason:compensation.reason,evidenceReference:compensation.evidenceReference,
       requestKey:compensation.requestKey,confirmedCashEffect:compensation.confirmedCashEffect
      })
    });
    setSelected(result);await load();setCompensation(initialCompensation());
    setMessage(isAR?'Cobro compensado y saldo pendiente restaurado.':'Pago compensado y saldo pendiente restaurado.');
   }catch(error:any){setMessage('Error: '+(error.message||'No se pudo compensar la aplicación'))}
   finally{setBusy(false)}
 };
 const selectedAllocation=(selected?.allocations||[]).find((a:Item)=>a.id===compensation.allocationId);
 const update=(key:string,value:string)=>setForm(f=>({...f,[key]:value}));
 const selectSource=(source:string)=>setForm(f=>({...f,sourceKind:source,documentType:source==='SUNAT_REGISTERED'?'INVOICE':source}));
 const amountValid=(v:string)=>/^\d+(?:\.\d{1,2})?$/.test(v)&&Number(v)>0;
 return <div className="fin-page">
   <div className="sales-head"><div>
    <h2>{isAR?'Cuentas por cobrar':'Cuentas por pagar'}</h2>
    <p>{isAR?'Saldos de clientes, vencimientos y cobros parciales.':'Saldos de proveedores, vencimientos y pagos parciales.'}</p>
    </div>{canWrite&&<button className="primary" onClick={()=>{setShowCreate(v=>!v);setSelected(null)}}>{showCreate?'Cerrar formulario':isAR?'+ Nueva cuenta por cobrar':'+ Nueva cuenta por pagar'}</button>}</div>
   <div className="fin-notice"><b>Control auxiliar interno, moneda PEN.</b> Registrar aquí una factura/boleta externa NO la emite ni consulta en SUNAT.
    El documento se anota sin asiento de devengo automático; Finanzas deberá conciliar la deuda y su cuenta de control con los asientos correspondientes.
   </div>
   {message&&<div role="status" className={message.startsWith('Error:')?'fin-message error':'fin-message'}>{message}</div>}
   <div className="fin-summary-grid">
    <div className="card"><small>Documentos registrados</small><strong>{summary.documents||0}</strong></div>
    <div className="card"><small>Importe total</small><strong>{cash(summary.total)}</strong></div>
    <div className="card"><small>{isAR?'Cobrado':'Pagado'}</small><strong>{cash(summary.applied)}</strong></div>
    <div className="card"><small>Saldo pendiente</small><strong>{cash(summary.outstanding)}</strong></div>
    <div className="card"><small>Documentos vencidos sin cancelar</small><strong>{summary.overdue_documents||0}</strong></div>
   </div>

   {showCreate&&<section className="panel">
    <div className="panelhead"><div><h3>Registrar obligación</h3><p>Ingrese un documento de control, un saldo inicial o un comprobante emitido externamente.</p></div></div>
    <form onSubmit={create} className="fin-form">
     <label>{isAR?'Cliente':'Proveedor'} *<select required value={form.partyId} onChange={e=>setForm(f=>({...f,partyId:e.target.value,salesOrderId:'',purchaseOrderId:''}))}>
      <option value="">Seleccione...</option>{parties.filter(p=>p.active).map(p=><option key={p.id} value={p.id}>{isAR?p.documentNumber:p.ruc} · {p.name}</option>)}
     </select></label>
     <label>Origen *<select value={form.sourceKind} onChange={e=>selectSource(e.target.value)}>
      {Object.entries(sourceNames).map(([v,label])=><option key={v} value={v}>{label}</option>)}
     </select></label>
     {form.sourceKind==='SUNAT_REGISTERED'&&<label>Tipo de comprobante externo *
       <select value={form.documentType} onChange={e=>update('documentType',e.target.value)}>
        {['INVOICE','RECEIPT','OTHER'].map(v=><option key={v} value={v}>{docTypeNames[v]}</option>)}
       </select></label>}
     <label>Referencia / serie y número *<input required maxLength={100} value={form.documentReference}
      onChange={e=>update('documentReference',e.target.value)} placeholder={form.sourceKind==='SUNAT_REGISTERED'?'Ej.: F001-0000123':'Ej.: SALDO-2026-01'}/></label>
     <label>Cuenta de control *<select required value={form.controlAccountId} onChange={e=>update('controlAccountId',e.target.value)}>
       <option value="">Seleccione...</option>{activeControls.map(a=><option key={a.id} value={a.id}>{a.code} · {a.name}</option>)}
     </select></label>
     <label>Fecha del documento *<input type="date" required value={form.issueDate} onChange={e=>setForm(f=>({...f,issueDate:e.target.value,dueDate:f.dueDate<e.target.value?e.target.value:f.dueDate}))}/></label>
     <label>Vencimiento *<input type="date" min={form.issueDate} required value={form.dueDate} onChange={e=>update('dueDate',e.target.value)}/></label>
     <label>Importe (S/) *<input required min="0.01" step="0.01" type="number" value={form.total} onChange={e=>update('total',e.target.value)}/></label>
     <label>{isAR?'Pedido de venta':'Orden de compra'} (opcional)<select value={isAR?form.salesOrderId:form.purchaseOrderId}
      onChange={e=>update(isAR?'salesOrderId':'purchaseOrderId',e.target.value)}>
       <option value="">Sin vincular</option>{relevantOrders.map(o=><option key={o.id} value={o.id}>{o.number}</option>)}
     </select></label>
     <label className="fin-wide">Observaciones<input maxLength={500} value={form.notes} onChange={e=>update('notes',e.target.value)} placeholder="Información de control, sin datos sensibles innecesarios"/></label>
     <button className="primary" type="submit" disabled={busy||!amountValid(form.total)||!form.partyId||!form.controlAccountId}>{busy?'Guardando...':'Registrar saldo'}</button>
    </form>
    {activeControls.length===0&&<p className="fin-unbalanced">Primero configure una cuenta {isAR?'de activo':'de pasivo'} en Contabilidad.</p>}
   </section>}

   <section className="panel">
    <div className="panelhead"><div><h3>Documentos y vencimientos</h3><p>Consulte las obligaciones sin modificar sus importes históricos.</p></div></div>
    <div className="fin-filters"><label>Buscar<input value={filter} onChange={e=>setFilter(e.target.value)} placeholder="Número, tercero o documento"/></label>
     <label>Estado<select value={status} onChange={e=>setStatus(e.target.value)}>
      <option value="ALL">Todos</option>{Object.entries(dueStatus).map(([v,label])=><option value={v} key={v}>{label}</option>)}
     </select></label></div>
    <div className="tablewrap"><table>
     <thead><tr><th>N.°</th><th>{isAR?'Cliente':'Proveedor'}</th><th>Documento</th><th>Vence</th><th>Total</th><th>{isAR?'Cobrado':'Pagado'}</th><th>Saldo</th><th>Estado</th><th/></tr></thead>
     <tbody>{filtered.map(d=><tr key={d.id}>
      <td>{d.reference_number}</td><td>{d.party_name}</td><td>{d.document_reference}<small className="cell-sub">{sourceNames[d.source_kind]||d.source_kind}</small></td>
      <td>{d.due_date}</td><td>{cash(d.total)}</td><td>{cash(d.applied)}</td><td><b>{cash(d.outstanding)}</b></td>
      <td><span className={'statuspill '+(d.payment_status==='PAID'?'good':d.payment_status==='OVERDUE'?'bad':'warn')}>{dueStatus[d.payment_status]||d.payment_status}</span></td>
      <td><button type="button" onClick={()=>void open(d.id)}>Ver</button></td>
     </tr>)}</tbody></table></div>
    {filtered.length===0&&<p>No hay obligaciones que coincidan con los filtros.</p>}
   </section>

   {selected&&<section className="panel">
    <div className="panelhead"><div><h3>{selected.reference_number} · {selected.party_name}</h3>
      <p>{selected.document_reference} · {sourceNames[selected.source_kind]} · saldo {cash(selected.outstanding)}</p></div>
      <button type="button" onClick={()=>{setSelected(null);setMessage('')}}>Cerrar detalle</button>
    </div>
    <div className="fin-detail">
      <b>Historial de {isAR?'cobros':'pagos'}</b>
      <div className="tablewrap"><table><thead><tr><th>Fecha</th><th>Caja/Banco</th><th>Movimiento</th><th>Importe</th><th>Estado</th><th>Responsable</th><th>Corrección</th></tr></thead>
        <tbody>{(selected.allocations||[]).map((a:Item)=><tr key={a.id}>
          <td>{a.applied_date}</td><td>{a.wallet_name}</td><td>{a.movement_number}</td>
          <td>{cash(a.amount)}</td>
          <td>{a.allocation_status==='COMPENSATED'?'Compensado':'Aplicado'}</td>
          <td>{a.created_by}</td>
          <td>{a.allocation_status==='COMPENSATED'?<span className="fin-compensated">
            <b>{a.compensating_movement_number}</b>
            <small>Referencia: {a.evidence_reference}</small>
            <small>Motivo: {a.compensation_reason}</small>
           </span>:canCompensate?<button type="button" disabled={busy}
             onClick={()=>setCompensation({...initialCompensation(),allocationId:a.id,date:today()})}>
             Compensar aplicación
           </button>:<span>—</span>}</td>
        </tr>)}</tbody>
       </table></div>
      {(selected.allocations||[]).length===0&&<p>Sin aplicaciones registradas.</p>}
    </div>
    {canCompensate&&selectedAllocation&&selectedAllocation.allocation_status!=='COMPENSATED'&&<form className="fin-compensation-form" onSubmit={compensate}>
      <div>
       <h4>{isAR?'Compensación de cobro':'Compensación de pago'} · {cash(selectedAllocation.amount)}</h4>
       <p>Solo registre esta corrección cuando se haya verificado la {isAR?'devolución real del dinero al cliente':'recuperación real del dinero del proveedor'}.
        El ERP no ordena movimientos en bancos externos ni anula comprobantes SUNAT.</p>
      </div>
      <div className="fin-form">
       <label>Fecha del movimiento inverso *<input required type="date" min={selectedAllocation.applied_date}
         value={compensation.date} onChange={e=>setCompensation({...compensation,date:e.target.value})}/></label>
       <label>Referencia del sustento *<input required minLength={6} maxLength={120}
         value={compensation.evidenceReference} onChange={e=>setCompensation({...compensation,evidenceReference:e.target.value})}
         placeholder="Voucher, recibo o constancia"/></label>
       <label className="fin-wide">Motivo de corrección *<textarea required rows={2} minLength={10} maxLength={500}
         value={compensation.reason} onChange={e=>setCompensation({...compensation,reason:e.target.value})}
         placeholder="Detalle del error y de la operación monetaria inversa"/></label>
      </div>
      <label className="fin-check"><input type="checkbox" checked={compensation.confirmedCashEffect}
        onChange={e=>setCompensation({...compensation,confirmedCashEffect:e.target.checked})}/>
        Confirmo que el movimiento monetario inverso fue realizado y verificado; el sustento está disponible.</label>
      <div className="fin-compensation-actions">
       <button type="button" disabled={busy} onClick={()=>setCompensation(initialCompensation())}>Cancelar</button>
       <button type="submit" className="primary" disabled={busy||!compensation.confirmedCashEffect
         ||compensation.reason.trim().length<10||compensation.evidenceReference.trim().length<6
         ||compensation.date<selectedAllocation.applied_date}>
         {busy?'Compensando...':'Confirmar compensación'}
       </button>
      </div>
     </form>}
    {canSettle&&Number(selected.outstanding)>0&&<form className="fin-form" onSubmit={settle}>
     <label>Caja / Banco *<select required value={payment.walletId} onChange={e=>setPayment({...payment,walletId:e.target.value})}>
      <option value="">Seleccione...</option>{wallets.filter(w=>w.active).map(w=><option key={w.id} value={w.id}>{w.code} · {w.name} · {cash(w.balance)}</option>)}
     </select></label>
     <label>Fecha de {isAR?'cobro':'pago'} *<input required type="date" value={payment.date} onChange={e=>setPayment({...payment,date:e.target.value})}/></label>
     <label>Importe (S/) *<input type="number" step="0.01" min="0.01" max={Number(selected.outstanding)}
       required value={payment.amount} onChange={e=>setPayment({...payment,amount:e.target.value})}/></label>
     <button className="primary" type="submit" disabled={busy||!payment.walletId||!amountValid(payment.amount)||Number(payment.amount)>Number(selected.outstanding)}>
      {busy?'Aplicando...':isAR?'Registrar cobro':'Registrar pago'}
     </button>
    </form>}
    <p className="inventory-note">La aplicación genera un asiento de tesorería; el asiento de devengo del documento debe conciliarse por separado. No se envían comprobantes a SUNAT.</p>
   </section>}
 </div>;
}

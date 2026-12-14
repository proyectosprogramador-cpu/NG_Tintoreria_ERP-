import React,{useEffect,useState} from 'react';
import './finance.css';
import {TreasuryOperations} from './treasury-operations';
import {FinanceIntegrity} from './finance-integrity';
import {BankReconciliation} from './bank-reconciliation';
import {CashDailyClose} from './cash-daily-close';

type Props={area:'ledger'|'treasury';canWrite:boolean;canPost:boolean;canClose:boolean;canReverse?:boolean;canReconcile?:boolean;canTransfer?:boolean;canCashCount?:boolean;canBankRead?:boolean;canBankWrite?:boolean;canCashClosureRead?:boolean;canCashClosureWrite?:boolean;onError:(s:string)=>void};
type Row=Record<string,any>;
const API='/api/finance';
const today=()=>new Date().toLocaleDateString('en-CA',{timeZone:'America/Lima'});
const money=(v:any)=>new Intl.NumberFormat('es-PE',{style:'currency',currency:'PEN'}).format(Number(v||0));
async function request(path:string,opts:RequestInit={}){
 const token=localStorage.getItem('ngerp_token');
 const headers:Record<string,string>={'Content-Type':'application/json'};
 if(token)headers.Authorization='Bearer '+token;
 const res=await fetch(API+path,{...opts,headers});
 const txt=await res.text();let body:any=null;
 try{body=txt?JSON.parse(txt):null}catch{body=txt}
 if(!res.ok)throw new Error(body?.message||body?.error||txt||'No se pudo completar la solicitud');
 return body;
}
const A:Record<string,string>={ASSET:'Activo',LIABILITY:'Pasivo',EQUITY:'Patrimonio',REVENUE:'Ingreso',EXPENSE:'Gasto'};
const K:Record<string,string>={CASH:'Caja',BANK:'Banco'};
const initLine=()=>({accountId:'',debit:'',credit:'',detail:''});
const initialJournal=()=>({date:today(),description:'',lines:[initLine(),initLine()]});
const initialWallet=()=>({code:'',name:'',type:'CASH',glAccountId:'',bankName:'',accountLastFour:''});
const initialMovement=()=>({walletId:'',date:today(),direction:'IN',amount:'',description:'',counterparty:'',counterAccountId:'',externalKey:crypto.randomUUID()});
const maxTwoDecimals=(v:any)=>Number.isFinite(Number(v))&&Number(v)>=0&&/^\d+(?:\.\d{1,2})?$/.test(String(v));

export function FinanceCenter({area,canWrite,canPost,canClose,canReverse=false,canReconcile=false,canTransfer=false,canCashCount=false,canBankRead=false,canBankWrite=false,canCashClosureRead=false,canCashClosureWrite=false,onError}:Props){
 const [accounts,setAccounts]=useState<Row[]>([]),[periods,setPeriods]=useState<Row[]>([]),[entries,setEntries]=useState<Row[]>([]);
 const [balance,setBalance]=useState<Row[]>([]),[wallets,setWallets]=useState<Row[]>([]),[movements,setMovements]=useState<Row[]>([]);
 const [tab,setTab]=useState(area==='ledger'?'accounts':'wallets'),[busy,setBusy]=useState(false),[message,setMessage]=useState('');
 const [account,setAccount]=useState({code:'',name:'',kind:'ASSET'});
 const [period,setPeriod]=useState({year:new Date().getFullYear().toString(),month:(new Date().getMonth()+1).toString()});
 const [journal,setJournal]=useState(initialJournal),[journalConfirm,setJournalConfirm]=useState(false);
 const [wallet,setWallet]=useState(initialWallet),[move,setMove]=useState(initialMovement);
 const [selectedEntry,setSelectedEntry]=useState<Row|null>(null);
 useEffect(()=>setTab(area==='ledger'?'accounts':'wallets'),[area]);
 const refresh=async()=>{
  if(area==='ledger'){
   const [a,p,e,b]=await Promise.all([request('/accounts'),request('/periods'),request('/entries'),request('/trial-balance')]);
   setAccounts(a);setPeriods(p);setEntries(e);setBalance(b);
  }else{
   const [a,w,m]=await Promise.all([request('/accounts'),request('/wallets'),request('/movements')]);
   setAccounts(a);setWallets(w);setMovements(m);
  }
 };
 useEffect(()=>{refresh().catch((e:Error)=>onError(e.message))},[area]);
 const submit=async(fn:()=>Promise<unknown>,done:string)=>{
  try{setBusy(true);setMessage('');await fn();await refresh();setMessage(done)}
  catch(e:any){setMessage('Error: '+(e?.message||'No se pudo guardar'))}
  finally{setBusy(false)}
 };
 const newAccount=()=>submit(()=>request('/accounts',{method:'POST',body:JSON.stringify(account)}),'Cuenta registrada.'),
       newPeriod=()=>submit(()=>request('/periods',{method:'POST',body:JSON.stringify({year:Number(period.year),month:Number(period.month)})}),'Período abierto.');
 const closePeriod=async(id:string)=>{
  if(!window.confirm('Al cerrar el período ya no se podrán registrar asientos con sus fechas. ¿Confirmar cierre?'))return;
  await submit(()=>request('/periods/'+id+'/close',{method:'POST'}),'Período cerrado.');
 };
 const debit=journal.lines.reduce((n,l)=>n+Number(l.debit||0),0),credit=journal.lines.reduce((n,l)=>n+Number(l.credit||0),0);
 const validJournal=journal.description.trim().length>0&&journal.date&&journal.lines.length>=2&&debit>0
    &&Math.abs(debit-credit)<0.001&&journal.lines.every(l=>l.accountId&&maxTwoDecimals(l.debit||'0')&&maxTwoDecimals(l.credit||'0')
      &&(Number(l.debit||0)>0)!==(Number(l.credit||0)>0));
 const saveJournal=()=>submit(async()=>{
  await request('/entries',{method:'POST',body:JSON.stringify({...journal,lines:journal.lines.map(l=>({
    accountId:l.accountId,debit:Number(l.debit||0),credit:Number(l.credit||0),detail:l.detail
  }))})});
  setJournal(initialJournal());setJournalConfirm(false);
 },'Asiento contabilizado. No se puede editar un asiento confirmado.');
 const patchLine=(idx:number,key:string,val:string)=>setJournal(prev=>({...prev,lines:prev.lines.map((line,i)=>i===idx?{...line,[key]:val}:line)}));
 const saveWallet=()=>submit(async()=>{
   await request('/wallets',{method:'POST',body:JSON.stringify(wallet)});
   setWallet(initialWallet());
 },'Caja o cuenta bancaria registrada.');
 const currentWallet=wallets.find(w=>w.id===move.walletId);
 const saveMovement=()=>submit(async()=>{
   await request('/movements',{method:'POST',body:JSON.stringify({...move,amount:Number(move.amount)})});
   setMove(initialMovement());
 },'Movimiento registrado y asiento generado.');
 return <div className="fin-page">
   <div className="sales-head"><div><h2>{area==='ledger'?'Contabilidad':'Cajas y bancos'}</h2><p>{area==='ledger'?'Plan de cuentas, períodos y asientos de partida doble.':'Movimientos de tesorería vinculados automáticamente al libro contable.'}</p></div></div>
   <div className="fin-notice">Registro financiero interno en PEN. <b>No emite facturas, guías ni comprobantes SUNAT.</b> El plan contable definitivo, la moneda USD y la integración fiscal se habilitarán tras revisión contable.</div>
   {message&&<div className={message.startsWith('Error:')?'fin-message error':'fin-message'} role="status">{message}</div>}
   <div className="tabs fin-tabs" role="tablist">
   {(area==='ledger'?[['accounts','Plan de cuentas'],['periods','Períodos'],['entries','Asientos'],['balance','Balance de comprobación'],['reversals','Reversiones'],...(canReconcile?[['reconciliation','Conciliación']]:[])]:[['wallets','Cajas y bancos'],['movements','Movimientos'],['transfers','Traspasos internos'],['counts','Arqueos de caja'],...(canBankRead?[['bank-statements','Conciliación bancaria']]:[]),...(canCashClosureRead?[['cash-closures','Cierre diario de caja']]:[]) ]).map(([id,label])=>
     <button key={id} type="button" role="tab" aria-selected={tab===id} className={tab===id?'active':''} onClick={()=>setTab(id)}>{label}</button>)}
   </div>

   {area==='ledger'&&tab==='accounts'&&<section className="panel">
    <div className="panelhead"><h3>Maestro de cuentas</h3><p>El responsable contable debe revisar la codificación conforme al plan aplicable.</p></div>
    {canWrite&&<form className="fin-form" onSubmit={e=>{e.preventDefault();void newAccount()}}>
      <label>Código<input required maxLength={24} value={account.code} onChange={e=>setAccount({...account,code:e.target.value.toUpperCase()})} placeholder="Ej.: 101"/></label>
      <label>Descripción<input required maxLength={180} value={account.name} onChange={e=>setAccount({...account,name:e.target.value})}/></label>
      <label>Naturaleza<select value={account.kind} onChange={e=>setAccount({...account,kind:e.target.value})}>{Object.entries(A).map(([value,label])=><option key={value} value={value}>{label}</option>)}</select></label>
      <button className="primary" disabled={busy}>Registrar cuenta</button>
    </form>}
    <div className="tablewrap"><table><thead><tr><th>Código</th><th>Cuenta</th><th>Naturaleza</th><th>Estado</th></tr></thead><tbody>{accounts.map(row=><tr key={row.id}><td>{row.code}</td><td>{row.name}</td><td>{A[row.kind]||row.kind}</td><td>{row.active?'Activa':'Inactiva'}</td></tr>)}</tbody></table></div>
    {accounts.length===0&&<p>Aún no hay cuentas registradas. No se generan asientos sin cuentas configuradas.</p>}
   </section>}

   {area==='ledger'&&tab==='periods'&&<section className="panel">
    <div className="panelhead"><h3>Períodos contables</h3><p>Solo se contabiliza en meses abiertos. Los cierres requieren un permiso adicional.</p></div>
    {canWrite&&<form className="fin-form" onSubmit={e=>{e.preventDefault();void newPeriod()}}>
     <label>Año<input type="number" min={2000} max={2100} required value={period.year} onChange={e=>setPeriod({...period,year:e.target.value})}/></label>
     <label>Mes<select value={period.month} onChange={e=>setPeriod({...period,month:e.target.value})}>{Array.from({length:12},(_,i)=><option key={i+1} value={i+1}>{String(i+1).padStart(2,'0')}</option>)}</select></label>
     <button className="primary" disabled={busy}>Abrir período</button>
    </form>}
    <div className="tablewrap"><table><thead><tr><th>Mes</th><th>Estado</th><th>Creación</th><th>Acción</th></tr></thead><tbody>{periods.map(p=><tr key={p.id}><td>{String(p.fiscal_month).padStart(2,'0')}/{p.fiscal_year}</td><td><span className={'statuspill '+(p.status==='OPEN'?'good':'warn')}>{p.status==='OPEN'?'Abierto':'Cerrado'}</span></td><td>{p.created_by}</td><td>{canClose&&p.status==='OPEN'&&<button disabled={busy} onClick={()=>void closePeriod(p.id)}>Cerrar</button>}</td></tr>)}</tbody></table></div>
   </section>}

   {area==='ledger'&&tab==='entries'&&<section className="panel">
    <div className="panelhead"><h3>Asientos confirmados</h3><p>Los asientos confirmados no pueden borrarse ni editarse. La corrección deberá implementarse mediante asiento de reversión.</p></div>
    {canPost&&<form onSubmit={e=>{e.preventDefault();if(validJournal&&journalConfirm)void saveJournal()}} className="fin-journal">
      <div className="fin-form">
       <label>Fecha contable<input type="date" required value={journal.date} onChange={e=>setJournal({...journal,date:e.target.value})}/></label>
       <label className="fin-wide">Glosa del asiento<input required maxLength={350} value={journal.description} onChange={e=>setJournal({...journal,description:e.target.value})} placeholder="Concepto de la operación"/></label>
      </div>
      <div className="tablewrap"><table><thead><tr><th>Cuenta</th><th>Debe (S/)</th><th>Haber (S/)</th><th>Detalle</th><th/></tr></thead><tbody>{journal.lines.map((l,i)=><tr key={i}>
       <td><select value={l.accountId} required onChange={e=>patchLine(i,'accountId',e.target.value)}><option value="">Seleccione…</option>{accounts.filter(a=>a.active).map(a=><option key={a.id} value={a.id}>{a.code} · {a.name}</option>)}</select></td>
       <td><input type="number" min="0" step="0.01" value={l.debit} onChange={e=>patchLine(i,'debit',e.target.value)}/></td>
       <td><input type="number" min="0" step="0.01" value={l.credit} onChange={e=>patchLine(i,'credit',e.target.value)}/></td>
       <td><input value={l.detail} maxLength={250} onChange={e=>patchLine(i,'detail',e.target.value)}/></td>
       <td><button type="button" disabled={journal.lines.length<=2} onClick={()=>setJournal({...journal,lines:journal.lines.filter((_,idx)=>idx!==i)})}>Quitar</button></td>
      </tr>)}</tbody></table></div>
      <div className="fin-totals"><button type="button" disabled={journal.lines.length>=100} onClick={()=>setJournal({...journal,lines:[...journal.lines,initLine()]})}>+ Línea</button><b>Debe {money(debit)}</b><b>Haber {money(credit)}</b><span className={validJournal?'fin-balanced':'fin-unbalanced'}>{validJournal?'Cuadrado':'Por cuadrar'}</span></div>
      <label className="fin-check"><input type="checkbox" checked={journalConfirm} onChange={e=>setJournalConfirm(e.target.checked)}/> Confirmo el asiento y su contabilización irreversible en el período abierto.</label>
      <button className="primary" type="submit" disabled={busy||!validJournal||!journalConfirm}>Contabilizar asiento</button>
    </form>}
    <div className="tablewrap"><table><thead><tr><th>Número</th><th>Fecha</th><th>Glosa</th><th>Origen</th><th>Debe = Haber</th><th/></tr></thead><tbody>{entries.map(e=><tr key={e.id}><td>{e.entry_number}</td><td>{e.entry_date}</td><td>{e.description}</td><td>{e.source_type}</td><td>{money(e.total)}</td><td><button onClick={()=>request('/entries/'+e.id).then(setSelectedEntry).catch((x:Error)=>onError(x.message))}>Ver líneas</button></td></tr>)}</tbody></table></div>
    {selectedEntry&&<div className="fin-detail"><div className="panelhead"><h3>{selectedEntry.entry_number}</h3><button onClick={()=>setSelectedEntry(null)}>Cerrar detalle</button></div><div className="tablewrap"><table><thead><tr><th>Cuenta</th><th>Debe</th><th>Haber</th></tr></thead><tbody>{(selectedEntry.lines||[]).map((l:Row,i:number)=><tr key={i}><td>{l.code} · {l.name}</td><td>{money(l.debit)}</td><td>{money(l.credit)}</td></tr>)}</tbody></table></div></div>}
   </section>}

   {area==='ledger'&&tab==='balance'&&<section className="panel">
    <div className="panelhead"><h3>Balance de comprobación acumulado</h3><p>Sumas históricas por cuenta en soles; no equivale todavía a estados financieros ni libros electrónicos.</p></div>
    <div className="tablewrap"><table><thead><tr><th>Cuenta</th><th>Debe</th><th>Haber</th><th>Saldo deudor (+) / acreedor (−)</th></tr></thead><tbody>{balance.map(a=><tr key={a.id}><td>{a.code} · {a.name}</td><td>{money(a.debit)}</td><td>{money(a.credit)}</td><td>{money(a.balance)}</td></tr>)}</tbody></table></div>
   </section>}

   {area==='ledger'&&tab==='reversals'&&<FinanceIntegrity view="reversals" canReverse={canReverse&&canPost}
          onSaved={refresh} onError={onError}/>}
   {area==='ledger'&&tab==='reconciliation'&&canReconcile&&<FinanceIntegrity view="reconciliation"
          canReverse={false} onSaved={refresh} onError={onError}/>}
   {area==='treasury'&&tab==='bank-statements'&&canBankRead&&<BankReconciliation wallets={wallets} canWrite={canBankWrite} onError={onError}/>}
   {area==='treasury'&&tab==='cash-closures'&&canCashClosureRead&&<CashDailyClose wallets={wallets} canWrite={canCashClosureWrite} onSaved={refresh} onError={onError}/>}
   {area==='treasury'&&tab==='wallets'&&<section className="panel">
    <div className="panelhead"><h3>Cajas y cuentas bancarias</h3><p>El saldo proviene de movimientos registrados, no de información bancaria en línea.</p></div>
    {canWrite&&<form className="fin-form" onSubmit={e=>{e.preventDefault();void saveWallet()}}>
      <label>Tipo<select value={wallet.type} onChange={e=>setWallet({...wallet,type:e.target.value})}>{Object.entries(K).map(([value,label])=><option key={value} value={value}>{label}</option>)}</select></label>
      <label>Código<input required maxLength={40} value={wallet.code} onChange={e=>setWallet({...wallet,code:e.target.value.toUpperCase()})}/></label>
      <label>Nombre<input required maxLength={180} value={wallet.name} onChange={e=>setWallet({...wallet,name:e.target.value})}/></label>
      <label>Cuenta contable de activo<select required value={wallet.glAccountId} onChange={e=>setWallet({...wallet,glAccountId:e.target.value})}><option value="">Seleccione…</option>{accounts.filter(a=>a.active&&a.kind==='ASSET').map(a=><option key={a.id} value={a.id}>{a.code} · {a.name}</option>)}</select></label>
      {wallet.type==='BANK'&&<><label>Banco<input required maxLength={120} value={wallet.bankName} onChange={e=>setWallet({...wallet,bankName:e.target.value})}/></label><label>Últimos 4 dígitos de cuenta<input pattern="[0-9]{4}" maxLength={4} value={wallet.accountLastFour} onChange={e=>setWallet({...wallet,accountLastFour:e.target.value.replace(/\D/g,'').slice(0,4)})}/></label></>}
      <button className="primary" disabled={busy||!wallet.glAccountId}>Registrar {wallet.type==='CASH'?'caja':'banco'}</button>
    </form>}
    <div className="fin-wallet-grid">{wallets.map(w=><div key={w.id} className="card fin-wallet"><small>{K[w.wallet_type]||w.wallet_type} · {w.code}</small><b>{w.name}</b><strong>{money(w.balance)}</strong><small>{w.bank_name||'Caja física'} {w.account_last_four?'· ****'+w.account_last_four:''}</small></div>)}</div>
    {wallets.length===0&&<p>No hay cajas o bancos configurados. Primero cree sus cuentas contables de activo.</p>}
   </section>}

   {area==='treasury'&&tab==='transfers'&&<TreasuryOperations view="transfers" wallets={wallets}
        canWrite={canTransfer&&canWrite&&canPost} onSaved={refresh} onError={onError}/>}
   {area==='treasury'&&tab==='counts'&&<TreasuryOperations view="counts" wallets={wallets}
        canWrite={canCashCount&&canWrite} onSaved={refresh} onError={onError}/>}
   {area==='treasury'&&tab==='movements'&&<section className="panel">
    <div className="panelhead"><h3>Ingresos y egresos</h3><p>Cada movimiento genera un asiento de partida doble y requiere un período abierto. No ejecuta transferencias bancarias reales.</p></div>
    {canWrite&&<form className="fin-form" onSubmit={e=>{e.preventDefault();void saveMovement()}}>
     <label>Caja / Banco<select required value={move.walletId} onChange={e=>setMove({...move,walletId:e.target.value})}><option value="">Seleccione…</option>{wallets.filter(w=>w.active).map(w=><option key={w.id} value={w.id}>{w.code} · {w.name} · {money(w.balance)}</option>)}</select></label>
     <label>Movimiento<select value={move.direction} onChange={e=>setMove({...move,direction:e.target.value})}><option value="IN">Ingreso</option><option value="OUT">Egreso</option></select></label>
     <label>Fecha<input type="date" required value={move.date} onChange={e=>setMove({...move,date:e.target.value})}/></label>
     <label>Monto (PEN)<input required type="number" min="0.01" step="0.01" value={move.amount} onChange={e=>setMove({...move,amount:e.target.value})}/></label>
     <label>Cuenta contrapartida<select required value={move.counterAccountId} onChange={e=>setMove({...move,counterAccountId:e.target.value})}><option value="">Seleccione…</option>{accounts.filter(a=>a.active&&a.id!==currentWallet?.gl_account_id).map(a=><option key={a.id} value={a.id}>{a.code} · {a.name}</option>)}</select></label>
     <label>Referencia de tercero<input maxLength={180} value={move.counterparty} onChange={e=>setMove({...move,counterparty:e.target.value})}/></label>
     <label className="fin-wide">Concepto<input maxLength={350} required value={move.description} onChange={e=>setMove({...move,description:e.target.value})}/></label>
     <button className="primary" disabled={busy||!move.walletId||!move.counterAccountId||!maxTwoDecimals(move.amount)||Number(move.amount)<=0}>Registrar movimiento</button>
    </form>}
    <div className="tablewrap"><table><thead><tr><th>Número</th><th>Fecha</th><th>Caja/Banco</th><th>Ingreso / Egreso</th><th>Importe</th><th>Concepto</th><th>Asiento vinculado</th></tr></thead><tbody>{movements.map(m=><tr key={m.id}><td>{m.movement_number}</td><td>{m.movement_date}</td><td>{m.wallet_code}</td><td>{m.direction==='IN'?'Ingreso':'Egreso'}</td><td>{money(m.amount)}</td><td>{m.description}</td><td>{String(m.entry_id).slice(0,8)}…</td></tr>)}</tbody></table></div>
   </section>}
 </div>;
}

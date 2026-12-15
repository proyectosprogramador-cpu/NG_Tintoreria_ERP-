import React, {useEffect, useMemo, useRef, useState} from 'react';
import {createRoot} from 'react-dom/client';
import './styles.css';
import {availableRoute,resolveRoute,searchNavigation,visibleNavigation} from './navigation';
import {Quotations, SalesOrders} from './sales';
import {OrderTraceability} from './order-traceability';
import {ClientAnalytics} from './client-analytics';
import {Receptions} from './receptions';
import {ColorLaboratory} from './laboratory';
import {ProductionPlanning} from './production';
import {Inventory} from './inventory';
import {QualityControl} from './quality';
import {DispatchModule} from './dispatch';
import {IndustrialCosting} from './costing';
import {ManagementDashboard} from './dashboard';
import {ReportsCenter} from './reports';
import {SecurityCenter} from './security';
import {PilotReadiness} from './pilot';
import {DataImportCenter} from './data-import';
import {MaintenanceModule} from './maintenance';
import {ReturnsModule} from './returns';
import {DocumentCenter} from './documents';
import {SystemHealthCenter} from './system-health';
import {CopilotWidget} from './copilot';
import {CommunicationsCenter} from './communications';
import {FinanceCenter} from './finance';
import {FinanceObligations} from './finance-obligations';
import {FinanceLetters} from './finance-letters';
import {PersonnelCenter} from './personnel';
import {CompanyInstallation} from './company-installation';
import {ModuleCatalog} from './module-catalog';
import {roadmapGroups,roadmapStatus,filterRoadmap} from './module-roadmap';
import {invalidateCompanyBrand,removeCompanyLogo,uploadCompanyLogo,useCompanyBrand} from './branding';
import {codeText,digitsOnly,emailText,personText,preventInvalidNumberKey,validDigits,validEmail,validPerson} from './input-validation';

type AnyObj=Record<string,any>;
const API='/api';
function getToken(){return localStorage.getItem('ngerp_token')||''}
async function api(path:string,opts:RequestInit={}){const headers:any={'Content-Type':'application/json',...(opts.headers||{})};const t=getToken();if(t)headers.Authorization=`Bearer ${t}`;const r=await fetch(API+path,{...opts,headers});if(r.status===401&&path!=='/auth/login'){localStorage.removeItem('ngerp_token');setTimeout(()=>window.location.reload(),0);throw new Error('SESSION_EXPIRED')}const text=await r.text();let body:any=null;try{body=text?JSON.parse(text):null}catch{body=text}if(!r.ok)throw new Error(body?.message||body?.error||text||`HTTP ${r.status}`);return body}

const roleNames:Record<string,string>={ADMIN:'Administrador',SALES:'Ventas',LAB:'Laboratorio',PLANNING:'Planificación',PRODUCTION:'Producción',WAREHOUSE:'Almacén',PURCHASES:'Compras',QUALITY:'Calidad',DISPATCH:'Despacho / Cobranza',FINANCE:'Finanzas',MAINTENANCE:'Mantenimiento',BILLING:'Facturación'};
const masterMeta:any={
 fabrics:{title:'Telas',fields:[['code','Código'],['name','Nombre'],['composition','Composición'],['gsm','Gramaje'],['widthCm','Ancho cm'],['defaultUnit','Unidad']]},
 colors:{title:'Colores',fields:[['code','Código'],['name','Nombre'],['family','Familia'],['pantone','Pantone'],['surchargePct','Recargo %']]},
 processes:{title:'Procesos',fields:[['code','Código'],['name','Nombre'],['billingUnit','Unidad cobro'],['basePrice','Precio base'],['minimumLot','Lote mínimo']]},
 finishes:{title:'Acabados',fields:[['code','Código'],['name','Nombre'],['billingUnit','Unidad'],['additionalPrice','Precio adicional']]},
 units:{title:'Unidades',fields:[['code','Código'],['name','Nombre'],['symbol','Símbolo'],['dimension','Dimensión']]},
 machines:{title:'Máquinas',fields:[['code','Código'],['name','Nombre'],['minCapacityKg','Cap. mín kg'],['maxCapacityKg','Cap. máx kg'],['compatibleProcesses','Procesos compatibles'],['costPerHour','Costo máquina / hora (PEN)'],['brand','Marca'],['model','Modelo'],['serialNumber','N.° serie'],['location','Ubicación']]}
};

function App(){
 const [me,setMe]=useState<AnyObj|null>(null),[requestedRoute,setRoute]=useState('dashboard'),[error,setError]=useState(''),[mobile,setMobile]=useState(false);
 const [traceOrderId,setTraceOrderId]=useState<string|null>(null);
 const [navQuery,setNavQuery]=useState('');
 const [expandedGroups,setExpandedGroups]=useState(()=>new Set(['overview','commercial']));
 const [compact,setCompact]=useState(()=>window.matchMedia('(max-width:1050px)').matches);
 const menuButton=useRef<HTMLButtonElement>(null),menuClose=useRef<HTMLButtonElement>(null),menuSearch=useRef<HTMLInputElement>(null);
 const auths=useMemo(()=>new Set<string>((me?.authorities||[]) as string[]),[me]);
 const can=(p:string)=>auths.has(p)||auths.has('ROLE_ADMIN');
 const navGroups=useMemo(()=>visibleNavigation(auths),[auths]);
 const filteredGroups=useMemo(()=>searchNavigation(navGroups,navQuery),[navGroups,navQuery]);
 const roadmapGroupsVisible=useMemo(()=>auths.has('ROLE_ADMIN')?filterRoadmap(roadmapGroups,navQuery):[],[auths,navQuery]);
 const roadmapFound=roadmapGroupsVisible.reduce((sum,group)=>sum+group.modules.length,0);
 const items=navGroups.flatMap(group=>group.items);
 const route=resolveRoute(navGroups,requestedRoute);
 const activeItem=items.find(item=>item.route===route);
 const activeGroup=navGroups.find(group=>group.items.some(item=>item.route===route));
 useEffect(()=>{if(getToken())api('/auth/me').then(setMe).catch(()=>setMe(null))},[]);
 useEffect(()=>{
  const media=window.matchMedia('(max-width:1050px)');
  const resize=()=>{setCompact(media.matches);if(!media.matches)setMobile(false)};
  media.addEventListener('change',resize);
  return()=>media.removeEventListener('change',resize);
 },[]);
 useEffect(()=>{
  if(!activeGroup)return;
  setExpandedGroups(previous=>previous.has(activeGroup.id)?previous:new Set([...previous,activeGroup.id]));
 },[activeGroup?.id]);
 useEffect(()=>{if(mobile&&compact)menuClose.current?.focus()},[mobile,compact]);
 if(!me)return <Login onLogin={setMe}/>;
 if(me.mustChangePassword)return <ForcePasswordChange me={me} onDone={()=>{localStorage.removeItem('ngerp_token');setMe(null)}}/>;
 const logout=async()=>{try{await api('/auth/logout',{method:'POST'})}catch{}localStorage.removeItem('ngerp_token');setMe(null);setMobile(false);setNavQuery('');setRoute('dashboard')};
 function closeMenu(){setMobile(false);menuButton.current?.focus()}
 function navigate(next:string,orderId?:string){
  if(!availableRoute(navGroups,next)){setError('Esta sección no está habilitada para su usuario.');return}
  if(next==='order-traceability')setTraceOrderId(orderId??null);
  const group=navGroups.find(item=>item.items.some(entry=>entry.route===next));
  if(group)setExpandedGroups(previous=>new Set([...previous,group.id]));
  setRoute(next);setError('');setMobile(false);setNavQuery('');
  window.scrollTo({top:0,behavior:'auto'});
  window.requestAnimationFrame(()=>document.getElementById('module-content')?.focus({preventScroll:true}));
 }
 function toggleGroup(id:string){setExpandedGroups(previous=>{const next=new Set(previous);if(next.has(id))next.delete(id);else next.add(id);return next})}
 function menuKeys(event:React.KeyboardEvent<HTMLElement>){
  if(event.key==='Escape'){
   if(navQuery){setNavQuery('');event.preventDefault()}
   else if(mobile){closeMenu();event.preventDefault()}
  }
  if(event.key!=='Tab'||!compact||!mobile)return;
  const focusable=Array.from(event.currentTarget.querySelectorAll<HTMLElement>('button:not([disabled]),input:not([disabled]),[tabindex="0"]')).filter(element=>element.offsetParent!==null);
  const first=focusable[0],last=focusable[focusable.length-1];
  if(event.shiftKey&&document.activeElement===first){event.preventDefault();last?.focus()}
  else if(!event.shiftKey&&document.activeElement===last){event.preventDefault();first?.focus()}
 }
 return <div className="shell" onKeyDownCapture={preventInvalidNumberKey}>
  <a className="skip-link" href="#module-content">Ir al contenido</a>
  <aside id="erp-sidebar" className={mobile?'sidebar open':'sidebar'} aria-label="Menú principal" inert={compact&&!mobile} onKeyDown={menuKeys}>
   <div className="brand"><div className="mark">NG</div><div><b>NG Tintorería ERP</b><small>Gestión de tintorería</small></div><button ref={menuClose} type="button" className="menu-close" aria-label="Cerrar menú" onClick={closeMenu}>×</button></div>
   <div className="nav-search">
    <label htmlFor="module-search">Buscar una sección</label>
    <div className="nav-search-field"><input ref={menuSearch} id="module-search" type="search" value={navQuery} onChange={event=>setNavQuery(event.target.value)} placeholder="Pedidos, compras, máquinas…" autoComplete="off"/>{navQuery&&<button type="button" aria-label="Limpiar búsqueda" onClick={()=>{setNavQuery('');menuSearch.current?.focus()}}>×</button>}</div>
   </div>
   <nav className="navscroll" aria-label="Áreas de trabajo">
    {navQuery.trim()&&<p className="nav-search-summary" role="status">{filteredGroups.reduce((total,group)=>total+group.items.length,0)+roadmapFound} secciones encontradas{roadmapGroupsVisible.length>0?' (incluye próximas funciones bloqueadas)':''}</p>}
    {filteredGroups.map(group=>{
     const expanded=Boolean(navQuery.trim())||expandedGroups.has(group.id);
     return <div className="navgroup" key={group.id}>
      <button type="button" className="navgroup-toggle" aria-expanded={expanded} aria-controls={'nav-'+group.id} onClick={()=>toggleGroup(group.id)} disabled={Boolean(navQuery.trim())}>
       <span>{group.label}</span><span className="navgroup-chevron" aria-hidden="true">{expanded?'▾':'▸'}</span>
      </button>
      {expanded&&<div id={'nav-'+group.id}>{group.items.map(item=><button type="button" key={item.route} className={route===item.route?'nav active':'nav'} aria-current={route===item.route?'page':undefined} onClick={()=>navigate(item.route)}><span className="nav-indicator" aria-hidden="true"/>{item.label}</button>)}</div>}
     </div>
    })}
    {roadmapGroupsVisible.length>0&&<div className="roadmap-menu-section" aria-label="Funciones próximas y en revisión">
     <div className="roadmap-menu-caption">Funciones próximas · no disponibles</div>
     {roadmapGroupsVisible.map(group=>{
       const expanded=Boolean(navQuery.trim())||expandedGroups.has(group.id);
       return <div className="navgroup" key={group.id}>
         <button type="button" className="navgroup-toggle" aria-expanded={expanded} aria-controls={'nav-'+group.id}
           disabled={Boolean(navQuery.trim())} onClick={()=>toggleGroup(group.id)}>
           <span>{group.title}</span><span className="navgroup-chevron" aria-hidden="true">{expanded?'▾':'▸'}</span>
         </button>
         {expanded&&<div id={'nav-'+group.id}>
           {group.modules.map(module=><button type="button" key={module.id} className="roadmap-menu-disabled"
             disabled aria-label={module.title+' — '+roadmapStatus[module.status].label}
             title={roadmapStatus[module.status].explanation}>
             <span className="roadmap-menu-title">{module.title}</span>
             <span className="roadmap-menu-state">{roadmapStatus[module.status].short} · No disponible</span>
           </button>)}
         </div>}
       </div>;
     })}
   </div>}
   {navQuery.trim()&&filteredGroups.length===0&&roadmapFound===0&&<div className="nav-empty">Pruebe con «compras», «calidad» o «clientes». Solo se muestran las secciones habilitadas para su usuario.</div>}
   </nav>
   <div className="sidefoot"><div className="userline"><span className="useravatar">{String(me.displayName||'U').slice(0,1).toUpperCase()}</span><div><small>{me.displayName}</small><span>{(me.roles||[]).map((role:string)=>roleNames[role]||role).join(', ')}</span></div></div><button type="button" onClick={logout}>Cerrar sesión</button></div>
  </aside>
  {mobile&&<div className="backdrop" onClick={closeMenu} aria-hidden="true"/>}
  <main>
   <header><button ref={menuButton} type="button" className="hamb" aria-label={mobile?'Cerrar menú':'Abrir menú'} aria-expanded={mobile} aria-controls="erp-sidebar" onClick={()=>mobile?closeMenu():setMobile(true)}>☰</button><div className="page-location"><b>{activeItem?.label||'NG Tintorería ERP'}</b><small>{activeGroup?.label||'Gestión de tintorería'}</small></div><Status/></header>
   {error&&<div className="alert app-alert" role="alert"><span>{error}</span><button type="button" aria-label="Cerrar aviso" onClick={()=>setError('')}>×</button></div>}
   <section className="content" id="module-content" tabIndex={-1}>
    {activeItem&&<details className="module-help" key={route}><summary>Cómo usar esta sección</summary><p>{activeItem.help}</p></details>}
    {!route&&<div className="panel"><h2>Sin secciones asignadas</h2><p>Solicite al administrador que revise los permisos de su cuenta para acceder a las tareas de su área.</p></div>}
    {route==='dashboard'&&<ManagementDashboard canCosting={can('COSTING_READ')} canReportsExport={can('REPORTS_EXPORT')} onError={setError}/>}
    {route==='finance-ledger'&&<FinanceCenter area="ledger" canWrite={can('FINANCE_WRITE')} canPost={can('FINANCE_POST')} canClose={can('FINANCE_CLOSE')} canReverse={can('FINANCE_REVERSE')} canReconcile={can('TREASURY_READ')&&can('RECEIVABLES_READ')&&can('PAYABLES_READ')} onError={setError}/>}
    {route==='finance-treasury'&&<FinanceCenter area="treasury" canWrite={can('TREASURY_WRITE')} canPost={can('FINANCE_POST')} canClose={false} canTransfer={can('TREASURY_TRANSFER')} canCashCount={can('TREASURY_CASH_COUNT')} canBankRead={can('BANK_STATEMENTS_READ')} canBankWrite={can('BANK_STATEMENTS_WRITE')} canCashClosureRead={can('CASH_CLOSURE_READ')} canCashClosureWrite={can('CASH_CLOSURE_WRITE')} onError={setError}/>}
    {route==='finance-receivables'&&<FinanceObligations side="AR" canWrite={can('RECEIVABLES_WRITE')} canSettle={can('RECEIVABLES_SETTLE')&&can('TREASURY_WRITE')&&can('FINANCE_POST')} canCompensate={can('RECEIVABLES_COMPENSATE')&&can('TREASURY_WRITE')&&can('FINANCE_POST')} onError={setError}/>}
    {route==='finance-payables'&&<FinanceObligations side="AP" canWrite={can('PAYABLES_WRITE')} canSettle={can('PAYABLES_SETTLE')&&can('TREASURY_WRITE')&&can('FINANCE_POST')} canCompensate={can('PAYABLES_COMPENSATE')&&can('TREASURY_WRITE')&&can('FINANCE_POST')} onError={setError}/>}
    {route==='finance-letters-ar'&&<FinanceLetters side="AR" canWrite={can('LETTERS_WRITE')&&can('RECEIVABLES_WRITE')} canPay={can('LETTERS_SETTLE')&&can('RECEIVABLES_SETTLE')&&can('TREASURY_READ')&&can('TREASURY_WRITE')&&can('FINANCE_POST')} onError={setError}/>}
    {route==='finance-letters-ap'&&<FinanceLetters side="AP" canWrite={can('LETTERS_WRITE')&&can('PAYABLES_WRITE')} canPay={can('LETTERS_SETTLE')&&can('PAYABLES_SETTLE')&&can('TREASURY_READ')&&can('TREASURY_WRITE')&&can('FINANCE_POST')} onError={setError}/>}
    {route==='hr-personnel'&&<PersonnelCenter canWrite={can('HR_WRITE')}
      canAttendance={can('HR_ATTENDANCE_WRITE')} canIncidents={can('HR_INCIDENT_WRITE')}
      canReview={can('HR_INCIDENT_REVIEW')} onError={setError}/>}

    {route==='module-catalog'&&can('ROLE_ADMIN')&&<ModuleCatalog authorities={auths} onNavigate={navigate}/>}
    {route==='quotes'&&<Quotations canWrite={can('QUOTES_WRITE')} canApprove={can('QUOTES_APPROVE')} canCreateOrder={can('ORDERS_WRITE')} canReportsExport={can('REPORTS_EXPORT')} onError={setError}/>}
    {route==='orders'&&<SalesOrders canWrite={can('ORDERS_WRITE')} canReportsExport={can('REPORTS_EXPORT')} onError={setError} onTraceOrder={can('ORDERS_READ')?(id:string)=>navigate('order-traceability',id):undefined}/>}
    {route==='order-traceability'&&can('ORDERS_READ')&&<OrderTraceability initialOrderId={traceOrderId}/>}
    {route==='client-analytics'&&can('ORDERS_READ')&&<ClientAnalytics onTraceOrder={(id:string)=>navigate('order-traceability',id)}/>}
    {route==='receptions'&&<Receptions canWrite={can('RECEPTIONS_WRITE')} canRelease={can('RECEPTIONS_RELEASE')} canReportsExport={can('REPORTS_EXPORT')} onError={setError}/>}
    {route==='laboratory'&&<ColorLaboratory canWrite={can('LAB_REQUESTS_WRITE')} canApprove={can('LAB_REQUESTS_APPROVE')} canRelease={can('LAB_RECIPES_RELEASE')} canReportsExport={can('REPORTS_EXPORT')} onError={setError}/>}
    {route==='production'&&<ProductionPlanning canApproveCancellation={can('ROLE_ADMIN')} canPlan={can('PRODUCTION_PLANNING')} canExecute={can('PRODUCTION_EXECUTE')||can('PRODUCTION_ACTUALS')} canMaterials={can('INVENTORY_RESERVE')} canRequestPurchase={can('PURCHASE_REQUESTS_WRITE')} canReportsExport={can('REPORTS_EXPORT')} onError={setError}/>}
    {route==='maintenance'&&<MaintenanceModule canWrite={can('MAINTENANCE_WRITE')} canExecute={can('MAINTENANCE_EXECUTE')} canConfig={can('MAINTENANCE_CONFIG')} canReportsExport={can('REPORTS_EXPORT')} onError={setError}/>}
    {route==='quality'&&<QualityControl canWrite={can('QUALITY_WRITE')} canDecide={can('QUALITY_DECIDE')} canEvidence={can('QUALITY_EVIDENCE')} canReportsExport={can('REPORTS_EXPORT')} onError={setError}/>}
    {route==='dispatch'&&<DispatchModule canWrite={can('DISPATCH_WRITE')} canConfirm={can('DISPATCH_CONFIRM')} canDeliver={can('DISPATCH_DELIVERY')} canReportsExport={can('REPORTS_EXPORT')} onError={setError}/>}
    {route==='returns'&&<ReturnsModule canWrite={can('RETURNS_WRITE')} canDecide={can('RETURNS_DECIDE')} canReprocess={can('RETURNS_REPROCESS')} canReportsExport={can('REPORTS_EXPORT')} onError={setError}/>}
    {route==='costing'&&<IndustrialCosting canCalculate={can('COSTING_CALCULATE')} canConfig={can('COSTING_CONFIG')} canReportsExport={can('REPORTS_EXPORT')} onError={setError}/>}
    {route==='inventory'&&<Inventory canMove={can('INVENTORY_MOVEMENTS')} canCreateItem={can('INVENTORY_ITEMS_WRITE')} canReserve={can('INVENTORY_RESERVE')} canRequestRead={can('PURCHASE_REQUESTS_READ')} canRequest={can('PURCHASE_REQUESTS_WRITE')} canApprove={can('PURCHASE_REQUESTS_APPROVE')} canPurchaseRead={can('PURCHASE_ORDERS_READ')} canPurchaseWrite={can('PURCHASE_ORDERS_WRITE')} canPurchaseApprove={can('PURCHASE_ORDERS_APPROVE')} canReceive={can('PURCHASE_RECEIPTS')} canSupplierRead={can('SUPPLIERS_READ')} canSupplierWrite={can('SUPPLIERS_WRITE')} canReportsExport={can('REPORTS_EXPORT')} onError={setError}/>}
    {route==='company'&&<Company canWrite={can('COMPANY_WRITE')} onError={setError}/>}
    {route==='company-installation'&&<CompanyInstallation
      canWrite={can('COMPANY_CONFIG_WRITE')}
      canReview={can('COMPANY_CONFIG_REVIEW')}
      onError={setError} canOpenCompany={can('COMPANY_READ')} onNavigateCompany={()=>navigate('company')}/>}

    {route==='imports'&&<DataImportCenter canWrite={can('DATA_IMPORT_WRITE')} onError={setError}/>}
    {route==='users'&&<Users canWrite={can('USERS_WRITE')} canSecurityManage={can('SECURITY_MANAGE')} onError={setError}/>}
    {route==='clients'&&<SimpleCrud kind="clients" title="Clientes" canWrite={can('CLIENTS_WRITE')} onError={setError}/>}
    {route==='suppliers'&&<SimpleCrud kind="suppliers" title="Proveedores" canWrite={can('SUPPLIERS_WRITE')} onError={setError}/>}
    {route==='masters'&&<Masters canWrite={can('MASTERS_WRITE')} onError={setError}/>}
    {route==='formulas'&&<Formulas canWrite={can('FORMULAS_WRITE')} canRelease={can('FORMULAS_RELEASE')} onError={setError}/>}
    {route==='pricing'&&<Pricing canWrite={can('PRICING_WRITE')} onError={setError}/>}
    {route==='documents'&&<DocumentCenter canWriteScope={(type:string)=>type==='SALES_ORDER'?can('ORDERS_WRITE'):type==='PRODUCTION_ORDER'?(can('PRODUCTION_PLANNING')||can('PRODUCTION_EXECUTE')||can('PRODUCTION_ACTUALS')):type==='QUALITY_INSPECTION'?(can('QUALITY_WRITE')||can('QUALITY_EVIDENCE')):type==='DISPATCH'?can('DISPATCH_WRITE'):false} canWrite={can('DOCUMENTS_WRITE')} canArchive={can('DOCUMENTS_ARCHIVE')} canReportsExport={can('REPORTS_EXPORT')&&can('ROLE_ADMIN')} onError={setError}/>}
    {route==='reports'&&<ReportsCenter authorities={auths} onError={setError}/>}
    {route==='pilot'&&<PilotReadiness canWrite={can('PILOT_WRITE')} canValidate={can('PILOT_VALIDATE')} canReportsExport={can('REPORTS_EXPORT')} onError={setError}/>}
    {route==='communications'&&<CommunicationsCenter canManage={can('NOTIFICATIONS_MANAGE')} onError={setError}/>}
    {route==='security'&&<SecurityCenter canManage={can('SECURITY_MANAGE')} onError={setError}/>}
    {route==='systemhealth'&&<SystemHealthCenter canManage={can('SYSTEM_HEALTH_MANAGE')} onError={setError}/>}
    {route==='audit'&&<Audit onError={setError}/>}
   </section>
   {can('COPILOT_USE')&&<CopilotWidget route={route} routeLabel={activeItem?.label||'ERP'} displayName={me.displayName||me.email} onNavigate={navigate} onError={setError}/>}
  </main>
 </div>
}

function Login(_:any){
  const params=new URLSearchParams(window.location.search);
  const queryToken=params.get('resetToken')||params.get('reset')||'';
  const [mode,setMode]=useState<'login'|'forgot'|'reset'>(queryToken?'reset':'login');
  const [email,setEmail]=useState('');
  const [password,setPassword]=useState('');
  const [newPassword,setNewPassword]=useState('');
  const [confirmPassword,setConfirmPassword]=useState('');
  const [busy,setBusy]=useState(false);
  const [localError,setLocalError]=useState('');
  const [message,setMessage]=useState('');

  function switchMode(next:'login'|'forgot'|'reset'){
    setLocalError('');setMessage('');setMode(next);
  }

  async function signIn(e:any){
    e?.preventDefault();setLocalError('');setMessage('');
    if(!email.trim()){setLocalError('Ingrese su correo.');return}
    if(!validEmail(email)){setLocalError('Ingrese un correo electrónico válido.');return}
    if(!password){setLocalError('Ingrese su contraseña.');return}
    try{
      setBusy(true);
      const out=await api('/auth/login',{method:'POST',body:JSON.stringify({email:email.trim().toLowerCase(),password})});
      const access=out?.token||out?.accessToken||out?.access_token;
      if(!access)throw new Error('No se recibió una sesión válida.');
      localStorage.setItem('ngerp_token',access);
      window.location.replace(window.location.pathname);
    }catch(e:any){
      const m=String(e?.message||'');
      setLocalError(m==='SESSION_EXPIRED'?'La sesión expiró. Ingrese nuevamente.':m||'No se pudo iniciar sesión. Revise sus credenciales.');
    }finally{setBusy(false)}
  }

  async function requestReset(e:any){
    e?.preventDefault();setLocalError('');setMessage('');
    if(!validEmail(email)){setLocalError('Ingrese un correo electrónico válido.');return}
    try{
      setBusy(true);
      const out=await api('/auth/forgot-password',{method:'POST',body:JSON.stringify({email:email.trim().toLowerCase()})});
      setMessage(out?.message||'Si el correo corresponde a una cuenta activa, recibirá instrucciones para recuperar el acceso.');
    }catch(e:any){
      setLocalError(e?.message||'No se pudo procesar la solicitud.');
    }finally{setBusy(false)}
  }

  async function resetPassword(e:any){
    e?.preventDefault();setLocalError('');setMessage('');
    if(!queryToken){setLocalError('El enlace de recuperación no es válido. Solicite uno nuevo.');return}
    if(newPassword.length<10||!/[A-Z]/.test(newPassword)||!/[a-z]/.test(newPassword)||!/[0-9]/.test(newPassword)||!/[^A-Za-z0-9]/.test(newPassword)){
      setLocalError('La contraseña debe tener 10 o más caracteres, mayúscula, minúscula, número y símbolo.');return
    }
    if(newPassword!==confirmPassword){setLocalError('Las contraseñas no coinciden.');return}
    try{
      setBusy(true);
      const out=await api('/auth/reset-password',{method:'POST',body:JSON.stringify({token:queryToken,newPassword})});
      window.history.replaceState({},'',window.location.pathname);
      setNewPassword('');setConfirmPassword('');
      setMessage(out?.message||'Contraseña actualizada correctamente.');
      setMode('login');
    }catch(e:any){setLocalError(e?.message||'No se pudo cambiar la contraseña.')}finally{setBusy(false)}
  }

  return <div className="login-industrial">
    <section className="login-industrial-visual" aria-label="Tintorería industrial">
      <div className="login-visual-shade"/>
      <div className="login-visual-copy">
        <span className="login-kicker">GESTIÓN INDUSTRIAL INTEGRADA</span>
        <h1>Control y trazabilidad para cada etapa del proceso textil.</h1>
        <p>Cotización, recepción, laboratorio, producción, calidad, reproceso, inventario y despacho en una sola plataforma.</p>
        <div className="login-feature-row"><span>✓ Producción</span><span>✓ Calidad</span><span>✓ Trazabilidad</span></div>
      </div>
    </section>
    <section className="login-industrial-panel">
      <div className="login-box">
        <div className="login-brand">
          <div className="login-logo">NG</div>
          <div><b>NG Tintorería ERP</b><small>Corporate Industrial · v0.13.2-R2</small></div>
        </div>

        {mode==='login'&&<form onSubmit={signIn}>
          <div className="login-heading"><h2>Bienvenido</h2><p>Ingrese sus credenciales para acceder al sistema.</p></div>
          <label>Correo<input type="email" autoComplete="username" maxLength={160} value={email} onChange={e=>{setLocalError('');setEmail(emailText(e.target.value))}} placeholder="usuario@empresa.com"/></label>
          <label>Contraseña<input type="password" autoComplete="current-password" value={password} onChange={e=>{setLocalError('');setPassword(e.target.value)}} placeholder="••••••••••"/></label>
          {localError&&<div className="login-inline-error" role="alert">{localError}</div>}
          {message&&<div className="login-inline-success">{message}</div>}
          <button className="primary login-submit" disabled={busy} type="submit">{busy?'Ingresando…':'Ingresar'}</button>
          <button className="login-forgot" type="button" onClick={()=>switchMode('forgot')}>¿Olvidaste tu contraseña?</button>
          <p className="login-security-note">Las cuentas se bloquean temporalmente después de varios intentos fallidos.</p>
        </form>}

        {mode==='forgot'&&<form onSubmit={requestReset}>
          <div className="login-heading"><h2>Recuperar acceso</h2><p>Ingrese el correo asociado a su cuenta. Si está habilitada, recibirá un enlace temporal.</p></div>
          <label>Correo<input type="email" autoComplete="email" maxLength={160} value={email} onChange={e=>{setLocalError('');setMessage('');setEmail(emailText(e.target.value))}} placeholder="usuario@empresa.com"/></label>
          {localError&&<div className="login-inline-error" role="alert">{localError}</div>}
          {message&&<div className="login-inline-success">{message}</div>}
          <button className="primary login-submit" disabled={busy} type="submit">{busy?'Procesando…':'Enviar enlace de recuperación'}</button>
          <button className="login-forgot" type="button" onClick={()=>switchMode('login')}>← Volver al inicio de sesión</button>
        </form>}

        {mode==='reset'&&<form onSubmit={resetPassword}>
          <div className="login-heading"><h2>Crear nueva contraseña</h2><p>El enlace es temporal y solo puede utilizarse una vez.</p></div>
          <label>Nueva contraseña<input type="password" autoComplete="new-password" value={newPassword} onChange={e=>{setLocalError('');setNewPassword(e.target.value)}}/></label>
          <label>Confirmar contraseña<input type="password" autoComplete="new-password" value={confirmPassword} onChange={e=>{setLocalError('');setConfirmPassword(e.target.value)}}/></label>
          <small className="password-hint">10+ caracteres, mayúscula, minúscula, número y símbolo.</small>
          {localError&&<div className="login-inline-error" role="alert">{localError}</div>}
          <button className="primary login-submit" disabled={busy} type="submit">{busy?'Actualizando…':'Guardar nueva contraseña'}</button>
          <button className="login-forgot" type="button" onClick={()=>{window.history.replaceState({},'',window.location.pathname);switchMode('forgot')}}>Solicitar un enlace nuevo</button>
        </form>}
      </div>
      <div className="login-footer">NG Tintorería ERP · Acceso seguro a operación industrial</div>
    </section>
  </div>
}

function ForcePasswordChange({me,onDone}:{me:any,onDone:()=>void}){const [currentPassword,setCurrent]=useState(''),[newPassword,setNew]=useState(''),[confirmPassword,setConfirm]=useState(''),[err,setErr]=useState('');async function submit(e:any){e.preventDefault();if(newPassword!==confirmPassword){setErr('Las contraseñas nuevas no coinciden');return}try{await api('/auth/change-password',{method:'POST',body:JSON.stringify({currentPassword,newPassword})});alert('Contraseña actualizada. Por seguridad debe iniciar sesión nuevamente.');onDone()}catch(ex:any){setErr(ex.message)}}return <div className="login"><form onSubmit={submit}><div className="loginmark">NG</div><h1>Cambio de contraseña obligatorio</h1><p>{me.displayName} · Protección de acceso v0.13.2-R2</p>{err&&<div className="alert">{err}</div>}<label>Contraseña actual<input type="password" value={currentPassword} onChange={e=>setCurrent(e.target.value)}/></label><label>Nueva contraseña<input type="password" value={newPassword} onChange={e=>setNew(e.target.value)}/></label><label>Confirmar nueva contraseña<input type="password" value={confirmPassword} onChange={e=>setConfirm(e.target.value)}/></label><small>Mínimo 10 caracteres, con mayúscula, minúscula, número y símbolo.</small><button className="primary">Cambiar contraseña</button></form></div>}

function Status(){const [s,setS]=useState<any>(null);useEffect(()=>{let ok=true;const f=()=>api('/system/status').then(x=>ok&&setS(x)).catch(()=>ok&&setS({backend:'DOWN',database:'DOWN'}));f();const t=setInterval(f,20000);return()=>{ok=false;clearInterval(t)}},[]);return <div className="status"><span className={s?.backend==='UP'?'dot ok':'dot bad'}/><small>ERP {s?.backend||'...'}{s?.version?` · ${s.version}`:''}</small><span className={s?.database==='UP'?'dot ok':'dot bad'}/><small>BD {s?.database||'...'}</small></div>}
function Company({canWrite,onError}:any){
 const brand=useCompanyBrand();const [x,setX]=useState<any>(null),[logoBusy,setLogoBusy]=useState(false),[formError,setFormError]=useState('');
 useEffect(()=>{api('/company').then(setX).catch((e:any)=>onError(e.message))},[]);
 if(!x)return <div>Cargando…</div>;
 async function upload(file?:File){if(!file)return;try{setLogoBusy(true);const out=await uploadCompanyLogo(file);setX(out)}catch(e:any){onError(e.message)}finally{setLogoBusy(false)}}
 async function remove(){try{setLogoBusy(true);const out=await removeCompanyLogo();setX(out)}catch(e:any){onError(e.message)}finally{setLogoBusy(false)}}
 function validate(){if(!String(x.tradeName||'').trim())return'Ingrese el nombre comercial.';if(!String(x.legalName||'').trim())return'Ingrese la razón social.';if(!validDigits(x.ruc,11,11))return'El RUC de la empresa debe tener exactamente 11 dígitos.';if(x.phone&&!validDigits(x.phone,7,15))return'El teléfono debe contener entre 7 y 15 dígitos.';if(!validEmail(x.email))return'Ingrese un correo electrónico válido.';const igv=Number(x.igvRate);if(!Number.isFinite(igv)||igv<0||igv>100)return'El IGV debe estar entre 0 y 100%.';return''}
 async function saveCompany(){const msg=validate();if(msg){setFormError(msg);return}try{setFormError('');const out=await api('/company',{method:'PUT',body:JSON.stringify(x)});setX(out);invalidateCompanyBrand()}catch(e:any){setFormError(e.message||'No se pudo guardar la empresa.')}}
 return <div className="panel"><div className="panelhead"><div><h3>Empresa e identidad documental</h3><p>Estos datos y el logo se aplican automáticamente a PDFs, Excel y documentos imprimibles.</p></div>{canWrite&&<button className="primary" onClick={saveCompany}>Guardar datos</button>}</div>
 <div className="company-branding-card"><div className="company-logo-preview">{brand.logoObjectUrl?<img src={brand.logoObjectUrl} alt="Logo de la empresa"/>:<span>LOGO</span>}</div><div><b>Logo corporativo</b><p>PNG o JPG · máximo 2 MB. Se conserva en el almacenamiento persistente del ERP.</p>{x.logoOriginalName&&<small>Archivo actual: {x.logoOriginalName}</small>}<div className="actionbar company-logo-actions">{canWrite&&<label className="upload-button">{logoBusy?'Procesando…':'Subir / reemplazar logo'}<input type="file" accept="image/png,image/jpeg" disabled={logoBusy} onChange={e=>upload(e.target.files?.[0])}/></label>}{canWrite&&x.logoStorageName&&<button className="danger-link" disabled={logoBusy} onClick={remove}>Quitar logo</button>}</div></div></div>
 <div className="formgrid">
  <label>Nombre comercial *<input disabled={!canWrite} maxLength={180} value={x.tradeName??''} onChange={e=>{setFormError('');setX({...x,tradeName:e.target.value.slice(0,180)})}}/></label>
  <label>Razón social *<input disabled={!canWrite} maxLength={180} value={x.legalName??''} onChange={e=>{setFormError('');setX({...x,legalName:e.target.value.slice(0,180)})}}/></label>
  <label>RUC *<input disabled={!canWrite} inputMode="numeric" pattern="[0-9]*" maxLength={11} value={x.ruc??''} onChange={e=>{setFormError('');setX({...x,ruc:digitsOnly(e.target.value,11)})}}/></label>
  <label>Domicilio fiscal<input disabled={!canWrite} maxLength={250} value={x.fiscalAddress??''} onChange={e=>setX({...x,fiscalAddress:e.target.value.slice(0,250)})}/></label>
  <label>Teléfono<input disabled={!canWrite} inputMode="numeric" pattern="[0-9]*" maxLength={15} value={x.phone??''} onChange={e=>{setFormError('');setX({...x,phone:digitsOnly(e.target.value,15)})}}/></label>
  <label>Correo<input disabled={!canWrite} type="email" maxLength={160} value={x.email??''} onChange={e=>{setFormError('');setX({...x,email:emailText(e.target.value)})}}/></label>
  <label>Moneda base<select disabled={!canWrite} value={x.baseCurrency||'PEN'} onChange={e=>setX({...x,baseCurrency:e.target.value})}><option value="PEN">Soles (PEN)</option><option value="USD">Dólares (USD)</option></select></label>
  <label>IGV %<input disabled={!canWrite} type="number" min="0" max="100" step="0.01" value={x.igvRate??18} onChange={e=>{setFormError('');setX({...x,igvRate:e.target.value===''?'':Number(e.target.value)})}}/></label>
 </div>{formError&&<div className="form-alert" role="alert">{formError}</div>}</div>
}

const clientFields=[['documentNumber','RUC / Documento'],['name','Razón social / Nombre'],['contactName','Contacto'],['whatsapp','WhatsApp'],['email','Correo'],['address','Dirección'],['creditDays','Días de crédito']];
const supplierFields=[['ruc','RUC'],['name','Razón social'],['contactName','Contacto'],['email','Correo'],['phone','Teléfono'],['address','Dirección'],['paymentTerms','Condición de pago'],['bankReference','Referencia bancaria']];
function SimpleCrud({kind,title,canWrite,onError}:any){
 const [rows,setRows]=useState<any[]>([]),[edit,setEdit]=useState<any|null>(null),[formError,setFormError]=useState('');
 const fields=kind==='clients'?clientFields:supplierFields;
 const load=()=>api('/'+kind).then(setRows).catch((e:any)=>onError(e.message));useEffect(()=>{void load()},[kind]);
 function validate(){if(!edit)return'';if(kind==='clients'){if(!validDigits(edit.documentNumber,8,11))return'El RUC o documento debe tener entre 8 y 11 dígitos y contener solo números.';if(!String(edit.name||'').trim())return'Ingrese la razón social o nombre del cliente.';if(edit.contactName&&!validPerson(edit.contactName))return'El nombre del contacto solo puede contener letras, espacios, guiones, apóstrofes y puntos.';if(edit.whatsapp&&!validDigits(edit.whatsapp,9,15))return'El WhatsApp debe contener entre 9 y 15 dígitos.';if(!validEmail(edit.email))return'Ingrese un correo electrónico válido.';if(edit.creditDays!==''&&edit.creditDays!=null&&Number(edit.creditDays)<0)return'Los días de crédito no pueden ser negativos.'}else{if(!validDigits(edit.ruc,11,11))return'El RUC del proveedor debe tener exactamente 11 dígitos.';if(!String(edit.name||'').trim())return'Ingrese la razón social del proveedor.';if(edit.contactName&&!validPerson(edit.contactName))return'El nombre del contacto solo puede contener letras, espacios, guiones, apóstrofes y puntos.';if(!validEmail(edit.email))return'Ingrese un correo electrónico válido.';if(edit.phone&&!validDigits(edit.phone,7,15))return'El teléfono debe contener entre 7 y 15 dígitos.'}return''}
 async function save(){const validation=validate();if(validation){setFormError(validation);return}try{setFormError('');const method=edit.id?'PUT':'POST',url='/'+kind+(edit.id?'/'+edit.id:'');await api(url,{method,body:JSON.stringify({...edit,active:edit.active!==false})});setEdit(null);load()}catch(e:any){setFormError(e.message||'No se pudo guardar el registro.')}}
 function patch(key:string,raw:string){setFormError('');let value:any=raw;if(key==='creditDays')value=raw===''?'':Number(raw);if(key==='documentNumber')value=digitsOnly(raw,11);if(key==='ruc')value=digitsOnly(raw,11);if(key==='whatsapp')value=digitsOnly(raw,15);if(key==='phone')value=digitsOnly(raw,15);if(key==='email')value=emailText(raw);if(key==='contactName')value=personText(raw);setEdit({...edit,[key]:value})}
 return <div className="panel"><div className="panelhead"><div><h3>{title}</h3><p>{rows.length} registros centrales</p></div>{canWrite&&<button className="primary" onClick={()=>{setFormError('');setEdit({active:true,creditDays:kind==='clients'?'':undefined})}}>＋ Nuevo</button>}</div><div className="tablewrap"><table><thead><tr>{fields.slice(0,4).map((f:any)=><th key={f[0]}>{f[1]}</th>)}<th>Estado</th><th/></tr></thead><tbody>{rows.map(r=><tr key={r.id}>{fields.slice(0,4).map((f:any)=><td key={f[0]}>{String(r[f[0]]??'')}</td>)}<td>{r.active?'Activo':'Inactivo'}</td><td>{canWrite&&<button onClick={()=>{setFormError('');setEdit(r)}}>Editar</button>}</td></tr>)}</tbody></table></div>{edit&&<Modal title={(edit.id?'Editar ':'Nuevo ')+title.slice(0,-1)} onClose={()=>{setFormError('');setEdit(null)}}><div className="formgrid">{fields.map((f:any)=>{const key=f[0];const numeric=['documentNumber','ruc','whatsapp','phone'].includes(key);const email=key==='email';return <label key={key}>{f[1]}{((kind==='clients'&&['documentNumber','name'].includes(key))||(kind==='suppliers'&&['ruc','name'].includes(key)))&&<span className="required-mark">*</span>}<input type={email?'email':key==='creditDays'?'number':'text'} min={key==='creditDays'?0:undefined} inputMode={numeric?'numeric':undefined} pattern={numeric?'[0-9]*':undefined} maxLength={key==='ruc'?11:key==='documentNumber'?11:key==='whatsapp'||key==='phone'?15:email?160:250} value={edit[key]??''} onChange={e=>patch(key,e.target.value)}/></label>})}<label>Estado<select value={String(edit.active!==false)} onChange={e=>setEdit({...edit,active:e.target.value==='true'})}><option value="true">Activo</option><option value="false">Inactivo</option></select></label></div>{formError&&<div className="form-alert" role="alert">{formError}</div>}<div className="modal-actions"><button onClick={()=>{setFormError('');setEdit(null)}}>Cancelar</button><button className="primary" onClick={save}>Guardar</button></div></Modal>}</div>
}function Users({canWrite,canSecurityManage,onError}:any){
 const [rows,setRows]=useState<any[]>([]),[roles,setRoles]=useState<any[]>([]),[edit,setEdit]=useState<any|null>(null),[formError,setFormError]=useState('');
 const load=()=>Promise.all([api('/users'),api('/users/roles')]).then(([u,r])=>{setRows(u);setRoles(r)}).catch((e:any)=>onError(e.message));useEffect(()=>{load()},[]);
 function validate(){if(!String(edit?.displayName||'').trim())return'Ingrese el nombre del usuario.';if(!validPerson(edit?.displayName))return'El nombre del usuario solo puede contener letras, espacios, guiones, apóstrofes y puntos.';if(!edit?.id&&!validEmail(edit?.email))return'Ingrese un correo electrónico válido.';if(!edit?.id&&!String(edit?.email||'').trim())return'Ingrese el correo del usuario.';if(!edit?.id&&!String(edit?.password||''))return'Ingrese una contraseña temporal.';if(!(edit?.roles||[]).length)return'Seleccione al menos un rol.';return''}
 async function save(){const msg=validate();if(msg){setFormError(msg);return}try{setFormError('');if(edit.id)await api('/users/'+edit.id,{method:'PUT',body:JSON.stringify({displayName:edit.displayName,active:edit.active,roles:edit.roles,newPassword:edit.newPassword||undefined})});else await api('/users',{method:'POST',body:JSON.stringify({...edit,email:String(edit.email).trim().toLowerCase()})});setEdit(null);load()}catch(e:any){setFormError(e.message||'No se pudo guardar el usuario.')}}
 async function unlock(id:string){try{await api('/users/'+id+'/unlock',{method:'POST'});load()}catch(e:any){onError(e.message)}}
 return <div className="panel"><div className="panelhead"><div><h3>Usuarios y roles</h3><p>Permisos validados en backend, bloqueo por intentos fallidos y sesiones revocables.</p></div>{canWrite&&<button className="primary" onClick={()=>{setFormError('');setEdit({active:true,roles:['SALES'],password:''})}}>＋ Usuario</button>}</div><div className="tablewrap"><table><thead><tr><th>Usuario</th><th>Correo</th><th>Roles</th><th>Acceso</th><th>Último ingreso</th><th/></tr></thead><tbody>{rows.map(u=><tr key={u.id}><td>{u.displayName}</td><td>{u.email}</td><td>{u.roles.map((r:string)=>roleNames[r]||r).join(', ')}</td><td>{!u.active?'Inactivo':u.lockedUntil?<>Bloqueado<br/><small>hasta {new Date(u.lockedUntil).toLocaleString()}</small></>:'Activo'}{u.mustChangePassword&&<><br/><small>Cambio de clave pendiente</small></>}</td><td>{u.lastLoginAt?new Date(u.lastLoginAt).toLocaleString():'—'}</td><td>{canWrite&&<button onClick={()=>{setFormError('');setEdit({...u,newPassword:''})}}>Editar</button>} {canSecurityManage&&u.lockedUntil&&<button onClick={()=>unlock(u.id)}>Desbloquear</button>}</td></tr>)}</tbody></table></div>{edit&&<Modal title={edit.id?'Editar usuario':'Nuevo usuario'} onClose={()=>{setFormError('');setEdit(null)}}><div className="formgrid"><label>Nombre *<input maxLength={180} value={edit.displayName||''} onChange={e=>{setFormError('');setEdit({...edit,displayName:personText(e.target.value)})}}/></label><label>Correo *<input type="email" maxLength={160} disabled={!!edit.id} value={edit.email||''} onChange={e=>{setFormError('');setEdit({...edit,email:emailText(e.target.value)})}}/></label><label>{edit.id?'Nueva contraseña temporal (opcional)':'Contraseña inicial temporal *'}<input type="password" maxLength={128} value={edit.id?edit.newPassword||'':edit.password||''} onChange={e=>{setFormError('');setEdit({...edit,[edit.id?'newPassword':'password']:e.target.value})}}/><small>10+ caracteres, mayúscula, minúscula, número y símbolo.</small></label><label>Estado<select value={String(edit.active!==false)} onChange={e=>setEdit({...edit,active:e.target.value==='true'})}><option value="true">Activo</option><option value="false">Inactivo</option></select></label></div><div className="checks">{roles.map(r=><label key={r.code}><input type="checkbox" checked={(edit.roles||[]).includes(r.code)} onChange={e=>setEdit({...edit,roles:e.target.checked?[...(edit.roles||[]),r.code]:(edit.roles||[]).filter((x:string)=>x!==r.code)})}/>{r.name}</label>)}</div>{formError&&<div className="form-alert" role="alert">{formError}</div>}<div className="modal-actions"><button onClick={()=>{setFormError('');setEdit(null)}}>Cancelar</button><button className="primary" onClick={save}>Guardar</button></div></Modal>}</div>
}function Masters({canWrite,onError}:any){
 const [tab,setTab]=useState('fabrics'),[rows,setRows]=useState<any[]>([]),[edit,setEdit]=useState<any|null>(null),[formError,setFormError]=useState('');
 const meta=masterMeta[tab];const load=()=>api('/masters/'+tab).then(setRows).catch((e:any)=>onError(e.message));useEffect(()=>{void load()},[tab]);
 const numeric=new Set(['gsm','widthCm','surchargePct','basePrice','minimumLot','additionalPrice','minCapacityKg','maxCapacityKg','costPerHour']);
 function validate(){if(!String(edit?.code||'').trim())return'Ingrese el código.';if(!String(edit?.name||'').trim())return'Ingrese el nombre.';for(const k of numeric){if(edit?.[k]!==''&&edit?.[k]!=null&&Number(edit[k])<0)return meta.fields.find((x:any)=>x[0]===k)?.[1]+' no puede ser negativo.'}if(edit?.surchargePct!==''&&edit?.surchargePct!=null&&Number(edit.surchargePct)>100)return'El recargo debe estar entre 0 y 100%.';if(tab==='machines'&&edit?.minCapacityKg!==''&&edit?.maxCapacityKg!==''&&Number(edit.minCapacityKg)>Number(edit.maxCapacityKg))return'La capacidad mínima no puede ser mayor que la capacidad máxima.';return''}
 async function save(){const msg=validate();if(msg){setFormError(msg);return}try{setFormError('');await api('/masters/'+tab+(edit.id?'/'+edit.id:''),{method:edit.id?'PUT':'POST',body:JSON.stringify({...edit,active:edit.active!==false})});setEdit(null);load()}catch(e:any){setFormError(e.message||'No se pudo guardar el maestro.')}}
 function patch(key:string,raw:string){setFormError('');let value:any=raw;if(key==='code')value=codeText(raw,40);else if(numeric.has(key))value=raw===''?'':Number(raw);setEdit({...edit,[key]:value})}
 return <div className="panel"><div className="tabs">{Object.keys(masterMeta).map(k=><button className={tab===k?'active':''} onClick={()=>{setTab(k);setFormError('');setEdit(null)}} key={k}>{masterMeta[k].title}</button>)}</div><div className="panelhead"><div><h3>{meta.title}</h3><p>Maestro técnico central compartido por todas las PC.</p></div>{canWrite&&<button className="primary" onClick={()=>{setFormError('');setEdit({active:true})}}>＋ Nuevo</button>}</div><div className="tablewrap"><table><thead><tr>{meta.fields.slice(0,4).map((f:any)=><th key={f[0]}>{f[1]}</th>)}<th>Estado</th><th/></tr></thead><tbody>{rows.map(r=><tr key={r.id}>{meta.fields.slice(0,4).map((f:any)=><td key={f[0]}>{String(r[f[0]]??'')}</td>)}<td>{r.active?'Activo':'Inactivo'}</td><td>{canWrite&&<button onClick={()=>{setFormError('');setEdit(r)}}>Editar</button>}</td></tr>)}</tbody></table></div>{edit&&<Modal title={(edit.id?'Editar ':'Nuevo ')+meta.title} onClose={()=>{setFormError('');setEdit(null)}}><div className="formgrid">{meta.fields.map((f:any)=>{const key=f[0];const isNum=numeric.has(key);return <label key={key}>{f[1]}{['code','name'].includes(key)&&<span className="required-mark">*</span>}<input type={isNum?'number':'text'} min={isNum?0:undefined} max={key==='surchargePct'?100:undefined} step={isNum?'0.001':undefined} maxLength={isNum?undefined:180} value={edit[key]??''} onChange={e=>patch(key,e.target.value)}/></label>})}<label>Estado<select value={String(edit.active!==false)} onChange={e=>setEdit({...edit,active:e.target.value==='true'})}><option value="true">Activo</option><option value="false">Inactivo</option></select></label></div>{formError&&<div className="form-alert" role="alert">{formError}</div>}<div className="modal-actions"><button onClick={()=>{setFormError('');setEdit(null)}}>Cancelar</button><button className="primary" onClick={save}>Guardar</button></div></Modal>}</div>
}function Formulas({canWrite,canRelease,onError}:any){
 const [rows,setRows]=useState<any[]>([]),[edit,setEdit]=useState<any|null>(null),[masters,setMasters]=useState<any>({}),[formError,setFormError]=useState('');
 const load=()=>api('/formulas').then(setRows).catch((e:any)=>onError(e.message));useEffect(()=>{load();Promise.all(['fabrics','colors','processes','finishes'].map(k=>api('/masters/'+k))).then(([f,c,p,a])=>setMasters({fabrics:f,colors:c,processes:p,finishes:a}))},[]);
 function validate(){if(!String(edit?.code||'').trim())return'Ingrese el código de la fórmula.';if(!String(edit?.name||'').trim())return'Ingrese el nombre de la fórmula.';if(!edit?.fabricId||!edit?.colorId||!edit?.processId)return'Seleccione tela, color y proceso.';if(!(Number(edit?.bathRatio)>0))return'La relación de baño debe ser mayor que cero.';if(edit?.temperatureC!==''&&edit?.temperatureC!=null&&(Number(edit.temperatureC)<0||Number(edit.temperatureC)>200))return'La temperatura debe estar entre 0 y 200 °C.';if(!(Number(edit?.timeMinutes)>0))return'El tiempo debe ser mayor que cero.';if(edit?.ph!==''&&edit?.ph!=null&&(Number(edit.ph)<0||Number(edit.ph)>14))return'El pH debe estar entre 0 y 14.';const lines=String(edit?.components||'').split('\n').filter((x:string)=>x.trim());if(!lines.length)return'Ingrese al menos un componente.';for(let i=0;i<lines.length;i++){const p=lines[i].split('|').map((x:string)=>x.trim());if(p.length<3||!p[0]||!(Number(p[1])>0)||!p[2])return'Componente '+(i+1)+' inválido. Use: Producto | dosificación positiva | unidad.'}return''}
 async function save(){const msg=validate();if(msg){setFormError(msg);return}try{setFormError('');const comps=(edit.components||'').split('\n').filter((x:string)=>x.trim()).map((line:string,i:number)=>{const [materialName,dosage,dosageUnit]=line.split('|').map((x:string)=>x.trim());return{materialName,dosage:Number(dosage),dosageUnit,sequenceOrder:i+1}});const body={...edit,components:comps};delete body.id;delete body.latest;if(edit.id)await api('/formulas/'+edit.id+'/versions',{method:'POST',body:JSON.stringify(body)});else await api('/formulas',{method:'POST',body:JSON.stringify(body)});setEdit(null);load()}catch(e:any){setFormError(e.message||'No se pudo guardar la fórmula.')}}
 async function release(v:any){try{await api('/formulas/versions/'+v.latest.id+'/release',{method:'POST'});load()}catch(e:any){onError(e.message)}}
 return <div className="panel"><div className="panelhead"><div><h3>Biblioteca de fórmulas</h3><p>Versionado real en PostgreSQL. Una versión liberada no se sobreescribe.</p></div>{canWrite&&<button className="primary" onClick={()=>{setFormError('');setEdit({bathRatio:8,temperatureC:60,timeMinutes:60,ph:7,components:'Colorante Negro | 3.2 | % OWF\nSal | 60 | g/L'})}}>＋ Fórmula</button>}</div><div className="tablewrap"><table><thead><tr><th>Código</th><th>Nombre</th><th>Versión</th><th>Estado</th><th>Parámetros</th><th/></tr></thead><tbody>{rows.map((r:any)=><tr key={r.formula.id}><td>{r.formula.code}</td><td>{r.formula.name}</td><td>V{String(r.latest?.versionNo||0).padStart(2,'0')}</td><td>{r.latest?.status}</td><td>RB 1:{r.latest?.bathRatio||'-'} · {r.latest?.temperatureC||'-'} °C</td><td>{canWrite&&<button onClick={()=>{setFormError('');setEdit({...r.formula,...r.latest,id:r.formula.id,components:(r.latest?.components||[]).map((x:any)=>`${x.materialName} | ${x.dosage} | ${x.dosageUnit}`).join('\n')})}}>Nueva versión</button>} {canRelease&&r.latest?.status!=='RELEASED'&&<button onClick={()=>release(r)}>Liberar</button>}</td></tr>)}</tbody></table></div>{edit&&<Modal title={edit.id?'Nueva versión de fórmula':'Nueva fórmula'} onClose={()=>{setFormError('');setEdit(null)}}><div className="formgrid"><label>Código *<input disabled={!!edit.id} maxLength={40} value={edit.code||''} onChange={e=>{setFormError('');setEdit({...edit,code:codeText(e.target.value,40)})}}/></label><label>Nombre *<input maxLength={180} value={edit.name||''} onChange={e=>{setFormError('');setEdit({...edit,name:e.target.value.slice(0,180)})}}/></label><Sel label="Tela" value={edit.fabricId} rows={masters.fabrics} onChange={(v:any)=>setEdit({...edit,fabricId:v})}/><Sel label="Color" value={edit.colorId} rows={masters.colors} onChange={(v:any)=>setEdit({...edit,colorId:v})}/><Sel label="Proceso" value={edit.processId} rows={masters.processes} onChange={(v:any)=>setEdit({...edit,processId:v})}/><Sel label="Acabado" value={edit.finishId} rows={masters.finishes} allowEmpty onChange={(v:any)=>setEdit({...edit,finishId:v||null})}/><label>Relación de baño 1: *<input type="number" min="0.001" step="0.001" value={edit.bathRatio??''} onChange={e=>{setFormError('');setEdit({...edit,bathRatio:e.target.value===''?'':Number(e.target.value)})}}/></label><label>Temperatura °C<input type="number" min="0" max="200" step="0.1" value={edit.temperatureC??''} onChange={e=>{setFormError('');setEdit({...edit,temperatureC:e.target.value===''?'':Number(e.target.value)})}}/></label><label>Tiempo min *<input type="number" min="1" step="1" value={edit.timeMinutes??''} onChange={e=>{setFormError('');setEdit({...edit,timeMinutes:e.target.value===''?'':Number(e.target.value)})}}/></label><label>pH<input type="number" min="0" max="14" step="0.01" value={edit.ph??''} onChange={e=>{setFormError('');setEdit({...edit,ph:e.target.value===''?'':Number(e.target.value)})}}/></label></div><label>Curva / secuencia<textarea maxLength={4000} value={edit.curveText||''} onChange={e=>setEdit({...edit,curveText:e.target.value.slice(0,4000)})}/></label><label>Componentes — una línea: Producto | dosificación | unidad<textarea rows={6} maxLength={6000} value={edit.components||''} onChange={e=>{setFormError('');setEdit({...edit,components:e.target.value.slice(0,6000)})}}/></label>{formError&&<div className="form-alert" role="alert">{formError}</div>}<div className="modal-actions"><button onClick={()=>{setFormError('');setEdit(null)}}>Cancelar</button><button className="primary" onClick={save}>Guardar versión</button></div></Modal>}</div>
}

function Sel({label,value,rows=[],onChange,allowEmpty}:any){return <label>{label}<select value={value||''} onChange={e=>onChange(e.target.value)}>{allowEmpty&&<option value="">— Sin especificar —</option>}<option value="" disabled={!allowEmpty}>Seleccione…</option>{rows.map((x:any)=><option key={x.id} value={x.id}>{x.code} · {x.name}</option>)}</select></label>}

function Pricing({canWrite,onError}:any){
 const [rows,setRows]=useState<any[]>([]),[edit,setEdit]=useState<any|null>(null),[clients,setClients]=useState<any[]>([]),[masters,setMasters]=useState<any>({}),[formError,setFormError]=useState('');
 const load=()=>api('/price-lists').then(setRows).catch((e:any)=>onError(e.message));useEffect(()=>{load();api('/clients').then(setClients);Promise.all(['fabrics','colors','processes','finishes'].map(k=>api('/masters/'+k))).then(([f,c,p,a])=>setMasters({fabrics:f,colors:c,processes:p,finishes:a}))},[]);
 function validate(){if(!String(edit?.code||'').trim())return'Ingrese el código de la lista.';if(!String(edit?.name||'').trim())return'Ingrese el nombre de la lista.';if(!edit?.validFrom)return'Ingrese la fecha de inicio de vigencia.';if(edit?.validTo&&edit.validTo<edit.validFrom)return'La fecha Hasta no puede ser anterior a Desde.';if(edit?.unitPrice===''||edit?.unitPrice==null||Number(edit.unitPrice)<0)return'Ingrese un precio unitario válido, mayor o igual que cero.';if(!String(edit?.unit||'').trim())return'Ingrese la unidad de cobro.';return''}
 async function save(){const msg=validate();if(msg){setFormError(msg);return}try{setFormError('');const rule={fabricId:edit.fabricId||null,colorId:edit.colorId||null,processId:edit.processId||null,finishId:edit.finishId||null,unit:edit.unit||'kg',minQty:edit.minQty?Number(edit.minQty):null,maxQty:edit.maxQty?Number(edit.maxQty):null,unitPrice:Number(edit.unitPrice),surchargePct:Number(edit.surchargePct||0),discountPct:Number(edit.discountPct||0),active:true};const header={code:edit.code,name:edit.name,clientId:edit.clientId||null,currency:edit.currency||'PEN',validFrom:edit.validFrom,validTo:edit.validTo||null,priority:Number(edit.priority||100),active:true};await api('/price-lists',{method:'POST',body:JSON.stringify({header,rules:[rule]})});setEdit(null);load()}catch(e:any){setFormError(e.message||'No se pudo guardar la lista de precios.')}}
 return <div className="panel"><div className="panelhead"><div><h3>Listas de precios</h3><p>Tarifa vigente separada del precio histórico.</p></div>{canWrite&&<button className="primary" onClick={()=>{setFormError('');setEdit({currency:'PEN',validFrom:new Date().toISOString().slice(0,10),priority:100,unit:'kg',unitPrice:''})}}>＋ Lista</button>}</div><div className="tablewrap"><table><thead><tr><th>Código</th><th>Nombre</th><th>Moneda</th><th>Vigencia</th><th>Reglas</th></tr></thead><tbody>{rows.map((r:any)=><tr key={r.header.id}><td>{r.header.code}</td><td>{r.header.name}</td><td>{r.header.currency}</td><td>{r.header.validFrom} → {r.header.validTo||'abierta'}</td><td>{r.rules.length}</td></tr>)}</tbody></table></div>{edit&&<Modal title="Nueva lista de precios" onClose={()=>{setFormError('');setEdit(null)}}><div className="formgrid"><label>Código *<input maxLength={40} value={edit.code||''} onChange={e=>{setFormError('');setEdit({...edit,code:codeText(e.target.value,40)})}}/></label><label>Nombre *<input maxLength={180} value={edit.name||''} onChange={e=>{setFormError('');setEdit({...edit,name:e.target.value.slice(0,180)})}}/></label><label>Cliente<select value={edit.clientId||''} onChange={e=>setEdit({...edit,clientId:e.target.value})}><option value="">General</option>{clients.map(c=><option key={c.id} value={c.id}>{c.name}</option>)}</select></label><label>Moneda<select value={edit.currency} onChange={e=>setEdit({...edit,currency:e.target.value})}><option>PEN</option><option>USD</option></select></label><label>Desde *<input type="date" value={edit.validFrom||''} onChange={e=>{setFormError('');setEdit({...edit,validFrom:e.target.value})}}/></label><label>Hasta<input type="date" min={edit.validFrom||undefined} value={edit.validTo||''} onChange={e=>{setFormError('');setEdit({...edit,validTo:e.target.value})}}/></label><Sel label="Tela" value={edit.fabricId} rows={masters.fabrics} allowEmpty onChange={(v:any)=>setEdit({...edit,fabricId:v})}/><Sel label="Color" value={edit.colorId} rows={masters.colors} allowEmpty onChange={(v:any)=>setEdit({...edit,colorId:v})}/><Sel label="Proceso" value={edit.processId} rows={masters.processes} allowEmpty onChange={(v:any)=>setEdit({...edit,processId:v})}/><Sel label="Acabado" value={edit.finishId} rows={masters.finishes} allowEmpty onChange={(v:any)=>setEdit({...edit,finishId:v})}/><label>Precio unitario *<input type="number" min="0" step="0.0001" value={edit.unitPrice??''} onChange={e=>{setFormError('');setEdit({...edit,unitPrice:e.target.value===''?'':Number(e.target.value)})}}/></label><label>Unidad<input maxLength={20} value={edit.unit||'kg'} onChange={e=>setEdit({...edit,unit:codeText(e.target.value,20).toLowerCase()})}/></label></div>{formError&&<div className="form-alert" role="alert">{formError}</div>}<div className="modal-actions"><button onClick={()=>{setFormError('');setEdit(null)}}>Cancelar</button><button className="primary" onClick={save}>Guardar lista</button></div></Modal>}</div>
}

function Audit({onError}:any){const [rows,setRows]=useState<any[]>([]);useEffect(()=>{api('/audit?limit=300').then(setRows).catch((e:any)=>onError(e.message))},[]);return <div className="panel"><div className="panelhead"><div><h3>Auditoría</h3><p>Registro central de acciones críticas, accesos, IP y resultado.</p></div></div><div className="tablewrap"><table><thead><tr><th>Fecha</th><th>Usuario</th><th>Módulo</th><th>Acción</th><th>Resultado</th><th>IP</th><th>Ruta</th><th>Detalle</th></tr></thead><tbody>{rows.map(r=><tr key={r.id}><td>{new Date(r.createdAt).toLocaleString()}</td><td>{r.actor}</td><td>{r.module}</td><td>{r.action}</td><td>{r.success===false?'Fallo':'OK'}</td><td>{r.ipAddress||'—'}</td><td><small>{r.httpMethod||''} {r.requestPath||''}</small></td><td>{r.detail}</td></tr>)}</tbody></table></div></div>}
function Modal({title,onClose,children}:any){return <div className="modalback" onMouseDown={e=>{if(e.target===e.currentTarget)onClose()}}><div className="modal"><div className="panelhead"><h3>{title}</h3><button onClick={onClose}>✕</button></div>{children}</div></div>}

createRoot(document.getElementById('root')!).render(<App/>);

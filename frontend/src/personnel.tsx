import React,{useEffect,useMemo,useState} from 'react';
import './personnel.css';

type Row=Record<string,any>;
type Props={canWrite:boolean;canAttendance:boolean;canIncidents:boolean;canReview:boolean;onError:(message:string)=>void};
type Tab='employees'|'positions'|'shifts'|'contracts'|'attendance'|'incidents';
const today=()=>new Date().toLocaleDateString('en-CA',{timeZone:'America/Lima'});
const shiftInit=()=>({code:'',name:'',startTime:'08:00',endTime:'17:00',breakMinutes:60});
const personInit=()=>({documentType:'DNI',documentNumber:'',firstNames:'',lastNames:'',positionId:'',hireDate:today(),contactEmail:'',emergencyContact:'',notes:''});
const contractInit=()=>({employeeId:'',startDate:today(),endDate:'',contractType:'INDEFINITE',shiftId:'',notes:''});
const attendInit=()=>({employeeId:'',date:today(),shiftId:'',status:'PRESENT',checkIn:'08:00',checkOut:'',notes:''});
const incidentInit=()=>({employeeId:'',date:today(),type:'LATE',minutes:'',description:''});
const types:Record<string,string>={INDEFINITE:'Indefinido',FIXED_TERM:'Plazo determinado',PART_TIME:'Tiempo parcial',OTHER:'Otro'};
const status:Record<string,string>={PRESENT:'Presente',ABSENT:'Falta',LEAVE:'Permiso',REST:'Descanso',
 LATE:'Tardanza',ABSENCE:'Ausencia',PERMISSION:'Permiso',VACATION:'Vacaciones',OVERTIME:'Horas adicionales',
 REPORTED:'Pendiente',APPROVED:'Aprobada',REJECTED:'Rechazada',ACTIVE:'Activo',INACTIVE:'Inactivo',CLOSED:'Cerrado'};
const text=(r:Row)=>[r.employee_number,r.first_names,r.last_names].filter(Boolean).join(' · ');

async function api(path:string,options:RequestInit={}):Promise<any>{
 const t=localStorage.getItem('ngerp_token');
 const headers:Record<string,string>={'Content-Type':'application/json'};
 if(t)headers.Authorization='Bearer '+t;
 const r=await fetch('/api/hr'+path,{...options,headers});
 const raw=await r.text();let body:any=null;
 try{body=raw?JSON.parse(raw):null}catch{body=raw}
 if(!r.ok)throw new Error(body?.message||body?.error||raw||'Error de gestión de personal');
 return body;
}

export function PersonnelCenter({canWrite,canAttendance,canIncidents,canReview,onError}:Props){
 const [tab,setTab]=useState<Tab>('employees');
 const [positions,setPositions]=useState<Row[]>([]),[employees,setEmployees]=useState<Row[]>([]),[shifts,setShifts]=useState<Row[]>([]),
       [contracts,setContracts]=useState<Row[]>([]),[attendance,setAttendance]=useState<Row[]>([]),[incidents,setIncidents]=useState<Row[]>([]);
 const [query,setQuery]=useState(''),[busy,setBusy]=useState(false),[message,setMessage]=useState('');
 const [position,setPosition]=useState({code:'',name:'',area:''});
 const [person,setPerson]=useState(personInit),[shift,setShift]=useState(shiftInit),[contract,setContract]=useState(contractInit);
 const [mark,setMark]=useState(attendInit),[incident,setIncident]=useState(incidentInit);
 const [period,setPeriod]=useState({from:today(),to:today()});
 const [reviewId,setReviewId]=useState<string|null>(null),[review,setReview]=useState({decision:'APPROVED',note:''});
 const refresh=async()=>{
   const [p,e,s,c,a,i]=await Promise.all([
    api('/positions'),api('/employees'),api('/shifts'),api('/contracts'),
    api('/attendance?from='+period.from+'&to='+period.to),
    api('/incidents?from='+period.from+'&to='+period.to)
   ]);
   setPositions(p);setEmployees(e);setShifts(s);setContracts(c);setAttendance(a);setIncidents(i);
 };
 useEffect(()=>{refresh().catch((e:Error)=>onError(e.message))},[period.from,period.to]);
 const activeEmployees=useMemo(()=>employees.filter(x=>x.status==='ACTIVE'),[employees]);
 const activePositions=positions.filter(x=>x.active),activeShifts=shifts.filter(x=>x.active);
 const filtered=employees.filter(x=>text(x).toLocaleLowerCase('es').includes(query.trim().toLocaleLowerCase('es'))
                                      ||String(x.document_number||'').includes(query.trim()));
 const save=async(path:string,body:Record<string,unknown>|undefined,done:string,clear?:()=>void)=>{
  if(busy)return;
  try{
   setBusy(true);setMessage('');
   await api(path,{method:'POST',...(body?{body:JSON.stringify(body)}:{})});
   clear?.();await refresh();setMessage(done);
  }catch(err:any){setMessage('Error: '+(err.message||'Operación no registrada'))}
  finally{setBusy(false)}
 };
 const addPerson=(e:React.FormEvent)=>{e.preventDefault();void save('/employees',{
  ...person,positionId:person.positionId,contactEmail:person.contactEmail||null,
  emergencyContact:person.emergencyContact||null,notes:person.notes||null
 },'Trabajador registrado en el control de personal.',()=>setPerson(personInit()))};
 const addContract=(e:React.FormEvent)=>{e.preventDefault();void save('/contracts',{
  ...contract,endDate:contract.endDate||null,shiftId:contract.shiftId||null,notes:contract.notes||null
 },'Contrato administrativo registrado. No se generó planilla.',()=>setContract(contractInit()))};
 const addAttendance=(e:React.FormEvent)=>{e.preventDefault();void save('/attendance',{
  ...mark,shiftId:mark.shiftId||null,checkIn:mark.status==='PRESENT'?mark.checkIn:null,
  checkOut:mark.status==='PRESENT'?(mark.checkOut||null):null,notes:mark.notes||null
 },'Asistencia registrada. Sin cálculo de remuneraciones.',()=>setMark(attendInit()))};
 const addIncident=(e:React.FormEvent)=>{e.preventDefault();void save('/incidents',{
  ...incident,minutes:incident.minutes===''?null:Number(incident.minutes)
 },'Incidencia registrada para revisión.',()=>setIncident(incidentInit()))};
 const tabNames:readonly {id:Tab;label:string}[]=[
  {id:'employees',label:'Trabajadores'},{id:'positions',label:'Cargos'},
  {id:'shifts',label:'Turnos'},{id:'contracts',label:'Contratos'},
  {id:'attendance',label:'Asistencia'},{id:'incidents',label:'Incidencias'}
 ];
 return <div className="personnel-page">
  <div className="personnel-top">
   <div><h2>Gestión de Personal</h2>
    <p>Trabajadores, contratos, horarios, asistencia e incidencias de la empresa instalada.</p>
   </div>
   <span className="personnel-tag">Sin cálculo de planillas</span>
  </div>
  <div className="personnel-warning"><strong>Información laboral de acceso restringido.</strong>
   Este módulo no calcula sueldos, beneficios, descuentos, aportes ni obligaciones fiscales.
   La instalación continúa siendo de una sola empresa y debe habilitarse después de la validación del piloto.</div>
  {message&&<div className={message.startsWith('Error:')?'personnel-message error':'personnel-message'} role="status">{message}</div>}
  <div className="personnel-summary">
   <div><small>Trabajadores activos</small><strong>{activeEmployees.length}</strong></div>
   <div><small>Contratos vigentes</small><strong>{contracts.filter(x=>x.status==='ACTIVE').length}</strong></div>
   <div><small>Turnos configurados</small><strong>{activeShifts.length}</strong></div>
   <div><small>Incidencias pendientes (rango)</small><strong>{incidents.filter(x=>x.status==='REPORTED').length}</strong></div>
  </div>
  <div className="personnel-tabs" role="tablist" aria-label="Gestión de Personal">
   {tabNames.map(x=><button key={x.id} role="tab" aria-selected={tab===x.id}
    type="button" onClick={()=>{setTab(x.id);setMessage('')}}>{x.label}</button>)}
  </div>

  {tab==='positions'&&<section className="personnel-panel">
   <h3>Catálogo de cargos y áreas</h3>
   {canWrite&&<form className="personnel-form" onSubmit={e=>{e.preventDefault();void save('/positions',position,'Cargo registrado.',()=>setPosition({code:'',name:'',area:''}))}}>
    <label>Código *<input required value={position.code} maxLength={30} onChange={e=>setPosition({...position,code:e.target.value})}/></label>
    <label>Cargo *<input required value={position.name} maxLength={120} onChange={e=>setPosition({...position,name:e.target.value})}/></label>
    <label>Área *<input required value={position.area} maxLength={90} onChange={e=>setPosition({...position,area:e.target.value})}/></label>
    <button type="submit" className="primary" disabled={busy||position.code.trim().length<2||position.name.trim().length<3||position.area.trim().length<2}>Registrar cargo</button>
   </form>}
   <div className="tablewrap"><table><thead><tr><th>Código</th><th>Nombre</th><th>Área</th><th>Estado</th></tr></thead><tbody>
    {positions.map(x=><tr key={x.id}><td>{x.code}</td><td>{x.name}</td><td>{x.area}</td><td>{x.active?'Activo':'Inactivo'}</td></tr>)}
   </tbody></table></div>
   {!positions.length&&<p>Aún no hay cargos registrados.</p>}
  </section>}

  {tab==='employees'&&<section className="personnel-panel">
   <h3>Fichas de trabajadores</h3>
   {canWrite&&<form className="personnel-form" onSubmit={addPerson}>
     <label>Tipo de documento *<select value={person.documentType} onChange={e=>setPerson({...person,documentType:e.target.value})}>
       <option value="DNI">DNI</option><option value="CE">Carné de extranjería</option>
       <option value="PASSPORT">Pasaporte</option><option value="OTHER">Otro</option>
     </select></label>
     <label>Número de documento *<input required maxLength={30} value={person.documentNumber}
       onChange={e=>setPerson({...person,documentNumber:e.target.value})}/></label>
     <label>Nombres *<input required maxLength={120} value={person.firstNames} onChange={e=>setPerson({...person,firstNames:e.target.value})}/></label>
     <label>Apellidos *<input required maxLength={120} value={person.lastNames} onChange={e=>setPerson({...person,lastNames:e.target.value})}/></label>
     <label>Cargo *<select required value={person.positionId} onChange={e=>setPerson({...person,positionId:e.target.value})}>
       <option value="">Seleccione cargo…</option>{activePositions.map(x=><option key={x.id} value={x.id}>{x.name} · {x.area}</option>)}
     </select></label>
     <label>Fecha de ingreso *<input type="date" required value={person.hireDate} onChange={e=>setPerson({...person,hireDate:e.target.value})}/></label>
     <label>Correo de contacto<input type="email" value={person.contactEmail} maxLength={160} onChange={e=>setPerson({...person,contactEmail:e.target.value})}/></label>
     <label>Contacto de emergencia<input value={person.emergencyContact} maxLength={160} onChange={e=>setPerson({...person,emergencyContact:e.target.value})}/></label>
     <label className="personnel-wide">Observaciones<input value={person.notes} maxLength={500} onChange={e=>setPerson({...person,notes:e.target.value})}/></label>
     <button type="submit" className="primary" disabled={busy||!person.positionId||person.firstNames.trim().length<2||person.lastNames.trim().length<2}>Registrar trabajador</button>
   </form>}
   {!activePositions.length&&canWrite&&<p>Primero registre un cargo en la pestaña Cargos.</p>}
   <label className="personnel-search">Buscar trabajador<input type="search" placeholder="Nombre, apellido, código o documento"
    value={query} onChange={e=>setQuery(e.target.value)}/></label>
   <div className="tablewrap"><table><thead><tr><th>Código</th><th>Trabajador</th><th>Documento</th><th>Cargo</th><th>Ingreso</th><th>Estado</th><th/></tr></thead><tbody>
    {filtered.map(x=><tr key={x.id}>
      <td>{x.employee_number}</td><td>{x.first_names} {x.last_names}</td>
      <td>{x.document_type} · {x.document_number}</td><td>{x.position_name}</td>
      <td>{x.hire_date}</td><td>{status[x.status]||x.status}</td>
      <td>{canWrite&&x.status==='ACTIVE'&&<button type="button" disabled={busy}
        onClick={()=>{if(window.confirm('Desactivar la ficha de '+x.employee_number+'? Debe cerrar primero sus contratos activos.'))void save('/employees/'+x.id+'/deactivate',undefined,'Trabajador desactivado.')}}
      >Desactivar</button>}</td>
    </tr>)}
   </tbody></table></div>
   {!filtered.length&&<p>No se encontraron trabajadores.</p>}
  </section>}

  {tab==='shifts'&&<section className="personnel-panel">
   <h3>Turnos y horarios</h3>
   {canWrite&&<form className="personnel-form" onSubmit={e=>{e.preventDefault();void save('/shifts',shift,'Turno registrado.',()=>setShift(shiftInit()))}}>
    <label>Código *<input required maxLength={30} value={shift.code} onChange={e=>setShift({...shift,code:e.target.value})}/></label>
    <label>Nombre *<input required maxLength={120} value={shift.name} onChange={e=>setShift({...shift,name:e.target.value})}/></label>
    <label>Inicio *<input type="time" required value={shift.startTime} onChange={e=>setShift({...shift,startTime:e.target.value})}/></label>
    <label>Fin *<input type="time" required value={shift.endTime} onChange={e=>setShift({...shift,endTime:e.target.value})}/></label>
    <label>Descanso en minutos<input type="number" min={0} max={240} value={shift.breakMinutes} onChange={e=>setShift({...shift,breakMinutes:Number(e.target.value)})}/></label>
    <button className="primary" type="submit" disabled={busy||shift.startTime===shift.endTime||shift.code.trim().length<2}>Registrar turno</button>
   </form>}
   <div className="tablewrap"><table><thead><tr><th>Código</th><th>Nombre</th><th>Inicio</th><th>Fin</th><th>Descanso</th></tr></thead><tbody>
    {shifts.map(x=><tr key={x.id}><td>{x.code}</td><td>{x.name}</td><td>{x.start_time}</td><td>{x.end_time}</td><td>{x.break_minutes} min</td></tr>)}
   </tbody></table></div>
  </section>}

  {tab==='contracts'&&<section className="personnel-panel">
   <h3>Contratos y asignación de turnos</h3>
   {canWrite&&<form className="personnel-form" onSubmit={addContract}>
     <label>Trabajador *<select required value={contract.employeeId} onChange={e=>setContract({...contract,employeeId:e.target.value})}>
      <option value="">Seleccione…</option>{activeEmployees.map(x=><option key={x.id} value={x.id}>{text(x)}</option>)}
     </select></label>
     <label>Tipo de contrato *<select value={contract.contractType} onChange={e=>setContract({...contract,contractType:e.target.value})}>
       {Object.entries(types).map(([k,v])=><option key={k} value={k}>{v}</option>)}
     </select></label>
     <label>Inicio *<input type="date" required value={contract.startDate} onChange={e=>setContract({...contract,startDate:e.target.value})}/></label>
     <label>Fin previsto<input type="date" min={contract.startDate} value={contract.endDate} onChange={e=>setContract({...contract,endDate:e.target.value})}/></label>
     <label>Turno habitual<select value={contract.shiftId} onChange={e=>setContract({...contract,shiftId:e.target.value})}>
       <option value="">Sin asignar</option>{activeShifts.map(x=><option key={x.id} value={x.id}>{x.name}</option>)}
     </select></label>
     <label className="personnel-wide">Observaciones<input value={contract.notes} maxLength={500} onChange={e=>setContract({...contract,notes:e.target.value})}/></label>
     <button type="submit" className="primary" disabled={busy||!contract.employeeId}>Registrar contrato</button>
   </form>}
   <div className="tablewrap"><table><thead><tr><th>Contrato</th><th>Trabajador</th><th>Tipo</th><th>Desde</th><th>Hasta</th><th>Turno</th><th>Estado</th><th/></tr></thead><tbody>
    {contracts.map(x=><tr key={x.id}><td>{x.contract_number}</td><td>{x.first_names} {x.last_names}</td>
     <td>{types[x.contract_type]||x.contract_type}</td><td>{x.start_date}</td><td>{x.end_date||'Sin fecha'}</td>
     <td>{x.shift_name||'—'}</td><td>{status[x.status]||x.status}</td>
     <td>{canWrite&&x.status==='ACTIVE'&&<button type="button" disabled={busy} onClick={()=>{if(window.confirm('Cerrar el contrato '+x.contract_number+'?'))void save('/contracts/'+x.id+'/close',undefined,'Contrato cerrado.')}}>Cerrar contrato</button>}</td></tr>)}
   </tbody></table></div>
  </section>}

  {(tab==='attendance'||tab==='incidents')&&<div className="personnel-date-filter">
   <label>Desde<input type="date" value={period.from} max={period.to} onChange={e=>setPeriod(x=>({...x,from:e.target.value}))}/></label>
   <label>Hasta<input type="date" value={period.to} min={period.from} onChange={e=>setPeriod(x=>({...x,to:e.target.value}))}/></label>
  </div>}

  {tab==='attendance'&&<section className="personnel-panel">
   <h3>Registro de asistencia</h3>
   {canAttendance&&<form className="personnel-form" onSubmit={addAttendance}>
     <label>Trabajador *<select required value={mark.employeeId} onChange={e=>setMark({...mark,employeeId:e.target.value})}>
      <option value="">Seleccione…</option>{activeEmployees.map(x=><option key={x.id} value={x.id}>{text(x)}</option>)}
     </select></label>
     <label>Fecha *<input type="date" required value={mark.date} onChange={e=>setMark({...mark,date:e.target.value})}/></label>
     <label>Estado *<select value={mark.status} onChange={e=>setMark({...mark,status:e.target.value,checkIn:e.target.value==='PRESENT'?'08:00':'',checkOut:''})}>
       {['PRESENT','ABSENT','LEAVE','REST'].map(k=><option value={k} key={k}>{status[k]}</option>)}
     </select></label>
     <label>Turno<select value={mark.shiftId} onChange={e=>setMark({...mark,shiftId:e.target.value})}><option value="">Sin turno</option>{activeShifts.map(x=><option key={x.id} value={x.id}>{x.name}</option>)}</select></label>
     {mark.status==='PRESENT'&&<>
       <label>Hora de entrada *<input type="time" required value={mark.checkIn} onChange={e=>setMark({...mark,checkIn:e.target.value})}/></label>
       <label>Hora de salida<input type="time" value={mark.checkOut} onChange={e=>setMark({...mark,checkOut:e.target.value})}/></label>
     </>}
     <label className="personnel-wide">Observaciones<input value={mark.notes} maxLength={500} onChange={e=>setMark({...mark,notes:e.target.value})}/></label>
     <button className="primary" type="submit" disabled={busy||!mark.employeeId}>Registrar asistencia</button>
   </form>}
   <div className="tablewrap"><table><thead><tr><th>Fecha</th><th>Trabajador</th><th>Estado</th><th>Turno</th><th>Entrada</th><th>Salida</th><th>Responsable</th></tr></thead><tbody>
    {attendance.map(x=><tr key={x.id}><td>{x.work_date}</td><td>{x.first_names} {x.last_names}</td>
      <td>{status[x.attendance_status]}</td><td>{x.shift_name||'—'}</td><td>{x.check_in||'—'}</td>
      <td>{x.check_out||'—'}</td><td>{x.created_by}</td></tr>)}
   </tbody></table></div>
  </section>}

  {tab==='incidents'&&<section className="personnel-panel">
   <h3>Incidencias y autorizaciones</h3>
   {canIncidents&&<form className="personnel-form" onSubmit={addIncident}>
     <label>Trabajador *<select required value={incident.employeeId} onChange={e=>setIncident({...incident,employeeId:e.target.value})}>
       <option value="">Seleccione…</option>{activeEmployees.map(x=><option key={x.id} value={x.id}>{text(x)}</option>)}
     </select></label>
     <label>Fecha *<input type="date" required value={incident.date} onChange={e=>setIncident({...incident,date:e.target.value})}/></label>
     <label>Tipo *<select value={incident.type} onChange={e=>setIncident({...incident,type:e.target.value})}>
       {['LATE','ABSENCE','PERMISSION','VACATION','OVERTIME','OTHER'].map(k=><option key={k} value={k}>{status[k]||'Otra'}</option>)}
     </select></label>
     <label>Minutos (opcional)<input type="number" min={0} max={1440} value={incident.minutes} onChange={e=>setIncident({...incident,minutes:e.target.value})}/></label>
     <label className="personnel-wide">Detalle de incidencia *<textarea required minLength={10} maxLength={500} rows={2} value={incident.description} onChange={e=>setIncident({...incident,description:e.target.value})}/></label>
     <button type="submit" className="primary" disabled={busy||!incident.employeeId||incident.description.trim().length<10}>Registrar incidencia</button>
   </form>}
   <div className="tablewrap"><table><thead><tr><th>Fecha</th><th>Trabajador</th><th>Tipo</th><th>Detalle</th><th>Estado</th><th>Revisor</th><th/></tr></thead><tbody>
    {incidents.map(x=><tr key={x.id}>
     <td>{x.incident_date}</td><td>{x.first_names} {x.last_names}</td><td>{status[x.incident_type]||'Otra'}</td>
     <td>{x.description}</td><td>{status[x.status]||x.status}</td><td>{x.reviewed_by||'—'}</td>
     <td>{canReview&&x.status==='REPORTED'&&<button type="button" onClick={()=>{setReviewId(x.id);setReview({decision:'APPROVED',note:''})}}>Revisar</button>}</td>
    </tr>)}
   </tbody></table></div>
   {reviewId&&canReview&&<form className="personnel-review" onSubmit={e=>{e.preventDefault();void save('/incidents/'+reviewId+'/review',review,'Incidencia revisada.',()=>setReviewId(null))}}>
     <h4>Revisión de incidencia</h4>
     <label>Decisión<select value={review.decision} onChange={e=>setReview({...review,decision:e.target.value})}>
       <option value="APPROVED">Aprobar</option><option value="REJECTED">Rechazar</option>
     </select></label>
     <label>Justificación *<textarea required minLength={10} maxLength={500} value={review.note} onChange={e=>setReview({...review,note:e.target.value})} rows={2}/></label>
     <button className="primary" type="submit" disabled={busy||review.note.trim().length<10}>Confirmar revisión</button>
     <button type="button" onClick={()=>setReviewId(null)}>Cancelar</button>
   </form>}
  </section>}
 </div>;
}

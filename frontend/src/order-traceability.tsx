import React, {useEffect, useMemo, useRef, useState} from 'react';
import {DocumentBrand} from './branding';
import './order-traceability.css';

type OrderSummary = {
  id:string;
  orderNumber:string;
  clientId:string;
  clientName:string;
  quoteNumber:string|null;
  status:string;
  createdAt:string|null;
  createdBy:string|null;
  requestedDate:string|null;
};
type TraceTable = {title:string;columns:string[];rows:(string|null)[][]};
type TraceRecord = {
  id:string;
  reference:string;
  status:string;
  createdAt:string|null;
  actor:string|null;
  facts:{label:string;value:string|null}[];
  tables:TraceTable[];
};
type TraceStage = {
  key:string;
  title:string;
  visibility:'VISIBLE'|'RESTRICTED';
  records:TraceRecord[];
  emptyMessage:string;
};
type TraceEvent = {
  id:string;
  stage:string;
  reference:string;
  occurredAt:string|null;
  actor:string|null;
  action:string;
  detail:string|null;
};
type OrderTrace = {
  order:OrderSummary;
  items:{lineNo:number;fabric:string|null;color:string|null;process:string|null;quantity:number|string|null;unit:string|null}[];
  stages:TraceStage[];
  timeline:TraceEvent[];
  generatedAt:string;
  timeZone:string;
  canPrint:boolean;
};
type SearchResult = {orders:OrderSummary[];total:number;offset:number;limit:number};
type Filters = {q:string;clientId:string;from:string;to:string};
type Props = {initialOrderId?:string|null};

const PAGE_SIZE = 50;
const emptyFilters:Filters = {q:'',clientId:'',from:'',to:''};
const dateTimeFormat = new Intl.DateTimeFormat('es-PE', {
  timeZone:'America/Lima',day:'2-digit',month:'2-digit',year:'numeric',
  hour:'2-digit',minute:'2-digit',hourCycle:'h23',
});
const numberFormat = new Intl.NumberFormat('es-PE',{maximumFractionDigits:3});
const statusNames:Record<string,string> = {
  NEW:'Nuevo',DRAFT:'Borrador',IN_REVIEW:'En revisión',SENT:'Enviado',APPROVED:'Aprobado',
  REJECTED:'Rechazado',EXPIRED:'Vencido',CANCELLED:'Cancelado',CONFIRMED:'Confirmado',
  ON_HOLD:'En espera',READY_FOR_RECEPTION:'Listo para recepción',PARTIALLY_RECEIVED:'Recibido parcialmente',
  RECEIVED:'Recibido',IN_INSPECTION:'En inspección',INSPECTED:'Inspeccionado',OBSERVED:'Observado',
  RELEASED:'Liberado',IN_DEVELOPMENT:'En desarrollo',PLANNED:'Planificado',IN_PROCESS:'En proceso',
  IN_PROGRESS:'En curso',PAUSED:'Pausado',IN_QUALITY:'En calidad',REPROCESS_REQUIRED:'Reproceso requerido',
  READY_FOR_DISPATCH:'Liberado para despacho',PARTIALLY_DISPATCHED:'Despacho parcial',
  DISPATCHED:'Despachado',DELIVERED:'Entregado',QUALITY_REJECTED:'Rechazado por calidad',
  PENDING:'Pendiente',COMPLETED:'Completado',SKIPPED:'Omitido',READY:'Listo para salida',
  UNDER_REVIEW:'En revisión',DECIDED:'Con decisión registrada',REPROCESS_CREATED:'Reproceso creado',
  CLOSED:'Cerrado',REPROCESS:'Reproceso',PASS:'Conforme',PASSED:'Conforme',FAIL:'No conforme',
  AVAILABLE:'Disponible',SHORTAGE:'Faltante',RESERVED:'Reservado',CONSUMED:'Consumido',
  NOT_APPLICABLE:'No aplica',BLOCKED:'Bloqueado',OPEN:'Abierto',RESOLVED:'Resuelto',VERIFIED:'Verificado',
  REPLACEMENT:'Reposición',CREDIT:'Crédito / ajuste',PUBLISHED:'Publicado',ARCHIVED:'Archivado',
  SUPERSEDED:'Reemplazado por otra versión',SUBMITTED:'Enviado para decisión',MATCH:'Coincide',
  ACCEPTABLE:'Aceptable',OUT_OF_TOLERANCE:'Fuera de tolerancia',
};
const factNames:Record<string,string> = {
  ...statusNames,NORMAL:'Normal',HIGH:'Alta',URGENT:'Urgente',LOW:'Baja',MEDIUM:'Media',CRITICAL:'Crítica',
  MORNING:'Mañana',AFTERNOON:'Tarde',NIGHT:'Noche',CUSTOM:'Personalizado',CLIENT:'Cliente',
  COMPANY:'Empresa',THIRD_PARTY:'Tercero',OWN:'Propio',CLIENT_PICKUP:'Retiro del cliente',
  ISSUE:'Salida de material',RETURN:'Devolución de material',MACHINE:'Máquina',PROCESS:'Proceso',
  MATERIAL:'Material',QUALITY:'Calidad',SAFETY:'Seguridad',OTHER:'Otro',COLOR_VARIATION:'Variación de color',
  STAINS:'Manchas',DAMAGE:'Daño',MEASUREMENT:'Medidas',FINISH:'Acabado',CLIENT_REQUEST:'Solicitud del cliente',
  GOOD:'Buen estado',COLOR_MATCH:'Igualación de color',PH:'pH',GRAMMAGE_GSM:'Gramaje',WIDTH_CM:'Ancho',
  FASTNESS_WASH:'Solidez al lavado',FASTNESS_RUB:'Solidez al frote',SHRINKAGE:'Encogimiento',
  HAND_FEEL:'Tacto',MOISTURE:'Humedad',G_L:'g/L',PCT_OWF:'% sobre peso de tela',
  EMAIL:'Correo',PRINT:'Impresión',WHATSAPP:'WhatsApp',
};
const actionNames:Record<string,string> = {
  CREATE:'Creación del registro',CREATED:'Registro creado',UPDATE:'Actualización del registro',
  UPDATED:'Registro actualizado',STATUS:'Cambio de estado',STATUS_CHANGED:'Cambio de estado',
};

function recorded(value:string|null|undefined):string {
  return value?.trim() ? value : 'No registrado';
}
function dateTime(value:string|null|undefined):string {
  if(!value)return 'No registrado';
  const parsed = new Date(value);
  return Number.isNaN(parsed.getTime()) ? 'No registrado' : dateTimeFormat.format(parsed);
}
function calendarDate(value:string|null|undefined):string {
  if(!value)return 'No registrado';
  const parts = /^(\d{4})-(\d{2})-(\d{2})$/.exec(value);
  return parts ? `${parts[3]}/${parts[2]}/${parts[1]}` : dateTime(value);
}
function statusText(value:string|null|undefined):string {
  return value ? statusNames[value]||value : 'No registrado';
}
function factText(value:string|null|undefined):string {
  if(!value?.trim())return 'No registrado';
  if(factNames[value])return factNames[value];
  if(/^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}/.test(value))return dateTime(value);
  if(/^\d{4}-\d{2}-\d{2}$/.test(value))return calendarDate(value);
  return value;
}
function actionText(value:string):string {
  if(actionNames[value])return actionNames[value];
  return value.replace(/\b[A-Z][A-Z_]+\b/g, code=>statusNames[code]||code);
}
function quantity(value:number|string|null):string {
  if(value===null||value==='')return 'No registrado';
  const parsed = Number(value);
  return Number.isFinite(parsed) ? numberFormat.format(parsed) : String(value);
}
function statusTone(value:string):string {
  const label = statusText(value).trim().toLocaleLowerCase('es-PE');
  if(['rechazado','rechazada','cancelado','cancelada','vencido','vencida','rechazado por calidad','rechazada por calidad','no conforme','bloqueado','bloqueada'].includes(label))return 'negative';
  if(['pendiente','en espera','observado','observada','pausado','pausada','reproceso requerido','requiere reproceso','reproceso','recibido parcialmente','recibida parcialmente','despacho parcial','despachado parcialmente','despachada parcialmente','faltante'].includes(label))return 'pending';
  if(['aprobado','aprobada','liberado','liberada','liberado para despacho','liberada para despacho','listo para despacho','lista para despacho','entregado','entregada','completado','completada','conforme'].includes(label))return 'positive';
  return 'neutral';
}
function StatusBadge({status}:{status:string}) {
  return <span className={`trace-status trace-status-${statusTone(status)}`}>{statusText(status)}</span>;
}
function TraceIcon({name}:{name:'search'|'arrow'|'forward'|'print'|'lock'}) {
  const paths = {
    search:<><circle cx="10.5" cy="10.5" r="6.5"/><path d="m16 16 4.5 4.5"/></>,
    arrow:<><path d="m10 5-7 7 7 7M3 12h18"/></>,
    forward:<path d="m9 5 7 7-7 7"/>,
    print:<><path d="M6 9V3h12v6M6 18H3v-8h18v8h-3M6 14h12v7H6z"/><path d="M17 11h1"/></>,
    lock:<><rect x="5" y="10" width="14" height="11" rx="2"/><path d="M8 10V7a4 4 0 0 1 8 0v3M12 14v3"/></>,
  };
  return <svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.7" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true" focusable="false">{paths[name]}</svg>;
}
async function readTrace<T>(path:string,signal:AbortSignal):Promise<T> {
  const token = localStorage.getItem('ngerp_token');
  let response:Response;
  try {
    response = await fetch(`/api/order-traceability${path}`,{
      signal,headers:{Accept:'application/json',...(token?{Authorization:`Bearer ${token}`}:{})},
    });
  } catch(error) {
    if(signal.aborted)throw error;
    throw new Error('No se pudo conectar. Verifique su conexión y vuelva a intentarlo.');
  }
  if(response.status===401)throw new Error('Su sesión venció. Ingrese nuevamente para continuar.');
  if(response.status===403)throw new Error('No tiene permiso para consultar esta información.');
  if(response.status===404)throw new Error('No se encontró el pedido solicitado. Vuelva a la lista y seleccione otro pedido.');
  if(!response.ok) {
    let message = '';
    try {const body = await response.json();message = typeof body?.message==='string' ? body.message : '';}catch{}
    throw new Error(response.status>=500 ? 'No se pudo cargar la información. Vuelva a intentarlo en unos momentos.' : message||'No se pudo completar la consulta. Revise los filtros e inténtelo nuevamente.');
  }
  try {return await response.json() as T;}catch{throw new Error('No se pudo leer la información recibida. Vuelva a intentarlo.');}
}
function errorMessage(error:unknown):string {
  return error instanceof Error ? error.message : 'No se pudo completar la consulta. Vuelva a intentarlo.';
}

function StageRecord({record}:{record:TraceRecord}) {
  return <div className="trace-record">
    <div className="trace-record-head"><h4>{record.reference||'Sin referencia'}</h4><StatusBadge status={record.status}/></div>
    <dl className="trace-record-meta">
      <div><dt>Registrado el</dt><dd>{dateTime(record.createdAt)}</dd></div>
      <div><dt>Registrado por</dt><dd>{recorded(record.actor)}</dd></div>
    </dl>
    {record.facts.length>0&&<dl className="trace-facts">{record.facts.map((fact,index)=><div key={`${fact.label}-${index}`}><dt>{fact.label}</dt><dd>{factText(fact.value)}</dd></div>)}</dl>}
    {record.tables.map((table,index)=><div className="trace-record-table" key={`${table.title}-${index}`}>
      <h5>{table.title}</h5>
      <div className={`trace-table-scroll ${table.columns.length>8?'trace-wide-table-screen':''}`} role="region" aria-label={`${record.reference} · ${table.title}`} tabIndex={0}>
        <table style={table.columns.length>6?{minWidth:table.columns.length*96}:undefined}><thead><tr>{table.columns.map((column,columnIndex)=><th key={columnIndex} scope="col">{column}</th>)}</tr></thead>
          <tbody>{table.rows.map((row,rowIndex)=><tr key={rowIndex}>{row.map((cell,cellIndex)=><td key={cellIndex}>{factText(cell)}</td>)}</tr>)}
          {!table.rows.length&&<tr><td className="trace-empty-cell" colSpan={Math.max(1,table.columns.length)}>Sin registros.</td></tr>}</tbody>
        </table>
      </div>
      {table.columns.length>8&&<div className="trace-wide-table-print trace-print-only">
        {table.rows.map((row,rowIndex)=><div className="trace-printed-row" key={rowIndex}><h6>{table.title} · Registro {rowIndex+1}</h6><dl>{table.columns.map((column,columnIndex)=><div key={columnIndex}><dt>{column}</dt><dd>{factText(row[columnIndex])}</dd></div>)}</dl></div>)}
        {!table.rows.length&&<p className="trace-empty-note">Sin registros.</p>}
      </div>}
    </div>)}
  </div>;
}

function TraceDocument({detail}:{detail:OrderTrace}) {
  const [expanded,setExpanded] = useState<Set<string>>(()=>new Set(detail.stages.map(stage=>stage.key)));
  const heading = useRef<HTMLHeadingElement>(null);
  const restrictedStages = useMemo(()=>new Set(detail.stages.filter(stage=>stage.visibility==='RESTRICTED').map(stage=>stage.key)),[detail.stages]);
  const timeline = detail.timeline.filter(event=>!restrictedStages.has(event.stage));
  const stageNames = new Map(detail.stages.map(stage=>[stage.key,stage.title]));

  useEffect(()=>{
    heading.current?.focus({preventScroll:true});
    const previousTitle = document.title;
    document.title = `${detail.order.orderNumber} · Trazabilidad de pedidos`;
    return ()=>{document.title=previousTitle};
  },[detail.order.orderNumber]);

  function toggleStage(key:string) {
    setExpanded(current=>{const next=new Set(current);if(next.has(key))next.delete(key);else next.add(key);return next});
  }
  function goToStage(key:string) {
    setExpanded(current=>new Set(current).add(key));
    const section = document.getElementById(`trace-stage-${key}`);
    section?.scrollIntoView({behavior:window.matchMedia('(prefers-reduced-motion: reduce)').matches?'auto':'smooth',block:'start'});
    document.getElementById(`trace-stage-toggle-${key}`)?.focus({preventScroll:true});
  }
  return <article className="trace-print-document" aria-label={`Recorrido de ${detail.order.orderNumber}`}>
    <div className="trace-document-head">
      <DocumentBrand subtitle="Trazabilidad integral del pedido"/>
      <div className="trace-document-number"><span>PEDIDO</span><h2 ref={heading} tabIndex={-1}>{detail.order.orderNumber}</h2><StatusBadge status={detail.order.status}/></div>
    </div>
    <dl className="trace-order-meta">
      <div className="trace-client-meta"><dt>Cliente</dt><dd>{recorded(detail.order.clientName)}</dd></div>
      <div><dt>Proforma de origen</dt><dd>{recorded(detail.order.quoteNumber)}</dd></div>
      <div><dt>Fecha de creación del pedido</dt><dd>{dateTime(detail.order.createdAt)}</dd></div>
      <div><dt>Registrado por</dt><dd>{recorded(detail.order.createdBy)}</dd></div>
      <div><dt>Fecha requerida</dt><dd>{calendarDate(detail.order.requestedDate)}</dd></div>
    </dl>
    <p className="trace-document-note">Fechas y horas de Lima (UTC−5). Consulta generada el {dateTime(detail.generatedAt)}.</p>

    <section className="trace-section" aria-labelledby="trace-stages-title">
      <div className="trace-section-head"><div><h3 id="trace-stages-title">Recorrido por etapas</h3><p>Registros asociados al pedido, desde su origen hasta la entrega y las devoluciones.</p></div></div>
      <div className="trace-stage-overview">
        {detail.stages.map((stage,index)=>{
          const restricted = stage.visibility==='RESTRICTED';
          const states = [...new Set(stage.records.map(record=>statusText(record.status)))];
          const summary = restricted ? 'Acceso restringido' : stage.records.length ? `${stage.records.length} ${stage.records.length===1?'registro':'registros'}` : 'Sin registros';
          return <div className={`trace-stage-card ${restricted?'trace-stage-restricted':''}`} key={stage.key}>
            <span className="trace-step-number">{String(index+1).padStart(2,'0')}</span>
            <div><button className="trace-stage-link trace-screen-only" onClick={()=>goToStage(stage.key)}>{stage.title}</button><strong className="trace-print-only">{stage.title}</strong><span>{summary}</span>
              {!restricted&&states.length>0&&<small>{states.join(' · ')}</small>}
            </div>
            {restricted&&<TraceIcon name="lock"/>}
          </div>;
        })}
      </div>
    </section>

    <section className="trace-section" aria-labelledby="trace-items-title">
      <div className="trace-section-head"><h3 id="trace-items-title">Partidas del pedido</h3><span className="trace-count">{detail.items.length}</span></div>
      <div className="trace-table-scroll" role="region" aria-label="Partidas del pedido" tabIndex={0}>
        <table className="trace-items-table"><thead><tr><th scope="col">#</th><th scope="col">Tela</th><th scope="col">Color</th><th scope="col">Proceso</th><th scope="col">Cantidad</th></tr></thead><tbody>
          {detail.items.map((item,index)=><tr key={`${item.lineNo}-${index}`}><td>{item.lineNo}</td><td>{recorded(item.fabric)}</td><td>{recorded(item.color)}</td><td>{recorded(item.process)}</td><td className="trace-quantity">{quantity(item.quantity)}{item.unit?` ${item.unit}`:''}</td></tr>)}
          {!detail.items.length&&<tr><td colSpan={5} className="trace-empty-cell">No hay partidas registradas.</td></tr>}
        </tbody></table>
      </div>
    </section>

    <section className="trace-section" aria-labelledby="trace-timeline-title">
      <div className="trace-section-head"><div><h3 id="trace-timeline-title">Cronología del pedido</h3><p>Del primer registro al más reciente. Cada acción conserva su fecha y responsable.</p></div><span className="trace-count">{timeline.length} {timeline.length===1?'evento':'eventos'}</span></div>
      {timeline.length>0?<ol className="trace-timeline">
        {timeline.map((event,index)=><li key={`${event.id}-${index}`}>
          <div className="trace-event-time">{event.occurredAt?<time dateTime={event.occurredAt}>{dateTime(event.occurredAt)}</time>:<span>Fecha no registrada</span>}</div>
          <span className="trace-event-marker" aria-hidden="true"/>
          <div className="trace-event-body"><div className="trace-event-reference"><span>{stageNames.get(event.stage)||event.stage}</span>{event.reference&&<b>{event.reference}</b>}</div><h4>{actionText(event.action)}</h4>{event.detail&&<p>{actionText(event.detail)}</p>}<div className="trace-event-actor"><span>Realizado por</span><strong>{recorded(event.actor)}</strong></div></div>
        </li>)}
      </ol>:<div className="trace-empty-note">No hay eventos disponibles para este pedido.</div>}
    </section>

    <section className="trace-section trace-stage-details" aria-labelledby="trace-detail-stages-title">
      <div className="trace-section-head"><div><h3 id="trace-detail-stages-title">Detalle por etapa</h3><p>Documentos, responsables y registros de cada etapa del recorrido.</p></div><div className="trace-inline-actions trace-screen-only"><button onClick={()=>setExpanded(new Set(detail.stages.map(stage=>stage.key)))}>Expandir todas</button><button onClick={()=>setExpanded(new Set())}>Contraer todas</button></div></div>
      {detail.stages.map((stage,index)=>{
        const restricted = stage.visibility==='RESTRICTED';
        const isOpen = expanded.has(stage.key);
        return <section className="trace-stage" id={`trace-stage-${stage.key}`} key={stage.key}>
          <h3 className="trace-stage-heading trace-screen-only"><button id={`trace-stage-toggle-${stage.key}`} className="trace-stage-toggle" aria-expanded={isOpen} aria-controls={`trace-stage-body-${stage.key}`} onClick={()=>toggleStage(stage.key)}><span className="trace-step-number">{String(index+1).padStart(2,'0')}</span><span>{stage.title}</span><span className="trace-stage-count">{restricted?'Acceso restringido':`${stage.records.length} ${stage.records.length===1?'registro':'registros'}`}</span><span className="trace-stage-chevron" aria-hidden="true">{isOpen?'−':'+'}</span></button></h3>
          <h3 className="trace-stage-print-heading trace-print-only">{String(index+1).padStart(2,'0')} · {stage.title}</h3>
          <div className="trace-stage-body" id={`trace-stage-body-${stage.key}`} hidden={!isOpen}>
            {restricted?<div className="trace-restricted-note"><TraceIcon name="lock"/><div><strong>Acceso restringido</strong><p>Su perfil no tiene acceso a los registros de esta etapa.</p></div></div>:stage.records.length?stage.records.map(record=><StageRecord key={record.id} record={record}/>):<div className="trace-empty-note">{stage.emptyMessage||'Aún no hay registros en esta etapa.'}</div>}
          </div>
        </section>;
      })}
    </section>
    <div className="trace-document-footer">Trazabilidad del pedido {detail.order.orderNumber} · {recorded(detail.order.clientName)}</div>
  </article>;
}

export function OrderTraceability({initialOrderId=null}:Props) {
  const [clients,setClients] = useState<{id:string;name:string}[]>([]);
  const [clientsBusy,setClientsBusy] = useState(true);
  const [clientsError,setClientsError] = useState('');
  const [clientsRevision,setClientsRevision] = useState(0);
  const [draft,setDraft] = useState<Filters>({...emptyFilters});
  const [query,setQuery] = useState<Filters&{offset:number;revision:number}>({...emptyFilters,offset:0,revision:0});
  const [filterError,setFilterError] = useState('');
  const [result,setResult] = useState<SearchResult|null>(null);
  const [listBusy,setListBusy] = useState(true);
  const [listError,setListError] = useState('');
  const [selectedId,setSelectedId] = useState<string|null>(initialOrderId);
  const [detail,setDetail] = useState<OrderTrace|null>(null);
  const [detailBusy,setDetailBusy] = useState(Boolean(initialOrderId));
  const [detailError,setDetailError] = useState('');
  const [detailRevision,setDetailRevision] = useState(0);
  const resultsHeading = useRef<HTMLHeadingElement>(null);
  const hadSelection = useRef(Boolean(initialOrderId));

  useEffect(()=>{
    const controller = new AbortController();
    setClientsBusy(true);setClientsError('');
    readTrace<{id:string;name:string}[]>('/clients',controller.signal).then(data=>{if(!controller.signal.aborted)setClients(data)}).catch(error=>{if(!controller.signal.aborted)setClientsError(errorMessage(error))}).finally(()=>{if(!controller.signal.aborted)setClientsBusy(false)});
    return ()=>controller.abort();
  },[clientsRevision]);

  useEffect(()=>{
    const controller = new AbortController();
    setListBusy(true);setListError('');setResult(null);
    const params = new URLSearchParams({offset:String(query.offset),limit:String(PAGE_SIZE)});
    for(const key of ['q','clientId','from','to'] as const)if(query[key])params.set(key,query[key]);
    readTrace<SearchResult>(`/orders?${params}`,controller.signal).then(data=>{if(!controller.signal.aborted)setResult(data)}).catch(error=>{if(!controller.signal.aborted)setListError(errorMessage(error))}).finally(()=>{if(!controller.signal.aborted)setListBusy(false)});
    return ()=>controller.abort();
  },[query]);

  useEffect(()=>{
    setSelectedId(initialOrderId);setDetail(null);setDetailError('');setDetailBusy(Boolean(initialOrderId));
  },[initialOrderId]);

  useEffect(()=>{
    if(!selectedId){setDetail(null);setDetailBusy(false);setDetailError('');return;}
    const controller = new AbortController();
    setDetail(null);setDetailBusy(true);setDetailError('');
    readTrace<OrderTrace>(`/orders/${encodeURIComponent(selectedId)}`,controller.signal).then(data=>{
      if(controller.signal.aborted)return;
      if(data.order.id!==selectedId)throw new Error('No se pudo cargar el pedido seleccionado. Vuelva a intentarlo.');
      setDetail(data);
    }).catch(error=>{if(!controller.signal.aborted)setDetailError(errorMessage(error))}).finally(()=>{if(!controller.signal.aborted)setDetailBusy(false)});
    return ()=>controller.abort();
  },[selectedId,detailRevision]);

  useEffect(()=>{
    if(selectedId){hadSelection.current=true;return;}
    if(hadSelection.current){resultsHeading.current?.focus({preventScroll:true});hadSelection.current=false;}
  },[selectedId]);

  function patchFilter(key:keyof Filters,value:string) {
    setDraft(current=>({...current,[key]:value}));setFilterError('');
  }
  function search(event:React.FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if(draft.from&&draft.to&&draft.from>draft.to){setFilterError('La fecha «Desde» no puede ser posterior a la fecha «Hasta».');return;}
    setFilterError('');setResult(null);setListBusy(true);
    setQuery(current=>({...draft,q:draft.q.trim(),offset:0,revision:current.revision+1}));
  }
  function clearFilters() {
    setDraft({...emptyFilters});setFilterError('');setResult(null);setListBusy(true);
    setQuery(current=>({...emptyFilters,offset:0,revision:current.revision+1}));
  }
  function changePage(offset:number) {
    setResult(null);setListBusy(true);setQuery(current=>({...current,offset}));
    resultsHeading.current?.scrollIntoView({block:'start'});
  }
  function selectOrder(id:string) {
    setDetail(null);setDetailError('');setDetailBusy(true);setSelectedId(id);setDetailRevision(current=>current+1);
    window.scrollTo({top:0,behavior:'auto'});
  }
  function closeDetail() {
    setSelectedId(null);setDetail(null);setDetailError('');
    window.scrollTo({top:0,behavior:'auto'});
  }

  return <div className="order-traceability">
    <div className="trace-page-head trace-screen-only"><div><span className="trace-eyebrow">GESTIÓN</span><h2>Trazabilidad de pedidos</h2><p>Consulte el recorrido completo y quién realizó cada etapa, desde la cotización hasta el despacho.</p></div><span className="trace-timezone">Horario de Lima · UTC−5</span></div>
    {selectedId?<div className="trace-detail-view">
      <div className="trace-detail-toolbar trace-screen-only"><button className="trace-back" onClick={closeDetail}><TraceIcon name="arrow"/>Volver a resultados</button>{detail?.canPrint&&<button className="primary" onClick={()=>window.print()}><TraceIcon name="print"/>Imprimir / Guardar PDF</button>}</div>
      <div className="trace-detail-region" aria-busy={detailBusy}>
        {detailBusy&&<div className="trace-loading trace-panel" role="status"><span className="trace-spinner" aria-hidden="true"/><div><strong>Cargando el recorrido del pedido</strong><p>Consultando sus etapas y responsables.</p></div></div>}
        {detailError&&<div className="trace-error trace-detail-error" role="alert"><div><strong>No se pudo abrir el recorrido</strong><p>{detailError}</p></div><button onClick={()=>{setDetailError('');setDetailBusy(true);setDetailRevision(current=>current+1)}}>Reintentar</button></div>}
        {detail&&detail.order.id===selectedId&&<TraceDocument key={detail.order.id} detail={detail}/>}
      </div>
    </div>:<>
      <form className="trace-panel trace-filters" onSubmit={search} noValidate>
        <div className="trace-filter-heading"><h3>Buscar un pedido</h3><p>Deje los filtros vacíos para ver todos los pedidos.</p></div>
        <div className="trace-filter-grid">
          <label htmlFor="trace-order-query">Pedido o proforma<input id="trace-order-query" type="search" maxLength={100} placeholder="Código de pedido o proforma" value={draft.q} onChange={event=>patchFilter('q',event.target.value)}/></label>
          <label htmlFor="trace-client">Cliente<select id="trace-client" value={draft.clientId} disabled={clientsBusy} onChange={event=>patchFilter('clientId',event.target.value)}><option value="">{clientsBusy?'Cargando clientes…':'Todos los clientes'}</option>{clients.map(client=><option value={client.id} key={client.id}>{client.name}</option>)}</select></label>
          <fieldset className="trace-date-filter"><legend>Fecha de creación del pedido</legend><div><label htmlFor="trace-from">Desde<input id="trace-from" type="date" value={draft.from} aria-describedby={filterError?'trace-filter-error':undefined} aria-invalid={Boolean(filterError)} onChange={event=>patchFilter('from',event.target.value)}/></label><label htmlFor="trace-to">Hasta<input id="trace-to" type="date" value={draft.to} aria-describedby={filterError?'trace-filter-error':undefined} aria-invalid={Boolean(filterError)} onChange={event=>patchFilter('to',event.target.value)}/></label></div></fieldset>
        </div>
        {clientsError&&<div className="trace-inline-warning" role="status"><span>No se pudo cargar la lista de clientes. {clientsError}</span><button type="button" onClick={()=>setClientsRevision(current=>current+1)}>Reintentar clientes</button></div>}
        {filterError&&<p className="trace-field-error" id="trace-filter-error" role="alert">{filterError}</p>}
        <div className="trace-filter-footer"><span>El recorrido de cada pedido incluye todo su historial.</span><div className="trace-inline-actions"><button type="button" onClick={clearFilters} disabled={!Object.values(draft).some(Boolean)&&query.offset===0&&!query.q&&!query.clientId&&!query.from&&!query.to}>Limpiar</button><button className="primary" type="submit"><TraceIcon name="search"/>Buscar pedidos</button></div></div>
      </form>

      <section className="trace-panel trace-results" aria-labelledby="trace-results-title" aria-busy={listBusy}>
        <div className="trace-section-head"><div><h3 id="trace-results-title" ref={resultsHeading} tabIndex={-1}>Pedidos encontrados</h3><p role="status" aria-live="polite">{listBusy?'Consultando pedidos…':result?`${numberFormat.format(result.total)} ${result.total===1?'pedido encontrado':'pedidos encontrados'}`:'La consulta no se completó.'}</p></div><span className="trace-result-limit">50 por página</span></div>
        {listError?<div className="trace-error" role="alert"><p>{listError}</p><button onClick={()=>setQuery(current=>({...current,revision:current.revision+1}))}>Reintentar</button></div>:listBusy?<div className="trace-loading" role="status"><span className="trace-spinner" aria-hidden="true"/><span>Cargando pedidos…</span></div>:result?.orders.length?<>
          <div className="trace-table-scroll" role="region" aria-label="Resultados de pedidos" tabIndex={0}>
            <table className="trace-results-table"><thead><tr><th scope="col">Pedido</th><th scope="col">Cliente</th><th scope="col">Proforma</th><th scope="col">Fecha de creación</th><th scope="col">Estado</th><th scope="col">Responsable</th><th scope="col"><span className="trace-sr-only">Recorrido</span></th></tr></thead><tbody>
              {result.orders.map(order=><tr key={order.id}><td className="trace-order-code"><b>{order.orderNumber}</b></td><td className="trace-client-cell">{recorded(order.clientName)}</td><td>{recorded(order.quoteNumber)}</td><td className="trace-date-cell">{dateTime(order.createdAt)}</td><td><StatusBadge status={order.status}/></td><td className="trace-actor-cell">{recorded(order.createdBy)}</td><td><button className="trace-view-button" onClick={()=>selectOrder(order.id)} aria-label={`Ver recorrido de ${order.orderNumber}`}>Ver recorrido<TraceIcon name="forward"/></button></td></tr>)}
            </tbody></table>
          </div>
          <div className="trace-results-footer"><p>Responsable: persona que registró el pedido.</p><nav className="trace-pagination" aria-label="Páginas de pedidos"><span>{numberFormat.format(result.offset+1)}–{numberFormat.format(result.offset+result.orders.length)} de {numberFormat.format(result.total)}</span><button disabled={result.offset===0} onClick={()=>changePage(Math.max(0,result.offset-PAGE_SIZE))}>Anterior</button><button disabled={result.offset+result.orders.length>=result.total} onClick={()=>changePage(result.offset+PAGE_SIZE)}>Siguiente</button></nav></div>
        </>:<div className="trace-no-results"><TraceIcon name="search"/><h4>No se encontraron pedidos</h4><p>Pruebe otro código, cambie el cliente o amplíe el rango de fechas.</p>{Object.values(draft).some(Boolean)&&<button onClick={clearFilters}>Ver todos los pedidos</button>}</div>}
      </section>
    </>}
  </div>;
}

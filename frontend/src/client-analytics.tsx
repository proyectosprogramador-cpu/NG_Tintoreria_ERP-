import React, {useEffect, useRef, useState} from 'react';
import {DocumentBrand} from './branding';
import './client-analytics.css';

type Dimension = 'FABRIC'|'PROCESS'|'COLOR'|'FINISH';
type Metric = 'ORDERS'|'QUANTITY';
type Unit = ''|'KG'|'M'|'ROLLO'|'SERVICIO';
type ClientOption = {id:string;name:string};
type UnitTotal = {unit:string;quantity:number};
type DateFilters = {clientId:string;from:string;to:string};
type RankingFilters = {dimension:Dimension;metric:Metric;unit:Unit};
type Query = DateFilters&RankingFilters&{offset:number;revision:number};
type Trend = {
  grouping:'DAY'|'MONTH'|'YEAR';
  points:{period:string;label:string;orders:number;cancelledOrders:number}[];
};
type Analytics = {
  filters:{clientId:string|null;from:string|null;to:string|null;dimension:Dimension;metric:Metric;unit:string|null};
  selectedClient:ClientOption|null;
  summary:{registeredOrders:number;nonCancelledOrders:number;cancelledOrders:number;clientCount:number;quantities:UnitTotal[]};
  statuses:{status:string;label:string;orders:number}[];
  trend:Trend;
  ranking:{dimension:Dimension;metric:Metric;unit:string|null;categoryCount:number;limit:number;rows:{key:string;name:string;orderCount:number;lineCount:number;quantities:UnitTotal[]}[]};
  clients:{total:number;limit:number;rows:{clientId:string;clientName:string;registeredOrders:number;nonCancelledOrders:number;cancelledOrders:number;lastOrderAt:string|null;quantities:UnitTotal[]}[]};
  orders:{total:number;offset:number;limit:number;rows:{id:string;orderNumber:string;quoteNumber:string|null;clientId:string;clientName:string;status:string;createdAt:string|null;quantities:UnitTotal[]}[]};
  generatedAt:string;
  timeZone:'America/Lima';
  canPrint:boolean;
};
type Props = {onTraceOrder:(id:string)=>void};
type Preset = 'today'|'month'|'last30'|'all';

const PAGE_SIZE = 50;
const initialRanking:RankingFilters = {dimension:'PROCESS',metric:'ORDERS',unit:''};
const dimensionNames:Record<Dimension,string> = {FABRIC:'Tela',PROCESS:'Proceso',COLOR:'Color',FINISH:'Acabado'};
const dimensionPlurals:Record<Dimension,string> = {FABRIC:'telas',PROCESS:'procesos',COLOR:'colores',FINISH:'acabados'};
const unitNames:Record<string,string> = {KG:'kg',M:'m',ROLLO:'rollos',SERVICIO:'servicios'};
const groupingNames = {DAY:'día',MONTH:'mes',YEAR:'año'};
const numberFormat = new Intl.NumberFormat('es-PE',{maximumFractionDigits:20});
const dateTimeFormat = new Intl.DateTimeFormat('es-PE',{
  timeZone:'America/Lima',day:'2-digit',month:'2-digit',year:'numeric',hour:'2-digit',minute:'2-digit',hourCycle:'h23',
});
const limaDateFormat = new Intl.DateTimeFormat('en-CA',{
  timeZone:'America/Lima',year:'numeric',month:'2-digit',day:'2-digit',
});
const statusNames:Record<string,string> = {
  NEW:'Nuevo',CONFIRMED:'Confirmado',ON_HOLD:'En espera',CANCELLED:'Cancelado',
  READY_FOR_RECEPTION:'Listo para recepción',PARTIALLY_RECEIVED:'Recibido parcialmente',RECEIVED:'Recibido',
  IN_PROCESS:'En proceso',IN_PRODUCTION:'En producción',IN_PROGRESS:'En curso',PLANNED:'Planificado',
  IN_QUALITY:'En calidad',READY_FOR_DISPATCH:'Listo para despacho',PARTIALLY_DISPATCHED:'Despacho parcial',
  DISPATCHED:'Despachado',DELIVERED:'Entregado',COMPLETED:'Completado',CLOSED:'Cerrado',
};

function numeric(value:number|string|null|undefined):number|null {
  if(value===null||value===undefined||value==='')return null;
  const parsed = Number(value);
  return Number.isFinite(parsed)?parsed:null;
}
function numberText(value:number|string|null|undefined):string {
  const parsed = numeric(value);
  return parsed===null?'No registrado':numberFormat.format(parsed);
}
function dateTime(value:string|null|undefined):string {
  if(!value)return 'No registrado';
  const parsed = new Date(value);
  return Number.isNaN(parsed.getTime())?'No registrado':dateTimeFormat.format(parsed);
}
function calendarDate(value:string|null):string {
  if(!value)return '';
  const parts = /^(\d{4})-(\d{2})-(\d{2})$/.exec(value);
  return parts?`${parts[3]}/${parts[2]}/${parts[1]}`:'Fecha no registrada';
}
function periodText(from:string|null,to:string|null):string {
  if(!from&&!to)return 'Todo el historial';
  if(from===to)return calendarDate(from);
  if(from&&to)return `${calendarDate(from)} al ${calendarDate(to)}`;
  return from?`Desde ${calendarDate(from)}`:`Hasta ${calendarDate(to)}`;
}
function presetDates(preset:Preset):{from:string;to:string} {
  if(preset==='all')return {from:'',to:''};
  const parts = limaDateFormat.formatToParts(new Date());
  const part = (name:string)=>parts.find(value=>value.type===name)?.value||'';
  const today = `${part('year')}-${part('month')}-${part('day')}`;
  if(preset==='today')return {from:today,to:today};
  if(preset==='month')return {from:`${today.slice(0,7)}-01`,to:today};
  // Restamos días al calendario de Lima, sin usar la zona del navegador.
  const first = new Date(`${today}T12:00:00Z`);
  first.setUTCDate(first.getUTCDate()-29);
  return {from:first.toISOString().slice(0,10),to:today};
}
function unitText(unit:string):string {
  return unitNames[unit]||unit;
}
function quantityText(values:UnitTotal[]):string {
  return values.length?values.map(value=>`${numberText(value.quantity)} ${unitText(value.unit)}`).join(' · '):'Sin cantidad registrada';
}
function quantityForUnit(values:UnitTotal[],unit:string|null):number|null {
  const value = values.find(item=>item.unit===unit);
  return value?numeric(value.quantity):null;
}
function barWidth(value:number|null|undefined,maximum:number):string {
  return `${maximum>0?Math.max(0,Math.min(100,((numeric(value)||0)/maximum)*100)):0}%`;
}
function errorText(error:unknown):string {
  return error instanceof Error?error.message:'No se pudo cargar la información. Vuelva a intentarlo.';
}
async function readAnalytics<T>(path:string,signal:AbortSignal):Promise<T> {
  const token = localStorage.getItem('ngerp_token');
  let response:Response;
  try {
    response = await fetch(`/api/client-analytics${path}`,{
      signal,headers:{Accept:'application/json',...(token?{Authorization:`Bearer ${token}`}:{})},
    });
  } catch(error) {
    if(signal.aborted)throw error;
    throw new Error('No se pudo conectar. Verifique su conexión y vuelva a intentarlo.');
  }
  if(response.status===401)throw new Error('Su sesión venció. Ingrese nuevamente para continuar.');
  if(response.status===403)throw new Error('No tiene permiso para consultar estadísticas de clientes.');
  if(response.status===404)throw new Error('El cliente seleccionado no tiene pedidos registrados o ya no está disponible. Seleccione otro cliente.');
  if(!response.ok) {
    let message = '';
    if(response.status===400)try {const body = await response.json();message = typeof body?.message==='string'?body.message:'';}catch{}
    throw new Error(message||(response.status===400?'No se pudieron consultar las estadísticas. Revise los filtros y vuelva a intentarlo.':'No se pudo completar la consulta de estadísticas. Vuelva a intentarlo.'));
  }
  return response.json() as Promise<T>;
}

function PrintIcon() {
  return <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.7" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true"><path d="M6 9V3h12v6M6 18H3v-8h18v8h-3M6 14h12v7H6zM17 11h1"/></svg>;
}
function Quantities({values}:{values:UnitTotal[]}) {
  return values.length?<ul className="ca-quantities">{values.map(value=><li key={value.unit}><b>{numberText(value.quantity)}</b> {unitText(value.unit)}</li>)}</ul>:<span className="ca-muted">Sin cantidad registrada</span>;
}
function TrendTable({trend}:{trend:Trend}) {
  return <table className="ca-trend-table"><caption>Pedidos por {groupingNames[trend.grouping]} según fecha de creación en Lima</caption><thead><tr><th scope="col">Período</th><th scope="col" className="ca-number">No cancelados</th><th scope="col" className="ca-number">Cancelados</th></tr></thead><tbody>{trend.points.map(point=><tr key={point.period}><th scope="row">{point.label}</th><td className="ca-number">{numberText(point.orders)}</td><td className="ca-number">{numberText(point.cancelledOrders)}</td></tr>)}</tbody></table>;
}
function TrendChart({trend}:{trend:Trend}) {
  if(!trend.points.length)return <p className="ca-empty-note">No hay pedidos para mostrar en este período.</p>;
  const maximum = Math.max(...trend.points.flatMap(point=>[numeric(point.orders)||0,numeric(point.cancelledOrders)||0]));
  const axisMaximum = Math.max(1,Math.ceil(maximum/4)*4);
  const plot = {left:45,top:16,width:735,height:172};
  const step = plot.width/trend.points.length;
  const bar = Math.min(22,step*.32);
  const labelEvery = Math.max(1,Math.ceil(trend.points.length/6));
  return <>
    <div className="ca-chart-legend"><span><i className="ca-legend-orders"/>No cancelados</span><span><i className="ca-legend-cancelled"/>Cancelados</span></div>
    <div className="ca-chart-scroll" tabIndex={0} role="region" aria-label="Gráfico de evolución de pedidos"><svg className="ca-trend-chart" viewBox="0 0 800 233" role="img" aria-label={`Evolución de pedidos por ${groupingNames[trend.grouping]}. Los valores completos están en la tabla de períodos.`}>
      <title>Pedidos por fecha de creación</title><desc>Azul: pedidos no cancelados. Ámbar: pedidos cancelados. Cada par de barras corresponde a un período; la tabla muestra todos los valores.</desc>
      {[0,1,2,3,4].map(tick=>{const value = axisMaximum*tick/4;const y = plot.top+plot.height-(value/axisMaximum)*plot.height;return <g key={tick}><line x1={plot.left} x2={plot.left+plot.width} y1={y} y2={y} className="ca-chart-grid"/><text x={plot.left-9} y={y+4} textAnchor="end" className="ca-chart-axis">{numberText(value)}</text></g>;})}
      {trend.points.map((point,index)=>{
        const center = plot.left+step*(index+.5);
        const ordersHeight = Math.max(0,((numeric(point.orders)||0)/axisMaximum)*plot.height);
        const cancelledHeight = Math.max(0,((numeric(point.cancelledOrders)||0)/axisMaximum)*plot.height);
        const showLabel = index===0||index===trend.points.length-1||(index%labelEvery===0&&trend.points.length-1-index>=labelEvery*.75);
        return <g key={point.period}><title>{point.label}: {numberText(point.orders)} no cancelados; {numberText(point.cancelledOrders)} cancelados.</title><rect x={center-bar-1} y={plot.top+plot.height-ordersHeight} width={bar} height={ordersHeight} className="ca-chart-orders"/><rect x={center+1} y={plot.top+plot.height-cancelledHeight} width={bar} height={cancelledHeight} className="ca-chart-cancelled"/>{showLabel&&<text x={center} y={plot.top+plot.height+22} textAnchor={index===0?'start':index===trend.points.length-1?'end':'middle'} className="ca-chart-axis ca-chart-period">{point.label}</text>}</g>;
      })}
    </svg></div><p className="ca-chart-mobile-note">Deslice para ver el gráfico completo o consulte los valores por período.</p>
    <details className="ca-trend-values ca-screen-only"><summary>Ver valores por {groupingNames[trend.grouping]} · {numberText(trend.points.length)} períodos</summary><div className="ca-table-scroll"><TrendTable trend={trend}/></div></details>
    <div className="ca-print-only ca-trend-print-values"><TrendTable trend={trend}/></div>
  </>;
}

export function ClientAnalytics({onTraceOrder}:Props) {
  const [initialDates] = useState(()=>presetDates('last30'));
  const [draft,setDraft] = useState<DateFilters>({clientId:'',...initialDates});
  const [rankingDraft,setRankingDraft] = useState<RankingFilters>({...initialRanking});
  const [query,setQuery] = useState<Query>({clientId:'',...initialDates,...initialRanking,offset:0,revision:0});
  const [clients,setClients] = useState<ClientOption[]>([]);
  const [clientsBusy,setClientsBusy] = useState(true);
  const [clientsError,setClientsError] = useState('');
  const [clientsRevision,setClientsRevision] = useState(0);
  const [result,setResult] = useState<Analytics|null>(null);
  const [busy,setBusy] = useState(true);
  const [error,setError] = useState('');
  const [filterError,setFilterError] = useState('');
  const [rankingError,setRankingError] = useState('');
  const requestNumber = useRef(0);
  const pageRequested = useRef(false);
  const ordersHeading = useRef<HTMLHeadingElement>(null);

  useEffect(()=>{
    const controller = new AbortController();
    setClientsBusy(true);setClientsError('');
    readAnalytics<ClientOption[]>('/clients',controller.signal).then(data=>{
      if(!controller.signal.aborted)setClients(data);
    }).catch(cause=>{if(!controller.signal.aborted)setClientsError(errorText(cause));}).finally(()=>{if(!controller.signal.aborted)setClientsBusy(false);});
    return ()=>controller.abort();
  },[clientsRevision]);

  useEffect(()=>{
    const controller = new AbortController();
    const number = ++requestNumber.current;
    const isCurrent = ()=>!controller.signal.aborted&&number===requestNumber.current;
    setBusy(true);setError('');
    const params = new URLSearchParams({dimension:query.dimension,metric:query.metric,offset:String(query.offset),limit:String(PAGE_SIZE)});
    for(const key of ['clientId','from','to','unit'] as const)if(query[key])params.set(key,query[key]);
    readAnalytics<Analytics>(`/summary?${params}`,controller.signal).then(data=>{
      if(isCurrent())setResult(data);
    }).catch(cause=>{if(isCurrent()){setResult(null);setError(errorText(cause));}}).finally(()=>{if(isCurrent())setBusy(false);});
    return ()=>controller.abort();
  },[query]);

  useEffect(()=>{
    if(!busy&&result&&pageRequested.current){
      ordersHeading.current?.focus({preventScroll:true});
      ordersHeading.current?.scrollIntoView({block:'start'});
      pageRequested.current=false;
    }
  },[busy,result]);

  function startQuery(next:Omit<Query,'revision'>) {
    requestNumber.current+=1;
    setBusy(true);setError('');
    setQuery(current=>({...next,revision:current.revision+1}));
  }
  function applyFilters(next:DateFilters) {
    if(next.from&&next.to&&next.from>next.to){setFilterError('La fecha «Desde» no puede ser posterior a la fecha «Hasta».');return;}
    setFilterError('');setDraft(next);pageRequested.current=false;
    startQuery({...query,...next,offset:0});
  }
  function applyRanking(event:React.FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if(rankingDraft.metric==='QUANTITY'&&!rankingDraft.unit){setRankingError('Seleccione una unidad para ordenar por cantidad solicitada.');return;}
    setRankingError('');pageRequested.current=false;
    // Los borradores de cliente y fechas no se aplican al cambiar el ranking.
    startQuery({...query,...rankingDraft});
  }
  function selectClient(clientId:string) {
    if(!result||busy)return;
    const next = {clientId,from:result.filters.from||'',to:result.filters.to||''};
    applyFilters(next);
    window.scrollTo({top:0,behavior:'auto'});
  }
  function changePage(offset:number) {
    pageRequested.current=true;
    startQuery({...query,offset});
  }

  const pendingFilters = draft.clientId!==query.clientId||draft.from!==query.from||draft.to!==query.to;
  const pendingRanking = rankingDraft.dimension!==query.dimension||rankingDraft.metric!==query.metric||rankingDraft.unit!==query.unit;
  const selectedName = result?.selectedClient?.name||(result?.filters.clientId?'Cliente seleccionado':'Todos los clientes');
  const orderStart = result?.orders.rows.length?result.orders.offset+1:0;
  const orderEnd = result?result.orders.offset+result.orders.rows.length:0;
  const pageSize = result?Math.max(1,result.orders.limit):PAGE_SIZE;
  const pageCount = result?Math.ceil(result.orders.total/pageSize):0;
  const pageNumber = result?.orders.total?Math.floor(result.orders.offset/pageSize)+1:0;
  const rankingMaximum = result?Math.max(0,...result.ranking.rows.map(row=>result.ranking.metric==='QUANTITY'?quantityForUnit(row.quantities,result.ranking.unit)||0:numeric(row.orderCount)||0)):0;
  const clientMaximum = result?Math.max(0,...result.clients.rows.map(row=>numeric(row.nonCancelledOrders)||0)):0;
  const appliedRankingDescription = result?`${dimensionNames[result.ranking.dimension]} · ${result.ranking.metric==='ORDERS'?'Pedidos distintos':'Cantidad solicitada'} · ${result.ranking.unit?unitText(result.ranking.unit):'Todas las unidades'}`:'';

  return <div className="client-analytics">
    <div className="ca-page-head ca-screen-only"><div><span className="ca-eyebrow">GESTIÓN</span><h2>Estadísticas de clientes</h2><p>Consulte cuántos pedidos realiza cada cliente y qué solicita con mayor frecuencia.</p></div><span className="ca-timezone">Fechas de creación · Lima</span></div>

    <form className="ca-panel ca-filters ca-screen-only" noValidate onSubmit={event=>{event.preventDefault();applyFilters(draft);}} aria-label="Filtros de estadísticas">
      <div className="ca-section-head"><div><h3>Cliente y período</h3><p>Se consideran días completos según la fecha de creación del pedido.</p></div></div>
      <div className="ca-filter-grid">
        <label htmlFor="client-analytics-client">Cliente<select id="client-analytics-client" value={draft.clientId} disabled={clientsBusy} onChange={event=>{setDraft(current=>({...current,clientId:event.target.value}));setFilterError('');}}><option value="">{clientsBusy?'Cargando clientes…':'Todos los clientes'}</option>{clients.map(client=><option key={client.id} value={client.id}>{client.name}</option>)}</select></label>
        <label htmlFor="client-analytics-from">Desde<input id="client-analytics-from" type="date" value={draft.from} max="9999-12-31" onChange={event=>{setDraft(current=>({...current,from:event.target.value}));setFilterError('');}}/></label>
        <label htmlFor="client-analytics-to">Hasta<input id="client-analytics-to" type="date" value={draft.to} max="9999-12-31" onChange={event=>{setDraft(current=>({...current,to:event.target.value}));setFilterError('');}}/></label>
        <button className="primary ca-apply" type="submit">Aplicar filtros</button>
      </div>
      <div className="ca-filter-footer"><div className="ca-presets" aria-label="Períodos rápidos">{([['today','Hoy'],['month','Este mes'],['last30','Últimos 30 días'],['all','Todo el historial']] as const).map(([key,label])=>{const dates = presetDates(key);return <button type="button" key={key} aria-pressed={query.from===dates.from&&query.to===dates.to} onClick={()=>applyFilters({...draft,...dates})}>{label}</button>;})}</div><span>{pendingFilters?'Hay cambios de cliente o fechas sin aplicar.':'Los accesos rápidos aplican el cliente elegido y el período.'}</span></div>
      {filterError&&<p className="ca-field-error" role="alert">{filterError}</p>}
      {clientsError&&<div className="ca-inline-error" role="alert"><p>No se pudo cargar la lista de clientes. {clientsError}</p><button type="button" onClick={()=>setClientsRevision(value=>value+1)}>Reintentar clientes</button></div>}
    </form>

    {busy&&<div className={`ca-loading ca-screen-only ${result?'ca-loading-update':''}`} role="status"><span className="ca-spinner" aria-hidden="true"/><div><strong>{result?'Actualizando estadísticas…':'Cargando estadísticas…'}</strong><p>{result?'Los resultados visibles conservan el cliente, período y ranking indicados hasta finalizar la consulta.':'Consultando pedidos y cantidades solicitadas.'}</p></div></div>}
    {error&&<div className="ca-error ca-screen-only" role="alert"><div><strong>No se pudieron cargar las estadísticas</strong><p>{error}</p></div><button onClick={()=>startQuery({...query})}>Reintentar</button></div>}

    {result&&<article className="ca-print-document" aria-busy={busy}>
      {result.canPrint&&<div className="ca-print-head ca-print-only"><DocumentBrand subtitle="Estadísticas de clientes"/><div><span>RESUMEN DE DEMANDA</span><small>Generado: {dateTime(result.generatedAt)} · Lima</small></div></div>}
      <div className="ca-results-head"><div><span className="ca-eyebrow">RESULTADOS APLICADOS</span><h3>{selectedName}</h3><p><strong>{periodText(result.filters.from,result.filters.to)}</strong> · Fecha de creación del pedido · Lima</p></div>{result.canPrint&&<button className="ca-screen-only" disabled={busy} onClick={()=>{if(result.canPrint&&!busy)window.print();}}><PrintIcon/>Imprimir / Guardar PDF</button>}</div>

      <dl className="ca-metrics" aria-label="Indicadores del cliente y período aplicados">
        <div><dt>Pedidos registrados</dt><dd>{numberText(result.summary.registeredOrders)}</dd><small>Incluye cancelados</small></div>
        <div className="ca-metric-main"><dt>No cancelados</dt><dd>{numberText(result.summary.nonCancelledOrders)}</dd><small>Base de la demanda</small></div>
        <div><dt>Cancelados</dt><dd>{numberText(result.summary.cancelledOrders)}</dd><small>Se excluyen de la demanda</small></div>
        <div><dt>Clientes con pedidos</dt><dd>{numberText(result.summary.clientCount)}</dd><small>Con registros en el período</small></div>
      </dl>

      {result.summary.registeredOrders===0&&<div className="ca-empty-state"><h4>No hay pedidos para este cliente y período</h4><p>Amplíe las fechas o seleccione otro cliente para consultar su actividad.</p></div>}
      {result.summary.registeredOrders>0&&result.summary.nonCancelledOrders===0&&<div className="ca-notice"><strong>Todos los pedidos del período están cancelados.</strong><span>Se muestran en los estados, la tendencia y el detalle. No aportan cantidades ni categorías de demanda.</span></div>}

      <section className="ca-panel ca-volume" aria-labelledby="ca-volume-title"><div className="ca-section-head"><div><h3 id="ca-volume-title">Cantidad solicitada por unidad</h3><p>Pedidos no cancelados. Cada unidad se presenta por separado.</p></div></div>{result.summary.quantities.length?<dl className="ca-volume-list">{result.summary.quantities.map(total=><div key={total.unit}><dt>{unitText(total.unit)}</dt><dd>{numberText(total.quantity)}</dd></div>)}</dl>:<p className="ca-empty-note">No hay cantidades solicitadas en pedidos no cancelados para estos filtros.</p>}</section>

      <div className="ca-overview-grid">
        <section className="ca-panel ca-trend" aria-labelledby="ca-trend-title"><div className="ca-section-head"><div><h3 id="ca-trend-title">Evolución de pedidos</h3><p>Por {groupingNames[result.trend.grouping]} de creación · Cancelados por separado</p></div></div><TrendChart trend={result.trend}/></section>
        <section className="ca-panel ca-statuses" aria-labelledby="ca-statuses-title"><div className="ca-section-head"><div><h3 id="ca-statuses-title">Pedidos por estado</h3><p>Todos los pedidos registrados</p></div></div>{result.statuses.length?<ul className="ca-status-list">{result.statuses.map(status=><li key={status.status}><div><span>{status.label||statusNames[status.status]||status.status}</span><strong>{numberText(status.orders)}</strong></div><div className="ca-bar-track" aria-hidden="true"><span className={status.status==='CANCELLED'?'ca-bar-cancelled':''} style={{width:barWidth(status.orders,result.summary.registeredOrders)}}/></div></li>)}</ul>:<p className="ca-empty-note">No hay estados para este período.</p>}</section>
      </div>

      <section className="ca-panel ca-demand" aria-labelledby="ca-demand-title">
        <div className="ca-section-head"><div><h3 id="ca-demand-title">¿Qué solicita más?</h3><p>Demanda por {dimensionPlurals[result.ranking.dimension]} · Pedidos no cancelados</p></div><span className="ca-limit">Top 10 · {numberText(result.ranking.rows.length)} de {numberText(result.ranking.categoryCount)} categorías</span></div>
        <form className="ca-ranking-controls ca-screen-only" noValidate onSubmit={applyRanking} aria-label="Opciones del ranking de demanda">
          <div className="ca-ranking-grid"><label htmlFor="client-analytics-dimension">Agrupar por<select id="client-analytics-dimension" value={rankingDraft.dimension} onChange={event=>setRankingDraft(current=>({...current,dimension:event.target.value as Dimension}))}>{Object.entries(dimensionNames).map(([key,label])=><option key={key} value={key}>{label}</option>)}</select></label><label htmlFor="client-analytics-metric">Ordenar por<select id="client-analytics-metric" value={rankingDraft.metric} onChange={event=>{setRankingDraft(current=>({...current,metric:event.target.value as Metric}));setRankingError('');}}><option value="ORDERS">Pedidos distintos</option><option value="QUANTITY">Cantidad solicitada</option></select></label><label htmlFor="client-analytics-unit">Unidad<select id="client-analytics-unit" value={rankingDraft.unit} required={rankingDraft.metric==='QUANTITY'} aria-describedby="ca-ranking-scope" onChange={event=>{setRankingDraft(current=>({...current,unit:event.target.value as Unit}));setRankingError('');}}><option value="" disabled={rankingDraft.metric==='QUANTITY'}>{rankingDraft.metric==='QUANTITY'?'Seleccione una unidad':'Todas las unidades'}</option>{Object.entries(unitNames).map(([key,label])=><option key={key} value={key}>{label}</option>)}</select></label><button type="submit">Aplicar ranking</button></div>
          <p id="ca-ranking-scope">Estas opciones cambian solo el ranking de demanda. Los indicadores, cantidades globales, tendencia, clientes y pedidos mantienen el cliente y período aplicados.</p>
          {rankingDraft.metric==='QUANTITY'&&!rankingDraft.unit&&<p className="ca-unit-required">Seleccione una unidad para comparar cantidades.</p>}{pendingRanking&&<p className="ca-pending">Hay cambios del ranking sin aplicar.</p>}{rankingError&&<p className="ca-field-error" role="alert">{rankingError}</p>}
        </form>
        <p className="ca-applied-ranking"><strong>Ranking aplicado:</strong> {appliedRankingDescription}</p>
        {result.ranking.rows.length?<ol className="ca-ranking-list" aria-label={`Top 10 de ${dimensionPlurals[result.ranking.dimension]}`}>
          {result.ranking.rows.map((row,index)=>{const value = result.ranking.metric==='QUANTITY'?quantityForUnit(row.quantities,result.ranking.unit):numeric(row.orderCount);return <li key={row.key}><span className="ca-rank-position">{index+1}</span><div className="ca-ranking-row"><div className="ca-ranking-label"><strong>{row.name||'Sin nombre registrado'}</strong><span>{numberText(value)} {result.ranking.metric==='ORDERS'?'pedidos distintos':unitText(result.ranking.unit||'')}</span></div><div className="ca-bar-track" aria-hidden="true"><span style={{width:barWidth(value,rankingMaximum)}}/></div><p>{result.ranking.metric==='QUANTITY'?`${numberText(row.orderCount)} pedidos distintos · ${numberText(row.lineCount)} partidas`:`${numberText(row.lineCount)} partidas · ${quantityText(row.quantities)}`}</p></div></li>;})}
        </ol>:<p className="ca-empty-note">No hay demanda de {dimensionPlurals[result.ranking.dimension]} para el cliente, período y unidad aplicados.</p>}
        <p className="ca-section-note">Un pedido cuenta una sola vez por categoría, aunque tenga varias partidas. Puede aparecer en más de una categoría.</p>
      </section>

      <section className="ca-panel ca-clients" aria-labelledby="ca-clients-title"><div className="ca-section-head"><div><h3 id="ca-clients-title">Clientes con más pedidos</h3><p>Ordenados por pedidos no cancelados. El último pedido registrado incluye cancelados.</p></div><span className="ca-limit">Top 10 · {numberText(result.clients.rows.length)} de {numberText(result.clients.total)} clientes</span></div>
        {result.clients.rows.length?<div className="ca-table-scroll"><table className="ca-clients-table"><caption className="ca-sr-only">Top 10 de clientes del período aplicado</caption><thead><tr><th scope="col">Cliente</th><th scope="col" className="ca-number">Registrados</th><th scope="col" className="ca-number">No cancelados</th><th scope="col" className="ca-number">Cancelados</th><th scope="col">Cantidad solicitada<br/><span>Sin cancelados</span></th><th scope="col">Último pedido registrado<br/><span>Incluye cancelados · Lima</span></th></tr></thead><tbody>{result.clients.rows.map((client,index)=><tr key={client.clientId}><th scope="row" data-label="Cliente"><span className="ca-client-rank">{index+1}.</span><button className="ca-client-link ca-screen-only" disabled={busy} onClick={()=>selectClient(client.clientId)} aria-label={`Ver cliente ${client.clientName}`}><strong>{client.clientName}</strong><span>Ver cliente →</span></button><strong className="ca-print-only">{client.clientName}</strong></th><td data-label="Registrados" className="ca-number">{numberText(client.registeredOrders)}</td><td data-label="No cancelados" className="ca-number"><strong>{numberText(client.nonCancelledOrders)}</strong><div className="ca-bar-track ca-client-bar" aria-hidden="true"><span style={{width:barWidth(client.nonCancelledOrders,clientMaximum)}}/></div></td><td data-label="Cancelados" className="ca-number">{numberText(client.cancelledOrders)}</td><td data-label="Cantidad solicitada · Sin cancelados"><Quantities values={client.quantities}/></td><td data-label="Último pedido registrado · Lima">{dateTime(client.lastOrderAt)}</td></tr>)}</tbody></table></div>:<p className="ca-empty-note">No hay clientes con pedidos registrados en este período.</p>}
      </section>

      <section className="ca-panel ca-orders" aria-labelledby="ca-orders-title"><div className="ca-section-head"><div><h3 id="ca-orders-title" ref={ordersHeading} tabIndex={-1}>Pedidos registrados · página actual</h3><p>Incluye cancelados. Se muestran las cantidades originales de cada pedido.</p></div><span className="ca-limit">{numberText(result.orders.total)} pedidos en total</span></div>
        <p className="ca-page-scope">Página actual: {numberText(orderStart)}–{numberText(orderEnd)} de {numberText(result.orders.total)} pedidos. El detalle de otras páginas no está incluido en este resumen.</p>
        {result.orders.rows.length?<div className="ca-table-scroll"><table className="ca-orders-table"><caption className="ca-sr-only">Pedidos de la página actual, del {orderStart} al {orderEnd} de {result.orders.total}</caption><thead><tr><th scope="col">Pedido / Proforma</th><th scope="col">Cliente</th><th scope="col">Creado · Lima</th><th scope="col">Estado</th><th scope="col">Cantidades originales<br/><span>Del pedido</span></th><th scope="col" className="ca-screen-only"><span className="ca-sr-only">Recorrido</span></th></tr></thead><tbody>{result.orders.rows.map(order=><tr key={order.id}><th scope="row" data-label="Pedido / Proforma"><strong>{order.orderNumber||'Sin número registrado'}</strong><small className="ca-cell-sub">Proforma: {order.quoteNumber||'No registrada'}</small></th><td data-label="Cliente">{order.clientName||'No registrado'}</td><td data-label="Creado · Lima">{dateTime(order.createdAt)}</td><td data-label="Estado"><span className={`ca-status-badge ${order.status==='CANCELLED'?'ca-status-cancelled':''}`}>{result.statuses.find(status=>status.status===order.status)?.label||statusNames[order.status]||order.status||'No registrado'}</span></td><td data-label="Cantidades originales del pedido"><Quantities values={order.quantities}/></td><td className="ca-order-action ca-screen-only"><button disabled={busy} aria-label={`Ver recorrido de ${order.orderNumber}`} onClick={()=>onTraceOrder(order.id)}>Ver recorrido</button></td></tr>)}</tbody></table></div>:<p className="ca-empty-note">{result.orders.total?'No hay pedidos en esta página. Vuelva a la primera página.':'No hay pedidos registrados para estos filtros.'}{result.orders.total>0&&<button className="ca-screen-only" disabled={busy} onClick={()=>changePage(0)}>Ir a la primera página</button>}</p>}
        <div className="ca-orders-footer"><p>Las cantidades de pedidos cancelados son informativas y no se suman a la demanda.</p><nav className="ca-pagination ca-screen-only" aria-label="Páginas de pedidos"><span>Página {numberText(pageNumber)} de {numberText(pageCount)}</span><button disabled={busy||result.orders.offset===0} onClick={()=>changePage(Math.max(0,result.orders.offset-pageSize))}>Anterior</button><button disabled={busy||result.orders.offset+result.orders.limit>=result.orders.total} onClick={()=>changePage(result.orders.offset+result.orders.limit)}>Siguiente</button></nav></div>
      </section>
      <p className="ca-document-footer">Actualizado: {dateTime(result.generatedAt)} · America/Lima. Cantidades solicitadas en pedidos; cada unidad se conserva por separado. Los rankings muestran hasta 10 resultados.</p>
    </article>}
  </div>;
}

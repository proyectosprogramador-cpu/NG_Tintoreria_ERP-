import React,{useMemo,useState} from 'react';
import {roadmapGroups,roadmapStatus,filterRoadmap,roadmapModuleCount,type RoadmapStatus} from './module-roadmap';
import {visibleNavigation} from './navigation';
import './module-catalog.css';

type Props={
  authorities:ReadonlySet<string>;
  onNavigate:(route:string)=>void;
  onOpenDemo:(moduleId:string)=>void;
};

const STATUS_OPTIONS:readonly {value:'all'|RoadmapStatus;label:string}[]=[
  {value:'all',label:'Todos'},
  {value:'review',label:'En pruebas'},
  {value:'planned',label:'Por implementar'},
  {value:'fiscal',label:'Pendiente de SUNAT'},
];

export function ModuleCatalog({authorities,onNavigate,onOpenDemo}:Props){
  const [query,setQuery]=useState('');
  const [status,setStatus]=useState<'all'|RoadmapStatus>('all');
  const [expanded,setExpanded]=useState<string|null>(null);
  const available=useMemo(()=>visibleNavigation(authorities)
    .filter(group=>group.id!=='overview'||group.items.some(item=>item.route!=='module-catalog'))
    .map(group=>({...group,items:group.items.filter(item=>item.route!=='module-catalog')}))
    .filter(group=>group.items.length>0),[authorities]);
  const planned=useMemo(()=>filterRoadmap(roadmapGroups,query)
    .map(group=>({...group,modules:group.modules.filter(module=>status==='all'||module.status===status)}))
    .filter(group=>group.modules.length>0),[query,status]);
  const pending=planned.reduce((total,group)=>total+group.modules.length,0);
  const inReview=roadmapGroups.reduce((total,group)=>total+group.modules.filter(module=>module.status==='review').length,0);

  return <div className="roadmap-page">
    <section className="roadmap-hero">
      <div>
        <span className="roadmap-eyebrow">Mapa funcional del ERP</span>
        <h2>Una sola plataforma para toda la tintorería</h2>
        <p>Consulta las funciones operativas y conoce lo que está en desarrollo. Los módulos que aún no están habilitados se muestran bloqueados para evitar registros por error.</p>
      </div>
      <span className="roadmap-env">Entorno web · Render</span>
    </section>

    <div className="roadmap-stats" aria-label="Estado del catálogo">
      <div><small>Vistas operativas</small><b>{available.reduce((sum,group)=>sum+group.items.length,0)}</b><span>Según permisos de tu usuario</span></div>
      <div><small>Con código en revisión</small><b>{inReview}</b><span>Aún no integradas en Render</span></div>
      <div><small>Funciones futuras visibles</small><b>{roadmapModuleCount}</b><span>Incluye las que están en pruebas</span></div>
    </div>

    <section className="roadmap-section">
      <div className="roadmap-heading">
        <div><h3>Módulos disponibles</h3><p>Puedes abrir las secciones para las que tienes permiso.</p></div>
        <span className="roadmap-legend available">Operativos</span>
      </div>
      <div className="roadmap-available-groups">
        {available.map(group=><div className="roadmap-available-group" key={group.id}>
          <h4>{group.label}</h4>
          <div className="roadmap-available-items">
            {group.items.map(item=><button key={item.route} type="button" onClick={()=>onNavigate(item.route)} aria-label={'Abrir '+item.label}>
              <span className="roadmap-open-icon" aria-hidden="true">↗</span><span>{item.label}</span>
            </button>)}
          </div>
        </div>)}
      </div>
    </section>

    <section className="roadmap-section">
      <div className="roadmap-heading">
        <div><h3>Finanzas y módulos próximos</h3>
          <p>Estas fichas muestran el avance del producto. Puedes explorar su aspecto en una <strong>demo con datos ficticios</strong>, sin activar operaciones en Render.</p>
        </div>
      </div>
      <div className="roadmap-filters">
        <label htmlFor="roadmap-search">Buscar función
          <input id="roadmap-search" type="search" placeholder="Contabilidad, factura, planillas..."
            value={query} onChange={event=>setQuery(event.target.value)}/>
        </label>
        <label htmlFor="roadmap-status">Estado de desarrollo
          <select id="roadmap-status" value={status}
            onChange={event=>setStatus(event.target.value as 'all'|RoadmapStatus)}>
            {STATUS_OPTIONS.map(item=><option key={item.value} value={item.value}>{item.label}</option>)}
          </select>
        </label>
      </div>
      <p className="roadmap-result-count" role="status">{pending} funciones encontradas</p>
      {planned.map(group=><div className="roadmap-pending-group" key={group.id}>
        <h4>{group.title}</h4>
        <div className="roadmap-pending-grid">
          {group.modules.map(module=>{
            const meta=roadmapStatus[module.status];
            const open=expanded===module.id;
            return <article key={module.id} className={'roadmap-module-card roadmap-'+module.status}>
              <div className="roadmap-card-top">
                <span className="roadmap-lock-icon" aria-hidden="true">○</span>
                <span className={'roadmap-state roadmap-state-'+module.status}>{meta.short}</span>
              </div>
              <h5>{module.title}</h5>
              <p>{module.summary}</p>
              <div className="roadmap-card-actions">
                <button className="roadmap-demo-button" type="button"
                  onClick={()=>onOpenDemo(module.id)} aria-label={'Explorar demo de '+module.title}>
                  Explorar demo
                </button>
                <button className="roadmap-details-button" type="button"
                  aria-expanded={open} aria-controls={'roadmap-detail-'+module.id}
                  onClick={()=>setExpanded(open?null:module.id)}>
                  {open?'Ocultar detalles':'Ver alcance previsto'}
                </button>
              </div>
              {open&&<div className="roadmap-details" id={'roadmap-detail-'+module.id}>
                <p>{meta.explanation}</p>
                <ul>{module.plannedFeatures.map(text=><li key={text}>{text}</li>)}</ul>
                <div className="roadmap-disabled-preview">
                  <button type="button" disabled aria-label={module.title+' no disponible'}>
                    No disponible en esta versión
                  </button>
                </div>
              </div>}
            </article>;
          })}
        </div>
      </div>)}
      {planned.length===0&&<div className="roadmap-empty">No hay funciones que coincidan con esos filtros.</div>}
    </section>
    <p className="roadmap-footer-note">
      La versión web conserva los módulos operativos actuales. La demo muestra datos de ejemplo,
      pero no habilita funciones financieras ni crea empresas reales. Los comprobantes y guías electrónicos
      requerirán configuración y validación fiscal; cada empresa necesitará sus datos aislados.
    </p>
  </div>;
}

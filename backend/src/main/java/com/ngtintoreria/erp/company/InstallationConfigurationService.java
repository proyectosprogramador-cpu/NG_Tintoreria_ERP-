package com.ngtintoreria.erp.company;

import com.ngtintoreria.erp.audit.AuditService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.regex.Pattern;

/**
 * Configuración de UNA instalación. No administra varias empresas reales,
 * no valida elegibilidad legal y no habilita módulos productivos.
 */
@Service
public class InstallationConfigurationService {
    private final JdbcTemplate db;
    private final AuditService audit;

    public InstallationConfigurationService(JdbcTemplate db,AuditService audit){
        this.db=db;this.audit=audit;
    }

    public record SettingsInput(
        Integer version,String installationKey,String taxRegime,String laborRegime,
        String accountingPlan,String taxEvidenceReference,String laborEvidenceReference,
        String openingBalancesReference,String configurationNotes
    ){}
    public record ReviewInput(Integer version){}

    private static String oneOf(String input,String name,Set<String> options){
        if(input==null)throw new IllegalArgumentException(name+" obligatorio");
        String s=input.trim().toUpperCase(Locale.ROOT);
        if(!options.contains(s))throw new IllegalArgumentException(name+" inválido");
        return s;
    }
    private static String optional(String input,int limit,String name){
        if(input==null||input.isBlank())return null;
        String v=input.trim();
        if(v.length()>limit)throw new IllegalArgumentException(name+" excede "+limit+" caracteres");
        return v;
    }
    private Map<String,Object> rowForUpdate(){
        return db.queryForMap("select * from erp_installation_configuration where id=1 for update");
    }

    public Map<String,Object> configuration(){
        return db.queryForMap("select * from erp_installation_configuration where id=1");
    }
    public List<Map<String,Object>> history(){
        return db.queryForList("""
          select version,actor,event,installation_key,tax_regime,
            labor_regime,accounting_plan,review_status,created_at
          from erp_configuration_history order by version desc limit 100
          """);
    }
    public List<Map<String,String>> moduleReadiness(){
        return List.of(
            Map.of("module","FINANCE","status","LOCKED","reason","Pendiente de saldos iniciales, revisión contable y aceptación operativa."),
            Map.of("module","TREASURY","status","LOCKED","reason","Pendiente de conciliación real, responsables y prueba de recuperación."),
            Map.of("module","RECEIVABLES_PAYABLES","status","LOCKED","reason","Pendiente de conciliación contable de auxiliares."),
            Map.of("module","LETTERS","status","LOCKED","reason","Títulos legales y flujos financieros pendientes de autorización."),
            Map.of("module","HR","status","LOCKED","reason","Pendiente de privacidad, controles de acceso y revisión laboral."),
            Map.of("module","PAYROLL","status","LOCKED","reason","No existen todavía cálculos laborales aprobados."),
            Map.of("module","SUNAT","status","LOCKED","reason","Sin credenciales, certificado, series ni validación tributaria.")
        );
    }
    private boolean identityReady(){
        List<Map<String,Object>> companies=db.queryForList("""
            select trade_name,legal_name,ruc,fiscal_address
            from company_profile order by updated_at desc limit 1
            """);
        if(companies.isEmpty())return false;
        Map<String,Object> c=companies.get(0);
        String trade=String.valueOf(c.getOrDefault("trade_name","")).trim();
        String legal=String.valueOf(c.getOrDefault("legal_name","")).trim();
        String ruc=String.valueOf(c.getOrDefault("ruc","")).trim();
        String address=String.valueOf(c.getOrDefault("fiscal_address","")).trim();
        return trade.length()>=3&&legal.length()>=3&&address.length()>=5
                &&Pattern.matches("[0-9]{11}",ruc)&&!ruc.matches("0{11}");
    }

    public Map<String,Object> readiness(){
        Map<String,Object> c=configuration();
        Map<String,Object> result=new LinkedHashMap<>();
        result.put("installationMode","SINGLE_COMPANY");
        result.put("identityEntered",identityReady());
        result.put("taxRegimeSelected",!"UNCONFIRMED".equals(c.get("tax_regime")));
        result.put("laborRegimeSelected",!"UNCONFIRMED".equals(c.get("labor_regime")));
        result.put("accountingPlanSelected",!"UNCONFIRMED".equals(c.get("accounting_plan")));
        result.put("taxEvidenceEntered",c.get("tax_evidence_reference")!=null);
        result.put("laborEvidenceEntered",c.get("labor_evidence_reference")!=null);
        result.put("openingBalancesReferenceEntered",c.get("opening_balances_reference")!=null);
        result.put("reviewStatus",c.get("review_status"));
        result.put("enabledModules",0);
        result.put("modules",moduleReadiness());
        result.put("warning","El perfil solo almacena declaraciones del administrador. No verifica regímenes en SUNAT, no activa Finanzas, RR.HH., Planillas ni emisión electrónica, y no habilita multiempresa.");
        return result;
    }

    private void historyRow(int version,String actor,String event,Map<String,Object> config){
        db.update("""
            insert into erp_configuration_history(version,actor,event,installation_key,
               tax_regime,labor_regime,accounting_plan,review_status)
            values(?,?,?,?,?,?,?,?)
            """,version,actor,event,config.get("installation_key"),
              config.get("tax_regime"),config.get("labor_regime"),
              config.get("accounting_plan"),config.get("review_status"));
    }

    @Transactional
    public Map<String,Object> update(SettingsInput data,String actor){
        if(data==null||data.version()==null)throw new IllegalArgumentException("Indique la versión de configuración");
        String key=optional(data.installationKey(),40,"Código de instalación");
        if(key==null)throw new IllegalArgumentException("Código de instalación obligatorio");
        key=key.toUpperCase(Locale.ROOT);
        if(!key.matches("[A-Z0-9_-]{4,40}"))
            throw new IllegalArgumentException("Código de instalación inválido");
        String tax=oneOf(data.taxRegime(),"Régimen tributario",Set.of("UNCONFIRMED","RMT","GENERAL","RER","OTHER"));
        String labor=oneOf(data.laborRegime(),"Régimen laboral",Set.of("UNCONFIRMED","GENERAL","MICRO","SMALL","OTHER"));
        String chart=oneOf(data.accountingPlan(),"Plan contable",Set.of("UNCONFIRMED","PCGE","CUSTOM"));
        String taxRef=optional(data.taxEvidenceReference(),160,"Sustento tributario");
        String laborRef=optional(data.laborEvidenceReference(),160,"Sustento laboral");
        String openingRef=optional(data.openingBalancesReference(),160,"Sustento de saldos iniciales");
        String notes=optional(data.configurationNotes(),500,"Observaciones");
        Map<String,Object> before=rowForUpdate();
        if(!Objects.equals(before.get("version"),data.version()))
            throw new IllegalArgumentException("La configuración fue actualizada por otro usuario. Actualice la pantalla.");
        int next=data.version()+1;
        db.update("""
            update erp_installation_configuration set installation_key=?,tax_regime=?,
              labor_regime=?,accounting_plan=?,tax_evidence_reference=?,
              labor_evidence_reference=?,opening_balances_reference=?,
              configuration_notes=?,review_status='DRAFT',
              review_requested_by=null,review_requested_at=null,
              updated_by=?,updated_at=now(),version=?
            where id=1 and version=?
            """,key,tax,labor,chart,taxRef,laborRef,openingRef,notes,actor,next,data.version());
        Map<String,Object> updated=configuration();
        historyRow(next,actor,"UPDATE",updated);
        audit.recordAs(actor,"UPDATE","INSTALLATION_CONFIG","1",
              "Configuración administrativa actualizada v"+next+" · "+key,true);
        return updated;
    }

    @Transactional
    public Map<String,Object> requestReview(ReviewInput input,String actor){
        if(input==null||input.version()==null)throw new IllegalArgumentException("Indique versión");
        Map<String,Object> c=rowForUpdate();
        if(!Objects.equals(input.version(),c.get("version")))
            throw new IllegalArgumentException("La configuración cambió; vuelva a consultarla");
        if("REVIEW_REQUESTED".equals(c.get("review_status")))return configuration();
        if(!identityReady())
            throw new IllegalArgumentException("Complete primero razón social, RUC y dirección de la empresa");
        if("UNCONFIRMED".equals(c.get("tax_regime"))||"UNCONFIRMED".equals(c.get("labor_regime"))
                ||"UNCONFIRMED".equals(c.get("accounting_plan")))
            throw new IllegalArgumentException("Indique regímenes propuestos y plan contable para revisión");
        if(c.get("tax_evidence_reference")==null||c.get("labor_evidence_reference")==null)
            throw new IllegalArgumentException("Registre las referencias de revisión tributaria y laboral");
        int next=input.version()+1;
        db.update("""
            update erp_installation_configuration
             set review_status='REVIEW_REQUESTED',review_requested_by=?,
               review_requested_at=now(),version=?,updated_by=?,updated_at=now()
             where id=1 and version=?
            """,actor,next,actor,input.version());
        Map<String,Object> updated=configuration();
        historyRow(next,actor,"REQUEST_REVIEW",updated);
        audit.recordAs(actor,"REQUEST_REVIEW","INSTALLATION_CONFIG","1",
              "Revisión solicitada. Módulos permanecen bloqueados.",true);
        return updated;
    }
}

package com.ngtintoreria.erp.company;

import com.ngtintoreria.erp.audit.AuditService;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.DefaultTransactionDefinition;

import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

@EnabledIfEnvironmentVariable(named="TRACEABILITY_TEST_DB_URL",matches=".+")
class InstallationConfigurationPostgresTest {
    private static final String SCHEMA="installation_qa_"+UUID.randomUUID().toString().replace("-","");
    private static JdbcTemplate db;
    private static DataSourceTransactionManager manager;
    private TransactionStatus tx;
    private InstallationConfigurationService configuration;

    @BeforeAll static void setupDatabase(){
        String jdbc=System.getenv("TRACEABILITY_TEST_DB_URL");
        String user=System.getenv().getOrDefault("TRACEABILITY_TEST_DB_USER","postgres");
        String password=System.getenv().getOrDefault("TRACEABILITY_TEST_DB_PASSWORD","");
        Flyway.configure().dataSource(jdbc,user,password).schemas(SCHEMA)
            .defaultSchema(SCHEMA).locations("classpath:db/migration").load().migrate();
        var ds=new DriverManagerDataSource(
            jdbc+(jdbc.contains("?")?"&":"?")+"currentSchema="+SCHEMA,user,password);
        db=new JdbcTemplate(ds);
        manager=new DataSourceTransactionManager(ds);
    }
    @AfterAll static void cleanup(){if(db!=null)db.execute("drop schema "+SCHEMA+" cascade");}
    @BeforeEach void setup(){
        tx=manager.getTransaction(new DefaultTransactionDefinition());
        configuration=new InstallationConfigurationService(db,mock(AuditService.class));
    }
    @AfterEach void rollback(){if(tx!=null)manager.rollback(tx);}
    private int version(){return (Integer)configuration.configuration().get("version");}
    private InstallationConfigurationService.SettingsInput settings(int expected){
        return new InstallationConfigurationService.SettingsInput(
            expected,"TINTORERIA_QA","RMT","GENERAL","PCGE",
            "Revisión tributaria ficticia QA","Revisión laboral ficticia QA",
            "Balance de apertura QA","Parámetros pendientes de conformidad externa"
        );
    }
    private void company(){
        db.update("""
            insert into company_profile(trade_name,legal_name,ruc,fiscal_address,updated_at)
            values(?,?,?,?,now())
            ""","Tintorería QA","Tintorería QA SAC","20123456789","Calle ficticia 120, Lima");
    }

    @Test void defaultIsSingleCompanyWithAllModulesAndFiscalIssuanceLocked(){
        Map<String,Object> initial=configuration.configuration();
        assertEquals(1,initial.get("version"));
        assertEquals("SINGLE_COMPANY",initial.get("tenant_mode"));
        assertEquals("UNCONFIRMED",initial.get("tax_regime"));
        assertEquals("LOCKED",initial.get("module_activation_status"));
        assertEquals("DISABLED",initial.get("payroll_calculation_status"));
        assertEquals("DISABLED",initial.get("fiscal_issuance_status"));
        Map<String,Object> readiness=configuration.readiness();
        assertEquals(false,readiness.get("identityEntered"));
        assertEquals(0,readiness.get("enabledModules"));
        @SuppressWarnings("unchecked")
        List<Map<String,String>> modules=(List<Map<String,String>>)readiness.get("modules");
        assertTrue(modules.size()>=6);
        assertTrue(modules.stream().allMatch(m->"LOCKED".equals(m.get("status"))));
    }

    @Test void updateVersionAuditsAndCannotClaimActivationOrMultiTenancy(){
        var first=configuration.update(settings(version()),"qa-admin");
        assertEquals(2,first.get("version"));
        assertEquals("TINTORERIA_QA",first.get("installation_key"));
        assertEquals("DRAFT",first.get("review_status"));
        assertEquals("LOCKED",first.get("module_activation_status"));
        assertEquals("SINGLE_COMPANY",first.get("tenant_mode"));
        assertEquals("DISABLED",first.get("fiscal_issuance_status"));
        assertEquals(1,configuration.history().size());
        assertEquals("UPDATE",configuration.history().get(0).get("event"));
        assertThrows(IllegalArgumentException.class,
            ()->configuration.update(settings(1),"qa-stale"));
        assertEquals(2,version());
    }

    @Test void reviewIsBlockedUntilIdentityAndReferencesAreAvailable(){
        configuration.update(settings(1),"qa-admin");
        assertThrows(IllegalArgumentException.class,()->configuration.requestReview(
             new InstallationConfigurationService.ReviewInput(2),"qa-admin"));
        assertEquals("DRAFT",configuration.configuration().get("review_status"));
        company();
        var submitted=configuration.requestReview(
             new InstallationConfigurationService.ReviewInput(2),"qa-admin");
        assertEquals("REVIEW_REQUESTED",submitted.get("review_status"));
        assertEquals(3,submitted.get("version"));
        assertEquals("LOCKED",submitted.get("module_activation_status"));
        assertEquals("DISABLED",submitted.get("payroll_calculation_status"));
        assertEquals(2,configuration.history().size());
        assertEquals(true,configuration.readiness().get("identityEntered"));
        assertEquals(0,configuration.readiness().get("enabledModules"));
        assertThrows(IllegalArgumentException.class,()->configuration.requestReview(
             new InstallationConfigurationService.ReviewInput(2),"qa-admin"));
    }

    @Test void editedAfterReviewResetsToDraftAndKeepsServicesLocked(){
        company();
        configuration.update(settings(1),"qa-admin");
        configuration.requestReview(new InstallationConfigurationService.ReviewInput(2),"qa-admin");
        var updated=configuration.update(new InstallationConfigurationService.SettingsInput(
            3,"NUEVA_QA","GENERAL","SMALL","PCGE",
            "Nueva revisión tributaria ficticia","Nueva revisión laboral ficticia",
            null,"Solo se actualizó la configuración del perfil"),"qa-admin");
        assertEquals("DRAFT",updated.get("review_status"));
        assertNull(updated.get("review_requested_by"));
        assertEquals("LOCKED",updated.get("module_activation_status"));
        assertEquals("DISABLED",updated.get("fiscal_issuance_status"));
        assertEquals(4,updated.get("version"));
    }

    @Test void invalidSettingsAndMissingEvidenceCannotBeUsedForReview(){
        assertThrows(IllegalArgumentException.class,()->configuration.update(
            new InstallationConfigurationService.SettingsInput(
                1,"a","GENERAL","GENERAL","PCGE",null,null,null,null),"qa"));
        assertThrows(IllegalArgumentException.class,()->configuration.update(
            new InstallationConfigurationService.SettingsInput(
                1,"INST_QA","UNKNOWN","GENERAL","PCGE",null,null,null,null),"qa"));
        company();
        configuration.update(new InstallationConfigurationService.SettingsInput(
            1,"INST_QA","RMT","GENERAL","PCGE",null,null,null,null),"qa");
        assertThrows(IllegalArgumentException.class,()->configuration.requestReview(
            new InstallationConfigurationService.ReviewInput(2),"qa"));
        assertEquals(1,configuration.history().size());
        assertEquals("DRAFT",configuration.configuration().get("review_status"));
    }
}

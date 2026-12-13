package com.ngtintoreria.erp.pilot;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ngtintoreria.erp.audit.AuditService;
import com.ngtintoreria.erp.systemhealth.SystemHealthController;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.DefaultTransactionDefinition;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

/** Comprueba selección de ciclo y acuerdo entre paneles en un esquema temporal. */
@EnabledIfEnvironmentVariable(named = "TRACEABILITY_TEST_DB_URL", matches = ".+")
class PilotReadinessPostgresTest {
    private static final String SCHEMA = "pilot_readiness_test_" + UUID.randomUUID().toString().replace("-", "");
    private static JdbcTemplate jdbc;
    private static DataSourceTransactionManager transactions;
    private TransactionStatus transaction;
    private PilotController pilot;
    private SystemHealthController health;
    @TempDir Path documents;

    @BeforeAll static void database() {
        String url = System.getenv("TRACEABILITY_TEST_DB_URL");
        String user = System.getenv().getOrDefault("TRACEABILITY_TEST_DB_USER", "postgres");
        String password = System.getenv().getOrDefault("TRACEABILITY_TEST_DB_PASSWORD", "");
        Flyway.configure().dataSource(url, user, password).schemas(SCHEMA).defaultSchema(SCHEMA)
                .locations("classpath:db/migration").load().migrate();
        DriverManagerDataSource source = new DriverManagerDataSource(
                url + (url.contains("?") ? "&" : "?") + "currentSchema=" + SCHEMA, user, password);
        jdbc = new JdbcTemplate(source);
        transactions = new DataSourceTransactionManager(source);
    }

    @AfterAll static void cleanup() {
        if (jdbc != null) jdbc.execute("drop schema " + SCHEMA + " cascade");
    }

    @BeforeEach void setup() {
        transaction = transactions.getTransaction(new DefaultTransactionDefinition());
        jdbc.update("delete from pilot_cycles");
        PilotReadinessService service = new PilotReadinessService(jdbc);
        AuditService audit = mock(AuditService.class);
        pilot = new PilotController(jdbc, audit, service);
        health = new SystemHealthController(jdbc, new ObjectMapper(), audit, service, new MockEnvironment(),
                documents.toString(), "independent-test-secret", "independent-test-password");
    }

    @AfterEach void rollback() {
        if (transaction != null) transactions.rollback(transaction);
    }

    @Test void bothViewsPreferTheOpenCycleEvenIfAClosedCycleIsNewer() {
        UUID active = cycle("ACTIVE", "IN_PROGRESS", 2);
        UUID closed = cycle("CLOSED-NEWER", "CLOSED", 0);
        check(active, true, "PASSED", "Prueba de recepción QA-001");
        check(active, true, "NOT_APPLICABLE", "No se opera la segunda sede en este ciclo");
        check(closed, true, "PENDING", null);

        Map<String, Object> summary = pilot.summary();
        Map<String, Object> systemPilot = systemPilot();
        assertEquals(active, map(summary.get("cycle")).get("id"));
        assertEquals(active, systemPilot.get("id"));
        assertEquals(true, summary.get("readyForGoLive"));
        assertEquals(true, systemPilot.get("ready"));
        assertEquals(2L, systemPilot.get("mandatoryDone"));
        assertEquals(1L, systemPilot.get("mandatoryPassed"));
        assertEquals(1L, systemPilot.get("mandatoryNotApplicable"));
    }

    @Test void bothViewsUseTheNewestClosedCycleWhenNoCycleIsOpen() {
        UUID old = cycle("CLOSED-OLD", "CLOSED", 2);
        UUID newest = cycle("CLOSED-RECENT", "CLOSED", 0);
        check(old, true, "PASSED", "Prueba anterior");
        assertEquals(newest, pilot.cycle().get("id"));
        assertEquals(newest, systemPilot().get("id"));
        assertEquals(false, pilot.summary().get("readyForGoLive"));
        assertEquals(false, systemPilot().get("ready"));
    }

    @Test void legacyEvidenceOptionalBlocksAndResolvedHighIncidentsHaveTheSameEffectInBothViews() {
        UUID active = cycle("ACTIVE", "IN_PROGRESS", 0);
        UUID mandatory = check(active, true, "PASSED", null);
        assertParity(false);
        assertEquals(1L, systemPilot().get("missingEvidenceCount"));

        jdbc.update("update pilot_checklist_items set evidence='Resultado y sustento QA-002' where id=?", mandatory);
        assertParity(true);
        UUID optional = check(active, false, "BLOCKED", null);
        assertParity(false);
        assertEquals(1L, systemPilot().get("blockedChecks"));
        jdbc.update("update pilot_checklist_items set status='PENDING' where id=?", optional);

        UUID incident = UUID.randomUUID();
        jdbc.update("""
                insert into pilot_incidents(id,cycle_id,incident_number,severity,status,module,title,description,reported_by)
                values(?,?,'INC-QA','HIGH','RESOLVED','Almacén','Revisar recepción','Corrección pendiente de verificación','qa')
                """, incident, active);
        assertParity(false);
        jdbc.update("update pilot_incidents set status='VERIFIED' where id=?", incident);
        assertParity(true);
    }

    @Test void anAbsentCycleDoesNotMakeTheIncidentCheckGreen() {
        Map<String, Object> calculated = map(health.summary().get("health"));
        Map<String, Object> systemPilot = map(calculated.get("pilot"));
        assertEquals(false, systemPilot.get("ready"));
        assertEquals(false, systemPilot.get("evaluated"));
        @SuppressWarnings("unchecked") List<Map<String, Object>> checks = (List<Map<String, Object>>) calculated.get("checks");
        assertEquals("BLOCK", checks.stream().filter(c -> "PILOT_INCIDENTS".equals(c.get("code"))).findFirst().orElseThrow().get("status"));
        Map<String, Object> storage = map(calculated.get("storage"));
        assertEquals(documents.toAbsolutePath().normalize().toString(), storage.get("root"));
        assertEquals("NOT_CHECKED", storage.get("persistenceVerification"));
    }

    private UUID cycle(String code, String status, int daysAgo) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into pilot_cycles(id,code,name,status,created_at) values(?,?,?,?,now() - (? * interval '1 day'))",
                id, code, "Ciclo " + code, status, daysAgo);
        return id;
    }

    private UUID check(UUID cycle, boolean mandatory, String status, String evidence) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                insert into pilot_checklist_items(id,cycle_id,area,title,mandatory,status,responsible,evidence,validated_by,validated_at)
                values(?,?,'QA',?,?,?,'Responsable QA',?,'qa',now())
                """, id, cycle, "Prueba " + id, mandatory, status, evidence);
        return id;
    }

    private void assertParity(boolean expected) {
        assertEquals(expected, pilot.summary().get("readyForGoLive"));
        assertEquals(expected, systemPilot().get("ready"));
    }

    private Map<String, Object> systemPilot() {
        return map(map(health.summary().get("health")).get("pilot"));
    }

    @SuppressWarnings("unchecked") private static Map<String, Object> map(Object value) {
        return (Map<String, Object>) value;
    }
}

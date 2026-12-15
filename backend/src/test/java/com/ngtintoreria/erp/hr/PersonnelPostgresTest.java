package com.ngtintoreria.erp.hr;

import com.ngtintoreria.erp.audit.AuditService;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.DefaultTransactionDefinition;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

@EnabledIfEnvironmentVariable(named="TRACEABILITY_TEST_DB_URL",matches=".+")
class PersonnelPostgresTest {
    private static final String SCHEMA="hr_qa_"+UUID.randomUUID().toString().replace("-","");
    private static JdbcTemplate db;
    private static DataSourceTransactionManager txManager;
    private TransactionStatus tx;
    private PersonnelService hr;
    private UUID positionId,shiftId;
    private static final LocalDate DAY=LocalDate.of(2026,12,13);

    @BeforeAll static void database(){
        String url=System.getenv("TRACEABILITY_TEST_DB_URL");
        String user=System.getenv().getOrDefault("TRACEABILITY_TEST_DB_USER","postgres");
        String pass=System.getenv().getOrDefault("TRACEABILITY_TEST_DB_PASSWORD","");
        Flyway.configure().dataSource(url,user,pass).schemas(SCHEMA).defaultSchema(SCHEMA)
                .locations("classpath:db/migration").load().migrate();
        var ds=new DriverManagerDataSource(url+(url.contains("?")?"&":"?")+"currentSchema="+SCHEMA,user,pass);
        db=new JdbcTemplate(ds);
        txManager=new DataSourceTransactionManager(ds);
    }
    @AfterAll static void cleanup(){if(db!=null)db.execute("drop schema "+SCHEMA+" cascade");}
    @BeforeEach void setup(){
        tx=txManager.getTransaction(new DefaultTransactionDefinition());
        hr=new PersonnelService(db,mock(AuditService.class));
        positionId=(UUID)hr.createPosition(
            new PersonnelService.PositionInput("QA-OP","Operador de máquinas","Producción"),"qa").get("id");
        shiftId=(UUID)hr.createShift(
            new PersonnelService.ShiftInput("QA-T1","Turno mañana",
                LocalTime.of(8,0),LocalTime.of(17,0),60),"qa").get("id");
    }
    @AfterEach void rollback(){if(tx!=null)txManager.rollback(tx);}
    private UUID employee(String doc){
        return (UUID)hr.createEmployee(
            new PersonnelService.EmployeeInput("DNI",doc,"Persona QA","Ejemplo",
                positionId,DAY,null,null,null),"qa").get("id");
    }
    private UUID contract(UUID employee){
        return (UUID)hr.createContract(
            new PersonnelService.ContractInput(employee,DAY,DAY.plusMonths(12),
                "FIXED_TERM",shiftId,"Contrato ficticio sin planilla"),"qa").get("id");
    }

    @Test void createsEmployeeAndKeepsPrivateFieldsBehindHrOnlyService(){
        UUID id=employee("10000001");
        assertEquals(1,hr.employees().size());
        Map<String,Object> record=hr.employees().get(0);
        assertEquals("10000001",record.get("document_number"));
        assertEquals("Operador de máquinas",record.get("position_name"));
        assertEquals("ACTIVE",record.get("status"));
        assertEquals(id,record.get("id"));
        assertEquals(0,db.queryForObject("select count(*) from hr_contracts",Integer.class));
        assertEquals(0,db.queryForObject("select count(*) from fin_entries",Integer.class),
                "Solo registrar personal no debe generar asientos");
    }

    @Test void validatesDocumentCodesEmailsAndDuplicateDocument(){
        employee("10000002");
        assertThrows(IllegalArgumentException.class,()->hr.createEmployee(
            new PersonnelService.EmployeeInput("DNI","123","Persona QA","Ejemplo",
              positionId,DAY,null,null,null),"qa"));
        assertThrows(IllegalArgumentException.class,()->hr.createEmployee(
            new PersonnelService.EmployeeInput("DNI","10000003","Persona QA","Ejemplo",
              positionId,DAY,"no-es-email",null,null),"qa"));
        // La unicidad se prueba al final: un error de PostgreSQL marca como
        // abortada la transacción del caso, lo cual no debe ocultar las otras validaciones.
        assertThrows(org.springframework.dao.DataIntegrityViolationException.class,()->
            employee("10000002"));
    }

    @Test void contractUniqueActiveHistoryAndDeactivationRules(){
        UUID employee=employee("10000004");
        UUID contract=contract(employee);
        assertEquals(1,hr.contracts().size());
        assertThrows(IllegalArgumentException.class,()->contract(employee));
        assertThrows(IllegalArgumentException.class,()->hr.deactivateEmployee(employee,"qa"));
        assertEquals("CLOSED",hr.closeContract(contract,"qa").get("status"));
        assertEquals("CLOSED",hr.closeContract(contract,"qa").get("status"));
        assertEquals("INACTIVE",hr.deactivateEmployee(employee,"qa").get("status"));
        assertThrows(IllegalArgumentException.class,()->contract(employee));
        assertEquals(0,db.queryForObject("select count(*) from hr_contracts where status='ACTIVE'",Integer.class));
    }

    @Test void registersAttendanceByDayAndRejectsDuplicateOrIncompletePresent(){
        UUID employee=employee("10000005");
        assertThrows(IllegalArgumentException.class,()->hr.recordAttendance(
            new PersonnelService.AttendanceInput(employee,DAY,shiftId,"PRESENT",
                null,null,null),"qa"));
        Map<String,Object> a=hr.recordAttendance(
            new PersonnelService.AttendanceInput(employee,DAY,shiftId,"PRESENT",
               LocalTime.of(8,3),LocalTime.of(16,59),"Turno simulado"),"qa");
        assertEquals("PRESENT",a.get("attendance_status"));
        assertEquals(1,hr.attendance(DAY,DAY).size());
        assertThrows(org.springframework.dao.DataIntegrityViolationException.class,()->hr.recordAttendance(
            new PersonnelService.AttendanceInput(employee,DAY,null,"ABSENT",
                null,null,"Duplicado"),"qa"));
    }

    @Test void incidentReviewNeedsEvidenceAndCannotBeChangedAfterDecision(){
        UUID employee=employee("10000006");
        UUID incidentId=(UUID)hr.reportIncident(
            new PersonnelService.IncidentInput(employee,DAY,"LATE",25,
                "Ingreso tardío registrado en prueba ficticia"),"qa").get("id");
        assertEquals("REPORTED",hr.incidents(DAY,DAY).get(0).get("status"));
        assertThrows(IllegalArgumentException.class,()->hr.reviewIncident(incidentId,
            new PersonnelService.IncidentReviewInput("APPROVED","ok"),"qa"));
        assertEquals("APPROVED",hr.reviewIncident(incidentId,
            new PersonnelService.IncidentReviewInput("APPROVED","Revisión sustentada por jefatura"),"qa").get("status"));
        assertThrows(IllegalArgumentException.class,()->hr.reviewIncident(incidentId,
            new PersonnelService.IncidentReviewInput("REJECTED","Cambio de decisión posterior"),"qa"));
        assertEquals(1,hr.incidents(DAY,DAY).size());
        assertEquals(0,db.queryForObject("select count(*) from fin_entries",Integer.class));
    }

    @Test void rejectsUnknownEmployeeAndInvalidShiftOrContractDate(){
        UUID employee=employee("10000007");
        assertThrows(IllegalArgumentException.class,()->hr.createContract(
            new PersonnelService.ContractInput(employee,DAY.minusDays(2),null,
                "INDEFINITE",shiftId,null),"qa"));
        assertThrows(IllegalArgumentException.class,()->hr.createContract(
            new PersonnelService.ContractInput(employee,DAY,DAY.minusDays(1),
                "FIXED_TERM",shiftId,null),"qa"));
        assertThrows(IllegalArgumentException.class,()->hr.createShift(
            new PersonnelService.ShiftInput("BAD","Turno malo",
                LocalTime.of(8,0),LocalTime.of(8,0),60),"qa"));
        assertThrows(NoSuchElementException.class,()->hr.reportIncident(
            new PersonnelService.IncidentInput(UUID.randomUUID(),DAY,
                "ABSENCE",null,"Incidencia sin empleado"),"qa"));
    }
}

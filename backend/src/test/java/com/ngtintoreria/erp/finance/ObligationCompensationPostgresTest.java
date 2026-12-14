package com.ngtintoreria.erp.finance;

import com.ngtintoreria.erp.audit.AuditService;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.DefaultTransactionDefinition;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

/** V36: pruebas reales sobre PostgreSQL temporal, sin usar la base de Render. */
@EnabledIfEnvironmentVariable(named="TRACEABILITY_TEST_DB_URL",matches=".+")
class ObligationCompensationPostgresTest {
    private static final String SCHEMA="finance_comp_qa_"+UUID.randomUUID().toString().replace("-","");
    private static JdbcTemplate db;
    private static DataSourceTransactionManager transactionManager;
    private TransactionStatus tx;
    private ObligationService obligations;
    private ObligationCompensationService compensation;
    private FinanceService finance;
    private UUID client,supplier,arAccount,apAccount,cashAccount,offsetAccount,wallet;
    private final LocalDate day=LocalDate.of(2026,12,13);

    @BeforeAll static void database(){
        String url=System.getenv("TRACEABILITY_TEST_DB_URL");
        String username=System.getenv().getOrDefault("TRACEABILITY_TEST_DB_USER","postgres");
        String pass=System.getenv().getOrDefault("TRACEABILITY_TEST_DB_PASSWORD","");
        Flyway.configure().dataSource(url,username,pass)
           .schemas(SCHEMA).defaultSchema(SCHEMA).locations("classpath:db/migration").load().migrate();
        DriverManagerDataSource source=new DriverManagerDataSource(
           url+(url.contains("?")?"&":"?")+"currentSchema="+SCHEMA,username,pass);
        db=new JdbcTemplate(source);
        transactionManager=new DataSourceTransactionManager(source);
    }
    @AfterAll static void cleanup(){if(db!=null)db.execute("drop schema "+SCHEMA+" cascade");}
    @BeforeEach void setup(){
        tx=transactionManager.getTransaction(new DefaultTransactionDefinition());
        AuditService audit=mock(AuditService.class);
        finance=new FinanceService(db,audit);
        obligations=new ObligationService(db,finance,audit);
        compensation=new ObligationCompensationService(db,finance,obligations,audit);
        client=UUID.randomUUID();supplier=UUID.randomUUID();
        db.update("insert into clients(id,document_number,name,created_at,updated_at) values(?,?,?,now(),now())",
                  client,"20000000121","Cliente prueba");
        db.update("insert into suppliers(id,ruc,name,created_at,updated_at) values(?,?,?,now(),now())",
                  supplier,"20000000421","Proveedor prueba");
        arAccount=account("121COMP","ASSET");
        apAccount=account("421COMP","LIABILITY");
        cashAccount=account("101COMP","ASSET");
        offsetAccount=account("501COMP","EQUITY");
        finance.openPeriod(new FinanceService.PeriodInput(2026,12),"qa");
        wallet=(UUID)finance.createWallet(new FinanceService.WalletInput(
                  "CAJACOMP","Caja pruebas","CASH",cashAccount,null,null),"qa").get("id");
    }
    @AfterEach void rollback(){if(tx!=null)transactionManager.rollback(tx);}
    private UUID account(String code,String kind){
        return (UUID)finance.createAccount(new FinanceService.AccountInput(code,code,kind),"qa").get("id");
    }
    private BigDecimal number(Object n){return new BigDecimal(String.valueOf(n));}
    private BigDecimal balance(){
        return number(finance.wallets().get(0).get("balance"));
    }
    private UUID debt(String side,String key,BigDecimal total){
        return (UUID)obligations.create(side,new ObligationService.CreateInput(
          "AR".equals(side)?client:supplier,"INTERNAL","INTERNAL",key,
          "AR".equals(side)?arAccount:apAccount,null,null,
          day,day.plusDays(30),total,"Prueba sin comprobante SUNAT"),"qa").get("id");
    }
    @SuppressWarnings("unchecked")
    private Map<String,Object> firstAllocation(String kind,UUID id){
        return ((List<Map<String,Object>>)obligations.detail(kind,id).get("allocations")).get(0);
    }
    private ObligationCompensationService.CompensationInput form(String key){
        return new ObligationCompensationService.CompensationInput(
            day,"Error de aplicación; devolución verificada","SUSTENTO-QA-00001",key,true);
    }

    @Test void compensatingReceivableRestoresDebtAndCreatesInverseTreasuryEntryWithoutDeletingHistory(){
        UUID id=debt("AR","AR-COMP-QA",new BigDecimal("25.00"));
        obligations.settle("AR",id,new ObligationService.SettleInput(
            wallet,day,new BigDecimal("10.00"),"comp-ar-pay-01"),"qa");
        obligations.settle("AR",id,new ObligationService.SettleInput(
            wallet,day,new BigDecimal("15.00"),"comp-ar-pay-02"),"qa");
        Map<String,Object> before=obligations.detail("AR",id);
        assertEquals("PAID",before.get("payment_status"));
        // El orden de dos aplicaciones con la misma marca de tiempo no es determinista.
        // Compensamos específicamente la aplicación de S/ 10, no la primera UUID.
        @SuppressWarnings("unchecked") List<Map<String,Object>> registered=
            (List<Map<String,Object>>)before.get("allocations");
        UUID allocation=(UUID)registered.stream()
            .filter(x->number(x.get("amount")).compareTo(new BigDecimal("10.00"))==0)
            .findFirst().orElseThrow().get("id");
        Map<String,Object> after=compensation.compensate("AR",id,allocation,form("comp-ar-rev-01"),"qa");
        assertEquals("PARTIAL",after.get("payment_status"));
        assertEquals(0,number(after.get("outstanding")).compareTo(new BigDecimal("10.00")));
        assertEquals(0,balance().compareTo(new BigDecimal("15.00")));
        assertEquals(3,finance.entries().size());
        assertEquals(3,finance.movements().size());
        @SuppressWarnings("unchecked") List<Map<String,Object>> allocations=(List<Map<String,Object>>)after.get("allocations");
        assertEquals(2,allocations.size());
        Map<String,Object> compensated=allocations.stream()
            .filter(x->number(x.get("amount")).compareTo(new BigDecimal("10.00"))==0)
            .findFirst().orElseThrow();
        Map<String,Object> remaining=allocations.stream()
            .filter(x->number(x.get("amount")).compareTo(new BigDecimal("15.00"))==0)
            .findFirst().orElseThrow();
        assertEquals("COMPENSATED",compensated.get("allocation_status"));
        assertEquals("ACTIVE",remaining.get("allocation_status"));
        assertNotNull(compensated.get("compensating_movement_number"));
        assertEquals("SUSTENTO-QA-00001",compensated.get("evidence_reference"));
        assertEquals(1,db.queryForObject("select count(*) from fin_allocation_compensations",Integer.class));
        // Idempotencia: repetir no vuelve a mover dinero ni registrar contabilidad.
        Map<String,Object> retry=compensation.compensate("AR",id,allocation,form("comp-ar-rev-01"),"qa");
        assertEquals(0,number(retry.get("outstanding")).compareTo(new BigDecimal("10")));
        assertEquals(3,finance.entries().size());
        assertThrows(IllegalArgumentException.class,()->compensation.compensate("AR",id,allocation,
            new ObligationCompensationService.CompensationInput(
              day,"Motivo completamente diferente","SUSTENTO-QA-00001","comp-ar-rev-01",true),"qa"));
    }

    @Test void compensatingPayableReturnsFundsAndRestoresProviderBalance(){
        UUID id=debt("AP","AP-COMP-QA",new BigDecimal("40.00"));
        finance.recordMovement(new FinanceService.MovementInput(
           wallet,day,"IN",new BigDecimal("100.00"),"Fondeo ficticio","QA",
           offsetAccount,"comp-test-fund-01"),"qa");
        obligations.settle("AP",id,new ObligationService.SettleInput(
            wallet,day,new BigDecimal("40.00"),"comp-ap-pay-01"),"qa");
        UUID allocation=(UUID)firstAllocation("AP",id).get("id");
        assertEquals(0,balance().compareTo(new BigDecimal("60.00")));
        Map<String,Object> after=compensation.compensate("AP",id,allocation,form("comp-ap-rev-01"),"qa");
        assertEquals("OPEN",after.get("payment_status"));
        assertEquals(0,number(after.get("outstanding")).compareTo(new BigDecimal("40.00")));
        assertEquals(0,balance().compareTo(new BigDecimal("100.00")));
        assertEquals(3,finance.entries().size());
        assertEquals(3,finance.movements().size());
        @SuppressWarnings("unchecked") List<Map<String,Object>> applied=(List<Map<String,Object>>)after.get("allocations");
        assertEquals(1,applied.size());
        assertEquals("COMPENSATED",applied.get(0).get("allocation_status"));
    }

    @Test void insufficientRefundFundsAndClosedAccountingPeriodPreventCompensation(){
        UUID id=debt("AR","AR-COMP-INSUFFICIENT",new BigDecimal("20.00"));
        obligations.settle("AR",id,new ObligationService.SettleInput(
            wallet,day,new BigDecimal("20.00"),"comp-ar-02"),"qa");
        UUID allocation=(UUID)firstAllocation("AR",id).get("id");
        finance.recordMovement(new FinanceService.MovementInput(
            wallet,day,"OUT",new BigDecimal("20.00"),"Salida previa","QA",
            offsetAccount,"comp-ar-spend"),"qa");
        assertEquals(0,balance().compareTo(BigDecimal.ZERO));
        assertThrows(IllegalArgumentException.class,()->compensation.compensate(
            "AR",id,allocation,form("comp-rev-insufficient"),"qa"));
        assertEquals(2,finance.entries().size());
        assertEquals(0,db.queryForObject("select count(*) from fin_allocation_compensations",Integer.class));
        assertEquals("PAID",obligations.detail("AR",id).get("payment_status"));
        UUID period=(UUID)db.queryForObject("select id from fin_periods where fiscal_year=2026 and fiscal_month=12",UUID.class);
        finance.closePeriod(period,"qa");
        assertThrows(IllegalArgumentException.class,()->compensation.compensate(
            "AR",id,allocation,form("comp-rev-closed"),"qa"));
        assertEquals(0,db.queryForObject("select count(*) from fin_allocation_compensations",Integer.class));
    }

    @Test void rejectsMissingConfirmationOrEvidenceAndCompensationBeforeOriginalDate(){
        UUID id=debt("AR","AR-COMP-VALIDATION",new BigDecimal("10.00"));
        obligations.settle("AR",id,new ObligationService.SettleInput(
            wallet,day,new BigDecimal("10.00"),"comp-ar-validation"),"qa");
        UUID allocation=(UUID)firstAllocation("AR",id).get("id");
        assertThrows(IllegalArgumentException.class,()->compensation.compensate("AR",id,allocation,
            new ObligationCompensationService.CompensationInput(
                day,"Se corrigió un error de pago","SUSTENTO-QA-00002","comp-not-verified",false),"qa"));
        assertThrows(IllegalArgumentException.class,()->compensation.compensate("AR",id,allocation,
            new ObligationCompensationService.CompensationInput(
                day,"Se corrigió un error de pago","X","comp-no-evidence",true),"qa"));
        assertThrows(IllegalArgumentException.class,()->compensation.compensate("AR",id,allocation,
            new ObligationCompensationService.CompensationInput(
                day.minusDays(1),"Se corrigió un error de pago","SUSTENTO-QA-00002","comp-early",true),"qa"));
        assertThrows(NoSuchElementException.class,()->compensation.compensate("AP",id,allocation,
            form("comp-wrong-side"),"qa"));
        assertEquals(0,db.queryForObject("select count(*) from fin_allocation_compensations",Integer.class));
        assertEquals(1,finance.entries().size());
    }

    @Test void sameIdempotencyKeyCannotCompensateDifferentAllocations(){
        UUID id=debt("AR","AR-COMP-DUPKEY",new BigDecimal("20.00"));
        obligations.settle("AR",id,new ObligationService.SettleInput(
            wallet,day,new BigDecimal("10.00"),"comp-pay-key1"),"qa");
        obligations.settle("AR",id,new ObligationService.SettleInput(
            wallet,day,new BigDecimal("10.00"),"comp-pay-key2"),"qa");
        @SuppressWarnings("unchecked") List<Map<String,Object>> applied=(List<Map<String,Object>>)obligations.detail("AR",id).get("allocations");
        UUID one=(UUID)applied.get(0).get("id"),two=(UUID)applied.get(1).get("id");
        compensation.compensate("AR",id,one,form("comp-duplicate-key"),"qa");
        assertThrows(IllegalArgumentException.class,()->compensation.compensate("AR",id,two,
            form("comp-duplicate-key"),"qa"));
        assertEquals(1,db.queryForObject("select count(*) from fin_allocation_compensations",Integer.class));
        assertEquals(0,balance().compareTo(new BigDecimal("10.00")));
    }
}

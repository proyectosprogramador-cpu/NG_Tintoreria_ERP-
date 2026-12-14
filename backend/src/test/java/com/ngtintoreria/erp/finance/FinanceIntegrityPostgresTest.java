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

@EnabledIfEnvironmentVariable(named="TRACEABILITY_TEST_DB_URL",matches=".+")
class FinanceIntegrityPostgresTest {
    private static final String SCHEMA="fin_integrity_qa_"+UUID.randomUUID().toString().replace("-","");
    private static JdbcTemplate db;
    private static DataSourceTransactionManager transactions;
    private TransactionStatus tx;
    private FinanceService finance;
    private FinanceReconciliationService integrity;
    private ObligationService obligations;
    private final LocalDate dec=LocalDate.of(2026,12,13);
    private UUID cashAccount,revenueAccount,expenseAccount,receivableAccount,payableAccount,cashWallet;
    private UUID customerId,supplierId;

    @BeforeAll static void database(){
        String url=System.getenv("TRACEABILITY_TEST_DB_URL");
        String user=System.getenv().getOrDefault("TRACEABILITY_TEST_DB_USER","postgres");
        String pass=System.getenv().getOrDefault("TRACEABILITY_TEST_DB_PASSWORD","");
        Flyway.configure().dataSource(url,user,pass).schemas(SCHEMA).defaultSchema(SCHEMA)
            .locations("classpath:db/migration").load().migrate();
        DriverManagerDataSource ds=new DriverManagerDataSource(
            url+(url.contains("?")?"&":"?")+"currentSchema="+SCHEMA,user,pass);
        db=new JdbcTemplate(ds);
        transactions=new DataSourceTransactionManager(ds);
    }
    @AfterAll static void cleanup(){if(db!=null)db.execute("drop schema "+SCHEMA+" cascade");}
    @BeforeEach void setup(){
        tx=transactions.getTransaction(new DefaultTransactionDefinition());
        AuditService audit=mock(AuditService.class);
        finance=new FinanceService(db,audit);
        integrity=new FinanceReconciliationService(db);
        obligations=new ObligationService(db,finance,audit);
        cashAccount=account("101IN","ASSET");
        revenueAccount=account("701IN","REVENUE");
        expenseAccount=account("601IN","EXPENSE");
        receivableAccount=account("121IN","ASSET");
        payableAccount=account("421IN","LIABILITY");
        finance.openPeriod(new FinanceService.PeriodInput(2026,12),"qa");
        cashWallet=(UUID)finance.createWallet(
            new FinanceService.WalletInput("CAJAINT","Caja ficticia","CASH",cashAccount,null,null),"qa").get("id");
        customerId=UUID.randomUUID();
        supplierId=UUID.randomUUID();
        db.update("insert into clients(id,document_number,name,created_at,updated_at) values(?,?,?,now(),now())",
            customerId,"20000009001","Cliente ficticio");
        db.update("insert into suppliers(id,ruc,name,created_at,updated_at) values(?,?,?,now(),now())",
            supplierId,"20000009002","Proveedor ficticio");
    }
    @AfterEach void rollback(){if(tx!=null)transactions.rollback(tx);}

    private UUID account(String code,String kind){
        return (UUID)finance.createAccount(new FinanceService.AccountInput(code,code,kind),"qa").get("id");
    }
    private BigDecimal decimal(Object value){return new BigDecimal(String.valueOf(value));}
    private FinanceService.LineInput line(UUID account,String debit,String credit){
        return new FinanceService.LineInput(account,new BigDecimal(debit),new BigDecimal(credit),"QA");
    }
    private Map<String,Object> entry(LocalDate date){
        return finance.postJournal(new FinanceService.JournalInput(date,"Asiento manual inicial",
            List.of(line(cashAccount,"100.00","0"),line(revenueAccount,"0","100.00"))),"qa");
    }
    private UUID obligation(String side,String reference,BigDecimal amount){
        return (UUID)obligations.create(side,new ObligationService.CreateInput(
            "AR".equals(side)?customerId:supplierId,
            "INTERNAL","INTERNAL",reference,
            "AR".equals(side)?receivableAccount:payableAccount,
            null,null,dec,dec.plusDays(30),amount,"Prueba control interno"),"qa").get("id");
    }

    @Test void reversalKeepsOriginalAndCreatesExactlyOneMirroredEntry(){
        Map<String,Object> original=entry(dec);
        UUID id=(UUID)original.get("id");
        assertEquals("MANUAL",original.get("source_type"));
        Map<String,Object> reverse=finance.reverseManualEntry(id,
            new FinanceService.ReversalInput(dec,"Corrección del registro de prueba"),"qa");
        assertEquals(id,reverse.get("originalEntryId"));
        UUID reversalId=(UUID)reverse.get("reversalEntryId");
        Map<String,Object> newEntry=finance.entry(reversalId);
        assertEquals("REVERSAL",newEntry.get("source_type"));
        assertEquals(id,newEntry.get("source_id"));
        assertEquals(2,finance.entries().size());
        assertEquals(1,db.queryForObject("select count(*) from fin_entry_reversals where original_entry_id=?",Integer.class,id));
        @SuppressWarnings("unchecked") Map<String,Object> reverseInfo=
            (Map<String,Object>)finance.entry(id).get("reversal");
        assertEquals(reversalId,reverseInfo.get("reversal_entry_id"));
        @SuppressWarnings("unchecked") List<Map<String,Object>> originalLines=(List<Map<String,Object>>)finance.entry(id).get("lines");
        assertEquals(0,decimal(originalLines.get(0).get("debit")).compareTo(new BigDecimal("100")));
        @SuppressWarnings("unchecked") List<Map<String,Object>> reversalLines=(List<Map<String,Object>>)newEntry.get("lines");
        assertEquals(0,decimal(reversalLines.get(0).get("credit")).compareTo(new BigDecimal("100")));
        for(Map<String,Object> row:finance.trialBalance()) {
            assertEquals(0,decimal(row.get("balance")).compareTo(BigDecimal.ZERO));
        }
        assertThrows(IllegalArgumentException.class,()->finance.reverseManualEntry(id,
            new FinanceService.ReversalInput(dec,"Intento de segunda reversión"),"qa"));
        assertThrows(IllegalArgumentException.class,()->finance.reverseManualEntry(reversalId,
            new FinanceService.ReversalInput(dec,"Revertir reversión anterior"),"qa"));
        assertEquals(2,finance.entries().size());
    }

    @Test void reversalInLaterOpenPeriodWorksButClosedPeriodDoesNot(){
        UUID original=(UUID)entry(dec).get("id");
        UUID decPeriod=db.queryForObject(
            "select id from fin_periods where fiscal_year=2026 and fiscal_month=12",UUID.class);
        finance.closePeriod(decPeriod,"qa");
        assertThrows(IllegalArgumentException.class,()->finance.reverseManualEntry(original,
            new FinanceService.ReversalInput(dec,"Corrección dentro de período cerrado"),"qa"));
        finance.openPeriod(new FinanceService.PeriodInput(2027,1),"qa");
        assertThrows(IllegalArgumentException.class,()->finance.reverseManualEntry(original,
            new FinanceService.ReversalInput(dec.minusDays(1),"Motivo anterior al asiento"),"qa"));
        Map<String,Object> result=finance.reverseManualEntry(original,
            new FinanceService.ReversalInput(LocalDate.of(2027,1,5),"Ajuste autorizado de período anterior"),"qa");
        assertNotNull(result.get("reversalEntryId"));
    }

    @Test void treasuryEntriesCannotBeReversedWithoutCompensatingWalletTransaction(){
        finance.recordMovement(new FinanceService.MovementInput(
            cashWallet,dec,"IN",new BigDecimal("100.00"),"Ingreso QA","Cliente",
            revenueAccount,"QA-INTEGRITY-001"),"qa");
        UUID generated=(UUID)finance.entries().get(0).get("id");
        assertThrows(IllegalArgumentException.class,()->finance.reverseManualEntry(generated,
            new FinanceService.ReversalInput(dec,"Intento de reversión indebida"),"qa"));
        assertEquals(1,finance.movements().size());
        assertEquals(0,decimal(finance.wallets().get(0).get("balance"))
            .compareTo(new BigDecimal("100")));
    }

    @Test void reconciliationShowsMissingAccrualThenClosesGapAfterPostingAccrual(){
        UUID ar=obligation("AR","CONTROL-AR-001",new BigDecimal("25.00"));
        UUID ap=obligation("AP","CONTROL-AP-001",new BigDecimal("20.00"));
        Map<String,Object> initial=integrity.report();
        assertEquals(2L,initial.get("obligationMismatches"));
        assertEquals(0L,initial.get("walletMismatches"));
        finance.postJournal(new FinanceService.JournalInput(dec,"Devengo auxiliar AR QA",
            List.of(line(receivableAccount,"25.00","0"),line(revenueAccount,"0","25.00"))),"qa");
        finance.postJournal(new FinanceService.JournalInput(dec,"Devengo auxiliar AP QA",
            List.of(line(expenseAccount,"20.00","0"),line(payableAccount,"0","20.00"))),"qa");
        Map<String,Object> reconciled=integrity.report();
        assertEquals(0L,reconciled.get("obligationMismatches"));
        finance.recordMovement(new FinanceService.MovementInput(
            cashWallet,dec,"IN",new BigDecimal("30.00"),"Apertura caja QA","QA",
            revenueAccount,"QA-FUND-INTEGRITY"),"qa");
        obligations.settle("AR",ar,new ObligationService.SettleInput(
            cashWallet,dec,new BigDecimal("10.00"),"QA-AR-APPLY"),"qa");
        obligations.settle("AP",ap,new ObligationService.SettleInput(
            cashWallet,dec,new BigDecimal("7.00"),"QA-AP-APPLY"),"qa");
        Map<String,Object> after=integrity.report();
        assertEquals(0L,after.get("obligationMismatches"));
        assertEquals(0L,after.get("walletMismatches"));
        assertEquals(0,decimal(finance.wallets().get(0).get("balance")).compareTo(new BigDecimal("33.00")));
        @SuppressWarnings("unchecked") List<Map<String,Object>> aux=(List<Map<String,Object>>)after.get("obligations");
        assertEquals(2,aux.size());
        assertTrue(aux.stream().allMatch(x->Boolean.TRUE.equals(x.get("balanced"))));
    }

    @Test void diagnosticFlagsLedgerOnlyCashPostWithoutChangingBalance(){
        finance.recordMovement(new FinanceService.MovementInput(
            cashWallet,dec,"IN",new BigDecimal("20.00"),"Ingreso QA","QA",
            revenueAccount,"QA-FUND-SECOND"),"qa");
        assertEquals(0L,integrity.report().get("walletMismatches"));
        finance.postJournal(new FinanceService.JournalInput(dec,"Movimiento incorrecto solo mayor",
            List.of(line(cashAccount,"3.00","0"),line(revenueAccount,"0","3.00"))),"qa");
        Map<String,Object> diagnostic=integrity.report();
        assertEquals(1L,diagnostic.get("walletMismatches"));
        @SuppressWarnings("unchecked") List<Map<String,Object>> wallets=(List<Map<String,Object>>)diagnostic.get("wallets");
        assertEquals(0,decimal(wallets.get(0).get("difference")).compareTo(new BigDecimal("-3.00")));
        assertEquals(0,decimal(finance.wallets().get(0).get("balance")).compareTo(new BigDecimal("20")));
    }
}

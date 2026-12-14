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
class ObligationPostgresTest {
    private static final String SCHEMA="ar_ap_qa_"+UUID.randomUUID().toString().replace("-","");
    private static JdbcTemplate db;
    private static DataSourceTransactionManager tm;
    private TransactionStatus transaction;
    private ObligationService obligations;
    private FinanceService finance;
    private UUID client;
    private UUID supplier;
    private UUID receivableAccount;
    private UUID payableAccount;
    private UUID cashAccount;
    private UUID offsetAccount;
    private UUID cash;
    private static final LocalDate DATE=LocalDate.of(2026,12,13);

    @BeforeAll static void database(){
        String url=System.getenv("TRACEABILITY_TEST_DB_URL");
        String user=System.getenv().getOrDefault("TRACEABILITY_TEST_DB_USER","postgres");
        String pass=System.getenv().getOrDefault("TRACEABILITY_TEST_DB_PASSWORD","");
        Flyway.configure().dataSource(url,user,pass).schemas(SCHEMA).defaultSchema(SCHEMA)
                .locations("classpath:db/migration").load().migrate();
        var source=new DriverManagerDataSource(
                url+(url.contains("?")?"&":"?")+"currentSchema="+SCHEMA,user,pass);
        db=new JdbcTemplate(source);
        tm=new DataSourceTransactionManager(source);
    }
    @AfterAll static void teardownSchema(){if(db!=null)db.execute("drop schema "+SCHEMA+" cascade");}
    @BeforeEach void setup(){
        transaction=tm.getTransaction(new DefaultTransactionDefinition());
        var audit=mock(AuditService.class);
        finance=new FinanceService(db,audit);
        obligations=new ObligationService(db,finance,audit);
        client=UUID.randomUUID();
        supplier=UUID.randomUUID();
        db.update("insert into clients(id,document_number,name,created_at,updated_at) values(?,?,?,now(),now())",
                client,"20000000000","Cliente QA");
        db.update("insert into suppliers(id,ruc,name,created_at,updated_at) values(?,?,?,now(),now())",
                supplier,"20111111111","Proveedor QA");
        receivableAccount=account("121QA","ASSET");
        payableAccount=account("421QA","LIABILITY");
        cashAccount=account("101QA","ASSET");
        offsetAccount=account("591QA","EQUITY");
        finance.openPeriod(new FinanceService.PeriodInput(2026,12),"qa");
        cash=(UUID)finance.createWallet(
                new FinanceService.WalletInput("CAJAQA","Caja QA","CASH",cashAccount,null,null),"qa").get("id");
    }
    @AfterEach void rollback(){if(transaction!=null)tm.rollback(transaction);}
    private UUID account(String code,String kind){
        return (UUID)finance.createAccount(new FinanceService.AccountInput(code,code,kind),"qa").get("id");
    }
    private UUID create(String side,String source,String type,String reference,BigDecimal total){
        return (UUID)obligations.create(side,new ObligationService.CreateInput(
                "AR".equals(side)?client:supplier,source,type,reference,
                "AR".equals(side)?receivableAccount:payableAccount,
                null,null,DATE,DATE.plusDays(30),total,"QA - no fiscal"),"qa").get("id");
    }
    private UUID createAR(){
        return create("AR","SUNAT_REGISTERED","INVOICE","F001-000123",new BigDecimal("25.00"));
    }
    private UUID createAP(){
        return create("AP","SUNAT_REGISTERED","INVOICE","F001-000234",new BigDecimal("25.00"));
    }
    private BigDecimal number(Object x){return new BigDecimal(x.toString());}
    private BigDecimal walletBalance(){
        return number(finance.wallets().get(0).get("balance"));
    }
    @Test void manualExternalInvoiceRegistrationDoesNotIssueFiscalOrPostAccrual(){
        UUID id=createAR();
        var item=obligations.detail("AR",id);
        assertEquals(client,item.get("client_id"));
        assertEquals("SUNAT_REGISTERED",item.get("source_kind"));
        assertEquals("OPEN",item.get("payment_status"));
        assertEquals(0,number(item.get("outstanding")).compareTo(new BigDecimal("25.00")));
        assertEquals(0,finance.entries().size(),"Solo registrar deuda no debe contabilizar dos veces");
        assertEquals(0,obligations.detail("AR",id).get("allocations") instanceof List<?> l?l.size():-1);
        assertEquals(1,obligations.list("AR").size());
        assertEquals(0,obligations.list("AP").size());
        assertEquals(0,number(obligations.summary("AR").get("outstanding")).compareTo(new BigDecimal("25")));
    }
    @Test void duplicateReferenceAndWrongCounterpartyAreRejected(){
        createAR();
        assertThrows(IllegalArgumentException.class,()->obligations.create("AR",
            new ObligationService.CreateInput(supplier,"INTERNAL","INTERNAL","QA-77",
                receivableAccount,null,null,DATE,DATE.plusDays(1),BigDecimal.TEN,null),"qa"));
        assertThrows(IllegalArgumentException.class,()->obligations.create("AP",
            new ObligationService.CreateInput(supplier,"INTERNAL","INTERNAL","QA-78",
                receivableAccount,null,null,DATE,DATE.plusDays(1),BigDecimal.TEN,null),"qa"));
        assertThrows(IllegalArgumentException.class,()->obligations.create("AR",
            new ObligationService.CreateInput(client,"INTERNAL","INTERNAL","QA-78",
                receivableAccount,UUID.randomUUID(),null,DATE,DATE.plusDays(1),BigDecimal.TEN,null),"qa"));
        // La restricción única de PostgreSQL aborta la transacción del test;
        // probarla al final permite verificar antes los errores de dominio.
        assertThrows(org.springframework.dao.DataIntegrityViolationException.class,()->createAR());
    }
    @Test void cannotTreatInternalDocumentAsSunatOrHaveNegativeAmount(){
        assertThrows(IllegalArgumentException.class,()->obligations.create("AR",
           new ObligationService.CreateInput(client,"SUNAT_REGISTERED","INTERNAL","INT-01",
                   receivableAccount,null,null,DATE,DATE,BigDecimal.ONE,null),"qa"));
        assertThrows(IllegalArgumentException.class,()->obligations.create("AR",
           new ObligationService.CreateInput(client,"OPENING","OPENING","SALDO-INICIAL",
                   receivableAccount,null,null,DATE,DATE,new BigDecimal("-2"),null),"qa"));
        assertThrows(IllegalArgumentException.class,()->obligations.create("AR",
           new ObligationService.CreateInput(client,"OPENING","OPENING","SALDO-INICIAL",
                   receivableAccount,null,null,DATE,DATE,new BigDecimal("2.123"),null),"qa"));
    }
    @Test void partialReceiptsAreIdempotentAndDoNotOverpay(){
        UUID id=createAR();
        var first=new ObligationService.SettleInput(cash,DATE,new BigDecimal("10.00"),"AR-QA-1");
        var result=obligations.settle("AR",id,first,"qa");
        assertEquals("PARTIAL",result.get("payment_status"));
        assertEquals(0,number(result.get("outstanding")).compareTo(new BigDecimal("15")));
        assertEquals(1,finance.movements().size());
        assertEquals(1,finance.entries().size());
        obligations.settle("AR",id,first,"qa");
        assertEquals(1,finance.movements().size());
        assertThrows(IllegalArgumentException.class,()->obligations.settle("AR",id,
                new ObligationService.SettleInput(cash,DATE,new BigDecimal("11.00"),"AR-QA-1"),"qa"));
        assertThrows(IllegalArgumentException.class,()->obligations.settle("AR",id,
                new ObligationService.SettleInput(cash,DATE,new BigDecimal("16.00"),"AR-QA-2"),"qa"));
        assertEquals(1,finance.movements().size());
        var finalItem=obligations.settle("AR",id,
                new ObligationService.SettleInput(cash,DATE,new BigDecimal("15.00"),"AR-QA-3"),"qa");
        assertEquals("PAID",finalItem.get("payment_status"));
        assertEquals(0,number(finalItem.get("outstanding")).compareTo(BigDecimal.ZERO));
        assertEquals(2,finance.movements().size());
        assertEquals(2,finance.entries().size());
        assertEquals(0,walletBalance().compareTo(new BigDecimal("25")));
        assertThrows(IllegalArgumentException.class,()->obligations.settle("AR",id,
                new ObligationService.SettleInput(cash,DATE,BigDecimal.ONE,"AR-QA-4"),"qa"));
    }
    @Test void payableDisbursementChangesCashAndRemainsAuditable(){
        UUID id=createAP();
        finance.recordMovement(new FinanceService.MovementInput(cash,DATE,"IN",new BigDecimal("30.00"),
                "Fondo de caja QA","QA",offsetAccount,"FUND-QA"),"qa");
        var result=obligations.settle("AP",id,
                new ObligationService.SettleInput(cash,DATE,new BigDecimal("10.00"),"AP-QA-1"),"qa");
        assertEquals("PARTIAL",result.get("payment_status"));
        assertEquals(0,walletBalance().compareTo(new BigDecimal("20")));
        assertEquals(1,((List<?>)result.get("allocations")).size());
        assertEquals(2,finance.entries().size());
        assertThrows(IllegalArgumentException.class,()->obligations.settle("AP",id,
                new ObligationService.SettleInput(cash,DATE,new BigDecimal("16.00"),"AP-QA-2"),"qa"));
        assertEquals(0,number(obligations.detail("AP",id).get("outstanding"))
                .compareTo(new BigDecimal("15")));
    }
    @Test void closedPeriodPreventsSettlementAndLeavesDebtUnmodified(){
        UUID id=createAP();
        var periodId=(UUID)db.queryForObject("select id from fin_periods where fiscal_year=2026 and fiscal_month=12",UUID.class);
        finance.closePeriod(periodId,"qa");
        assertThrows(IllegalArgumentException.class,()->obligations.settle("AP",id,
                new ObligationService.SettleInput(cash,DATE,BigDecimal.ONE,"AP-QA-3"),"qa"));
        assertEquals(0,((List<?>)obligations.detail("AP",id).get("allocations")).size());
        assertEquals(0,number(obligations.detail("AP",id).get("applied")).compareTo(BigDecimal.ZERO));
    }
}

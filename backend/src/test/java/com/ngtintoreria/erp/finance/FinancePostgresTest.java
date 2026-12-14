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
import static org.mockito.Mockito.*;

/** Pruebas con PostgreSQL real, sin usar ni alterar la BD de Render. */
@EnabledIfEnvironmentVariable(named="TRACEABILITY_TEST_DB_URL",matches=".+")
class FinancePostgresTest {
    private static final String SCHEMA="finance_qa_"+UUID.randomUUID().toString().replace("-","");
    private static JdbcTemplate db;
    private static DataSourceTransactionManager tm;
    private TransactionStatus tx;
    private FinanceService service;
    private final LocalDate day=LocalDate.of(2026,12,13);

    @BeforeAll static void init(){
        String url=System.getenv("TRACEABILITY_TEST_DB_URL");
        String user=System.getenv().getOrDefault("TRACEABILITY_TEST_DB_USER","postgres");
        String pass=System.getenv().getOrDefault("TRACEABILITY_TEST_DB_PASSWORD","");
        Flyway.configure().dataSource(url,user,pass).schemas(SCHEMA).defaultSchema(SCHEMA)
                .locations("classpath:db/migration").load().migrate();
        var dataSource=new DriverManagerDataSource(
                url+(url.contains("?")?"&":"?")+"currentSchema="+SCHEMA,user,pass);
        db=new JdbcTemplate(dataSource);
        tm=new DataSourceTransactionManager(dataSource);
    }
    @AfterAll static void cleanup(){if(db!=null)db.execute("drop schema "+SCHEMA+" cascade");}
    @BeforeEach void before(){
        tx=tm.getTransaction(new DefaultTransactionDefinition());
        service=new FinanceService(db,mock(AuditService.class));
    }
    @AfterEach void after(){if(tx!=null)tm.rollback(tx);}
    private UUID account(String code,String kind){
        return (UUID)service.createAccount(new FinanceService.AccountInput(code,code,kind),"qa").get("id");
    }
    private UUID period(){
        return (UUID)service.openPeriod(new FinanceService.PeriodInput(2026,12),"qa").get("id");
    }
    @Test void accountingPostRequiresOpenPeriodAndEqualDebitsAndCredits(){
        UUID cash=account("101QA","ASSET"),revenue=account("701QA","REVENUE");
        var lines=List.of(new FinanceService.LineInput(cash,new BigDecimal("25.00"),BigDecimal.ZERO,"Debe"),
                new FinanceService.LineInput(revenue,BigDecimal.ZERO,new BigDecimal("25.00"),"Haber"));
        assertThrows(IllegalArgumentException.class,
                ()->service.postJournal(new FinanceService.JournalInput(day,"Apertura sin periodo",lines),"qa"));
        UUID p=period();
        var bad=List.of(lines.get(0),new FinanceService.LineInput(revenue,BigDecimal.ZERO,new BigDecimal("24.00"),"Haber"));
        assertThrows(IllegalArgumentException.class,
                ()->service.postJournal(new FinanceService.JournalInput(day,"Descuadrado",bad),"qa"));
        assertEquals(0,service.entries().size());
        var saved=service.postJournal(new FinanceService.JournalInput(day,"Asiento QA",lines),"qa");
        assertEquals(2,((List<?>)saved.get("lines")).size());
        assertEquals(0,new BigDecimal("25").compareTo(new BigDecimal(String.valueOf(service.trialBalance().get(0).get("debit")))));
        service.closePeriod(p,"qa");
        assertThrows(IllegalArgumentException.class,
                ()->service.postJournal(new FinanceService.JournalInput(day,"Posterior al cierre",lines),"qa"));
        assertEquals(1,service.entries().size());
    }
    @Test void treasuryMovementPostsExactlyOnceAndProtectsBalance(){
        UUID cash=account("101QB","ASSET"),offset=account("701QB","REVENUE"),period=period();
        UUID wallet=(UUID)service.createWallet(
            new FinanceService.WalletInput("CAJA-QA","Caja de prueba","CASH",cash,null,null),"qa").get("id");
        var deposit=new FinanceService.MovementInput(wallet,day,"IN",new BigDecimal("25.00"),
                "Ingreso de prueba","Cliente QA",offset,"qa-mov-001");
        Map<String,Object> first=service.recordMovement(deposit,"qa");
        Map<String,Object> retry=service.recordMovement(deposit,"qa");
        assertEquals(first.get("id"),retry.get("id"));
        assertEquals(1,service.movements().size());
        assertEquals(1,service.entries().size());
        assertEquals(0,new BigDecimal("25").compareTo((BigDecimal)service.wallets().get(0).get("balance")));
        var more=new FinanceService.MovementInput(wallet,day,"OUT",new BigDecimal("26.00"),
                "Exceso","Proveedor QA",offset,"qa-mov-002");
        assertThrows(IllegalArgumentException.class,()->service.recordMovement(more,"qa"));
        assertEquals(1,service.movements().size());
        assertThrows(IllegalArgumentException.class,()->service.recordMovement(
            new FinanceService.MovementInput(wallet,day,"IN",new BigDecimal("30.00"),
                "Ingreso de prueba","Cliente QA",offset,"qa-mov-001"),"qa"));
        service.closePeriod(period,"qa");
        assertThrows(IllegalArgumentException.class,()->service.recordMovement(
            new FinanceService.MovementInput(wallet,day,"IN",new BigDecimal("1.00"),
                "Periodo cerrado",null,offset,"qa-mov-003"),"qa"));
        assertEquals(1,service.movements().size());
    }
    @Test void bankAccountRequiresAssetAndOnlyKeepsLastFourDigits(){
        UUID expense=account("601QC","EXPENSE");
        assertThrows(IllegalArgumentException.class,()->service.createWallet(
            new FinanceService.WalletInput("BANK-QA","Banco","BANK",expense,"BANCO QA","1234"),"qa"));
        UUID asset=account("104QC","ASSET");
        var saved=service.createWallet(
            new FinanceService.WalletInput("BANK-QA","Banco QA","BANK",asset,"Banco ficticio","1234"),"qa");
        assertEquals("1234",saved.get("account_last_four"));
        assertEquals("BANK",saved.get("wallet_type"));
    }
}

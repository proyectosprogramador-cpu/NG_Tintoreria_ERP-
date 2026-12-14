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
class TreasuryOperationsPostgresTest {
    private static final String SCHEMA="treasury_qa_"+UUID.randomUUID().toString().replace("-","");
    private static JdbcTemplate db;
    private static DataSourceTransactionManager transactions;
    private TransactionStatus tx;
    private FinanceService finance;
    private TreasuryOperationsService operations;
    private UUID cash,bank,clearingAccount,periodId;
    private final LocalDate day=LocalDate.of(2026,12,13);

    @BeforeAll static void database(){
        String url=System.getenv("TRACEABILITY_TEST_DB_URL");
        String user=System.getenv().getOrDefault("TRACEABILITY_TEST_DB_USER","postgres");
        String pass=System.getenv().getOrDefault("TRACEABILITY_TEST_DB_PASSWORD","");
        Flyway.configure().dataSource(url,user,pass).schemas(SCHEMA).defaultSchema(SCHEMA)
                .locations("classpath:db/migration").load().migrate();
        var ds=new DriverManagerDataSource(url+(url.contains("?")?"&":"?")+"currentSchema="+SCHEMA,user,pass);
        db=new JdbcTemplate(ds);transactions=new DataSourceTransactionManager(ds);
    }
    @AfterAll static void cleanup(){if(db!=null)db.execute("drop schema "+SCHEMA+" cascade");}
    @BeforeEach void setup(){
        tx=transactions.getTransaction(new DefaultTransactionDefinition());
        var audit=mock(AuditService.class);
        finance=new FinanceService(db,audit);
        operations=new TreasuryOperationsService(db,finance,audit);
        UUID cashAccount=account("101TRF","ASSET"),bankAccount=account("104TRF","ASSET");
        clearingAccount=account("501TRF","EQUITY");
        periodId=(UUID)finance.openPeriod(new FinanceService.PeriodInput(2026,12),"qa").get("id");
        cash=(UUID)finance.createWallet(
                new FinanceService.WalletInput("CAJATR","Caja de prueba","CASH",cashAccount,null,null),"qa").get("id");
        bank=(UUID)finance.createWallet(
                new FinanceService.WalletInput("BCOTR","Banco de prueba","BANK",bankAccount,"Banco QA","2345"),"qa").get("id");
    }
    @AfterEach void rollback(){if(tx!=null)transactions.rollback(tx);}
    private UUID account(String code,String kind){
        return (UUID)finance.createAccount(new FinanceService.AccountInput(code,code,kind),"qa").get("id");
    }
    private BigDecimal number(Object value){return new BigDecimal(String.valueOf(value));}
    private BigDecimal walletBalance(UUID wallet){
        return finance.wallets().stream().filter(w->wallet.equals(w.get("id")))
            .map(w->number(w.get("balance"))).findFirst().orElseThrow();
    }
    private void fund(BigDecimal value){
        finance.recordMovement(new FinanceService.MovementInput(
                cash,day,"IN",value,"Fondo de apertura ficticio","QA",clearingAccount,
                "QA-FUND"),"qa");
    }
    private TreasuryOperationsService.TransferInput transfer(BigDecimal sum,String key){
        return new TreasuryOperationsService.TransferInput(
                cash,bank,day,sum,"Traslado entre cuentas QA",key);
    }

    @Test void transferHasOneBalancedEntryAndTwoMoneyMovementsWithoutCreatingIncome(){
        fund(new BigDecimal("100.00"));
        Map<String,Object> result=operations.transfer(transfer(new BigDecimal("30.00"),"TRFQA001"),"qa");
        assertEquals(0,number(result.get("amount")).compareTo(new BigDecimal("30")));
        assertEquals(0,walletBalance(cash).compareTo(new BigDecimal("70")));
        assertEquals(0,walletBalance(bank).compareTo(new BigDecimal("30")));
        assertEquals(2,finance.entries().size(),"Fondeo + una transferencia = dos asientos");
        assertEquals(3,finance.movements().size(),"Fondeo + entrada y salida de transferencia");
        UUID transferEntry=(UUID)result.get("entry_id");
        Map<String,Object> entry=finance.entry(transferEntry);
        assertEquals("TRANSFER",entry.get("source_type"));
        assertEquals(2,((List<?>)entry.get("lines")).size());
        assertEquals(2L,db.queryForObject("select count(*) from fin_money_movements where entry_id=?",
                Long.class,transferEntry));
        BigDecimal debit=db.queryForObject("select sum(debit) from fin_entry_lines where entry_id=?",
                BigDecimal.class,transferEntry);
        BigDecimal credit=db.queryForObject("select sum(credit) from fin_entry_lines where entry_id=?",
                BigDecimal.class,transferEntry);
        assertEquals(0,debit.compareTo(credit));
        assertEquals(0,debit.compareTo(new BigDecimal("30.00")));
        assertEquals(0,walletBalance(cash).add(walletBalance(bank)).compareTo(new BigDecimal("100")));
    }

    @Test void repeatUsesSameTransferWithoutPostingAnotherEntry(){
        fund(new BigDecimal("100.00"));
        var request=transfer(new BigDecimal("30.00"),"TRFQA002");
        var first=operations.transfer(request,"qa");
        var repeated=operations.transfer(request,"qa");
        assertEquals(first.get("id"),repeated.get("id"));
        assertEquals(1,operations.transfers().size());
        assertEquals(3,finance.movements().size());
        assertEquals(2,finance.entries().size());
        assertThrows(IllegalArgumentException.class,()->operations.transfer(
                transfer(new BigDecimal("31.00"),"TRFQA002"),"qa"));
        assertEquals(0,walletBalance(cash).compareTo(new BigDecimal("70")));
    }

    @Test void insufficientFundsAndClosedPeriodDoNotChangeEitherWallet(){
        fund(new BigDecimal("20.00"));
        assertThrows(IllegalArgumentException.class,()->operations.transfer(
                transfer(new BigDecimal("21.00"),"TRFQA003"),"qa"));
        assertEquals(0,operations.transfers().size());
        assertEquals(1,finance.entries().size());
        finance.closePeriod(periodId,"qa");
        assertThrows(IllegalArgumentException.class,()->operations.transfer(
                transfer(new BigDecimal("5.00"),"TRFQA004"),"qa"));
        assertEquals(0,operations.transfers().size());
        assertEquals(0,walletBalance(cash).compareTo(new BigDecimal("20")));
        assertEquals(0,walletBalance(bank).compareTo(BigDecimal.ZERO));
    }

    @Test void cashCountCapturesDifferenceWithoutChangingBooks(){
        fund(new BigDecimal("100.00"));
        var form=new TreasuryOperationsService.CountInput(
                cash,day,new BigDecimal("96.50"),"Faltante ficticio pendiente de investigación","ARQQA001");
        var original=operations.recordCashCount(form,"qa");
        var repeated=operations.recordCashCount(form,"qa");
        assertEquals(original.get("id"),repeated.get("id"));
        assertEquals(0,number(original.get("expected_amount")).compareTo(new BigDecimal("100")));
        assertEquals(0,number(original.get("counted_amount")).compareTo(new BigDecimal("96.50")));
        assertEquals(0,number(original.get("difference")).compareTo(new BigDecimal("-3.50")));
        assertEquals(1,operations.cashCounts().size());
        assertEquals(1,finance.movements().size());
        assertEquals(1,finance.entries().size());
        assertEquals(0,walletBalance(cash).compareTo(new BigDecimal("100")));
        assertThrows(IllegalArgumentException.class,()->operations.recordCashCount(
                new TreasuryOperationsService.CountInput(
                    cash,day,new BigDecimal("97"),"Otro valor","ARQQA001"),"qa"));
    }

    @Test void bankCannotHaveCashCountAndDifferenceRequiresNotes(){
        fund(new BigDecimal("10.00"));
        assertThrows(IllegalArgumentException.class,()->operations.recordCashCount(
                new TreasuryOperationsService.CountInput(
                    bank,day,BigDecimal.ZERO,null,"ARQQA002"),"qa"));
        assertThrows(IllegalArgumentException.class,()->operations.recordCashCount(
                new TreasuryOperationsService.CountInput(
                    cash,day,new BigDecimal("5.00"),null,"ARQQA003"),"qa"));
        assertEquals(0,operations.cashCounts().size());
        var exact=operations.recordCashCount(new TreasuryOperationsService.CountInput(
                cash,day,new BigDecimal("10.00"),null,"ARQQA004"),"qa");
        assertEquals(0,number(exact.get("difference")).compareTo(BigDecimal.ZERO));
    }
}

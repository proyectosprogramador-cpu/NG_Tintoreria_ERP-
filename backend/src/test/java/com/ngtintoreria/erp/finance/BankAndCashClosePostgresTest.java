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

/** V37 con base PostgreSQL real y esquema temporal; no toca Render. */
@EnabledIfEnvironmentVariable(named="TRACEABILITY_TEST_DB_URL",matches=".+")
class BankAndCashClosePostgresTest {
    private static final String SCHEMA="bank_close_qa_"+UUID.randomUUID().toString().replace("-","");
    private static JdbcTemplate db;
    private static DataSourceTransactionManager tm;
    private TransactionStatus tx;
    private BankReconciliationService bank;
    private CashDailyClosureService cashClose;
    private FinanceService finance;
    private TreasuryOperationsService treasury;
    private UUID bankWallet,cashWallet,otherBank,counterAccount;
    private static final LocalDate DATE=LocalDate.of(2026,12,13);

    @BeforeAll static void init(){
        String url=System.getenv("TRACEABILITY_TEST_DB_URL");
        String user=System.getenv().getOrDefault("TRACEABILITY_TEST_DB_USER","postgres");
        String password=System.getenv().getOrDefault("TRACEABILITY_TEST_DB_PASSWORD","");
        Flyway.configure().dataSource(url,user,password).schemas(SCHEMA).defaultSchema(SCHEMA)
                .locations("classpath:db/migration").load().migrate();
        var ds=new DriverManagerDataSource(url+(url.contains("?")?"&":"?")+"currentSchema="+SCHEMA,user,password);
        db=new JdbcTemplate(ds);tm=new DataSourceTransactionManager(ds);
    }
    @AfterAll static void cleanup(){if(db!=null)db.execute("drop schema "+SCHEMA+" cascade");}
    @BeforeEach void setup(){
        tx=tm.getTransaction(new DefaultTransactionDefinition());
        var audit=mock(AuditService.class);
        finance=new FinanceService(db,audit);
        bank=new BankReconciliationService(db,audit);
        cashClose=new CashDailyClosureService(db,audit);
        treasury=new TreasuryOperationsService(db,finance,audit);
        UUID cashAccount=account("101BC","ASSET"),
                bankAccount=account("104BC","ASSET"),
                bankAccount2=account("105BC","ASSET");
        counterAccount=account("501BC","EQUITY");
        finance.openPeriod(new FinanceService.PeriodInput(2026,12),"qa");
        cashWallet=(UUID)finance.createWallet(
            new FinanceService.WalletInput("CAJABC","Caja de prueba","CASH",cashAccount,null,null),"qa").get("id");
        bankWallet=(UUID)finance.createWallet(
            new FinanceService.WalletInput("BCOBC","Banco de prueba","BANK",bankAccount,"Banco QA","1111"),"qa").get("id");
        otherBank=(UUID)finance.createWallet(
            new FinanceService.WalletInput("OTROBC","Otro banco","BANK",bankAccount2,"Banco QA 2","2222"),"qa").get("id");
    }
    @AfterEach void tearDown(){if(tx!=null)tm.rollback(tx);}
    private UUID account(String code,String kind){
        return (UUID)finance.createAccount(new FinanceService.AccountInput(code,code,kind),"qa").get("id");
    }
    private BigDecimal number(Object n){return new BigDecimal(n.toString());}
    private UUID money(UUID wallet,LocalDate date,String direction,String value,String key){
        return (UUID)finance.recordMovement(new FinanceService.MovementInput(
            wallet,date,direction,new BigDecimal(value),"Movimiento QA "+key,"QA",
            counterAccount,key),"qa").get("id");
    }
    private BankReconciliationService.StatementInput statement(UUID wallet,String key,String opening,
            String closing,List<BankReconciliationService.BankLineInput> lines){
        return new BankReconciliationService.StatementInput(wallet,key,DATE.minusDays(3),DATE,
            new BigDecimal(opening),new BigDecimal(closing),lines);
    }
    private BankReconciliationService.BankLineInput line(String key,String direction,String amount){
        return new BankReconciliationService.BankLineInput(
            DATE,key,"Banco QA "+key,direction,new BigDecimal(amount));
    }
    @SuppressWarnings("unchecked")
    private UUID lineId(Map<String,Object> extract){
        return (UUID)((List<Map<String,Object>>)extract.get("lines")).get(0).get("id");
    }
    private UUID createStatement(UUID wallet,String key,String opening,String closing,
        BankReconciliationService.BankLineInput... lines){
        return (UUID)bank.create(statement(wallet,key,opening,closing,Arrays.asList(lines)),"qa").get("id");
    }
    private CashDailyClosureService.ClosureInput cashRequest(LocalDate date,String counted,String notes,String key){
        return new CashDailyClosureService.ClosureInput(cashWallet,date,new BigDecimal(counted),notes,key,true);
    }

    @Test void statementBalancesRequireExactArithmeticAndBankWallet(){
        assertThrows(IllegalArgumentException.class,()->bank.create(
            statement(bankWallet,"STAT-INVALID-1","100","105",List.of(line("MOV-1","IN","10"))),"qa"));
        assertThrows(IllegalArgumentException.class,()->bank.create(
            statement(cashWallet,"STAT-CASH","0","10",List.of(line("MOV-1","IN","10"))),"qa"));
        assertThrows(IllegalArgumentException.class,()->bank.create(
            statement(bankWallet,"STAT-DUP","0","20",List.of(line("MOV-1","IN","10"),
                        line("MOV-1","IN","10"))),"qa"));
        assertEquals(0,bank.statements().size());
        UUID id=createStatement(bankWallet,"STAT-OK","100","105",
            line("MOV-1","IN","10"),line("MOV-2","OUT","5"));
        assertEquals(2,bank.statement(id).get("lineCount"));
        assertEquals("OPEN",bank.statement(id).get("status"));
    }
    @Test void matchesBankLinesOneToOneWithoutChangingLedger(){
        UUID movement=money(bankWallet,DATE,"IN","25.00","BANK-MATCH-001");
        UUID id=createStatement(bankWallet,"STAT-MATCH-001","0","25",
            line("BANK-LINE-01","IN","25"));
        UUID lineId=lineId(bank.statement(id));
        assertEquals(1,bank.candidates(id,lineId).size());
        bank.match(id,lineId,new BankReconciliationService.MatchInput(movement),"qa");
        bank.match(id,lineId,new BankReconciliationService.MatchInput(movement),"qa"); // retry
        assertEquals(1L,bank.statement(id).get("matchedCount"));
        assertEquals(1,finance.entries().size());
        assertEquals(1,finance.movements().size());
        assertEquals("RECONCILED",bank.finish(id,"qa").get("status"));
        assertEquals("RECONCILED",bank.finish(id,"qa").get("status"));
        assertThrows(IllegalArgumentException.class,()->bank.match(
            id,lineId,new BankReconciliationService.MatchInput(movement),"qa"));
    }
    @Test void cannotFinishUnmatchedOrMatchWrongAmountDirectionOrOtherBank(){
        UUID matched=money(bankWallet,DATE,"IN","10","BANK-MOVE-001");
        UUID wrong=money(otherBank,DATE,"IN","15","BANK-OTHER-001");
        UUID id=createStatement(bankWallet,"STAT-NO-MATCH","0","20",line("BL-ONE","IN","20"));
        UUID lineId=lineId(bank.statement(id));
        assertThrows(IllegalArgumentException.class,()->bank.finish(id,"qa"));
        assertThrows(IllegalArgumentException.class,()->bank.match(id,lineId,
            new BankReconciliationService.MatchInput(matched),"qa"));
        assertThrows(IllegalArgumentException.class,()->bank.match(id,lineId,
            new BankReconciliationService.MatchInput(wrong),"qa"));
        assertEquals(0L,bank.statement(id).get("matchedCount"));
        assertEquals("OPEN",bank.statement(id).get("status"));
    }
    @Test void sameErpMovementCannotBeMatchedToTwoStatements(){
        UUID movement=money(bankWallet,DATE,"IN","30","BANK-UNIQUE-001");
        UUID a=createStatement(bankWallet,"STAT-UNIQUE-A","0","30",line("A-ONE","IN","30"));
        UUID b=createStatement(bankWallet,"STAT-UNIQUE-B","0","30",line("B-ONE","IN","30"));
        bank.match(a,lineId(bank.statement(a)),new BankReconciliationService.MatchInput(movement),"qa");
        assertThrows(IllegalArgumentException.class,()->bank.match(
            b,lineId(bank.statement(b)),new BankReconciliationService.MatchInput(movement),"qa"));
        assertEquals("OPEN",bank.statement(b).get("status"));
    }
    @Test void dailyCloseKeepsPhysicalDifferenceWithoutPostingAndBlocksRetroactiveCash(){
        money(cashWallet,DATE,"IN","100","CASH-CLOSE-001");
        var input=cashRequest(DATE,"96.50","Faltante ficticio sujeto a investigación","CLOSE-ONE");
        Map<String,Object> closed=cashClose.close(input,"qa");
        assertEquals(0,number(closed.get("expected_amount")).compareTo(new BigDecimal("100")));
        assertEquals(0,number(closed.get("difference")).compareTo(new BigDecimal("-3.50")));
        assertEquals(closed.get("id"),cashClose.close(input,"qa").get("id")); // retry
        assertEquals(1,cashClose.closures().size());
        assertEquals(1,finance.entries().size());
        assertThrows(IllegalArgumentException.class,()->money(cashWallet,DATE,"OUT","1","CASH-LATE"));
        assertThrows(IllegalArgumentException.class,()->treasury.transfer(
            new TreasuryOperationsService.TransferInput(cashWallet,bankWallet,DATE,
                new BigDecimal("5"),"Traspaso posterior al cierre","TRF-CLOSE-BLOCKED"),"qa"));
        assertEquals(1,finance.movements().size());
        assertEquals(0,number(finance.wallets().stream().filter(x->cashWallet.equals(x.get("id")))
            .findFirst().orElseThrow().get("balance")).compareTo(new BigDecimal("100")));
    }
    @Test void cannotCloseBankOrFutureDateOrWithoutExplanation(){
        money(cashWallet,DATE,"IN","10","CASH-CHECK-001");
        assertThrows(IllegalArgumentException.class,()->cashClose.close(
            new CashDailyClosureService.ClosureInput(bankWallet,DATE,new BigDecimal("10"),
                "","BANK-CLOSE",true),"qa"));
        assertThrows(IllegalArgumentException.class,()->cashClose.close(
            cashRequest(DATE,"9",null,"CLOSE-NO-NOTES"),"qa"));
        assertThrows(IllegalArgumentException.class,()->cashClose.close(
            cashRequest(DATE.plusDays(400),"10",null,"CLOSE-FUTURE"),"qa"));
        assertThrows(IllegalArgumentException.class,()->cashClose.close(
            new CashDailyClosureService.ClosureInput(cashWallet,DATE,new BigDecimal("10"),
                null,"CLOSE-NO-CONFIRM",false),"qa"));
        assertEquals(0,cashClose.closures().size());
    }
    @Test void closureKeysCannotBeReusedForDifferentAmounts(){
        money(cashWallet,DATE,"IN","20","CASH-IDEMP-001");
        cashClose.close(cashRequest(DATE,"20",null,"CLOSE-IDEMP"),"qa");
        assertThrows(IllegalArgumentException.class,()->cashClose.close(
            cashRequest(DATE,"19","Faltante QA explicado por supervisor","CLOSE-IDEMP"),"qa"));
        assertThrows(IllegalArgumentException.class,()->cashClose.close(
            cashRequest(DATE,"20",null,"CLOSE-DIFF-KEY"),"qa"));
        assertEquals(1,cashClose.closures().size());
    }
}

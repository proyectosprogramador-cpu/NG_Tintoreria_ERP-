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

/** V38: PostgreSQL real en esquema temporal; sin acceso a Render ni a SUNAT. */
@EnabledIfEnvironmentVariable(named="TRACEABILITY_TEST_DB_URL",matches=".+")
class FinanceLettersPostgresTest {
    private static final String SCHEMA="fin_letters_qa_"+UUID.randomUUID().toString().replace("-","");
    private static JdbcTemplate db;
    private static DataSourceTransactionManager tm;
    private TransactionStatus tx;
    private FinanceService finance;
    private ObligationService obligations;
    private ObligationCompensationService compensation;
    private FinanceLettersService letters;
    private UUID client,supplier,arAccount,apAccount,cashAccount,equityAccount,cashWallet;
    private static final LocalDate DAY=LocalDate.of(2026,12,13);

    @BeforeAll static void setupDatabase(){
        String url=System.getenv("TRACEABILITY_TEST_DB_URL");
        String user=System.getenv().getOrDefault("TRACEABILITY_TEST_DB_USER","postgres");
        String password=System.getenv().getOrDefault("TRACEABILITY_TEST_DB_PASSWORD","");
        Flyway.configure().dataSource(url,user,password)
          .schemas(SCHEMA).defaultSchema(SCHEMA).locations("classpath:db/migration").load().migrate();
        DriverManagerDataSource ds=new DriverManagerDataSource(
            url+(url.contains("?")?"&":"?")+"currentSchema="+SCHEMA,user,password);
        db=new JdbcTemplate(ds);tm=new DataSourceTransactionManager(ds);
    }
    @AfterAll static void cleanup(){if(db!=null)db.execute("drop schema "+SCHEMA+" cascade");}
    @BeforeEach void before(){
        tx=tm.getTransaction(new DefaultTransactionDefinition());
        AuditService audit=mock(AuditService.class);
        finance=new FinanceService(db,audit);
        obligations=new ObligationService(db,finance,audit);
        compensation=new ObligationCompensationService(db,finance,obligations,audit);
        letters=new FinanceLettersService(db,obligations,audit);
        client=UUID.randomUUID();supplier=UUID.randomUUID();
        db.update("insert into clients(id,document_number,name,created_at,updated_at) values(?,?,?,now(),now())",
            client,"20000001111","Cliente de letras QA");
        db.update("insert into suppliers(id,ruc,name,created_at,updated_at) values(?,?,?,now(),now())",
            supplier,"20000002222","Proveedor de letras QA");
        arAccount=account("121LT","ASSET");
        apAccount=account("421LT","LIABILITY");
        cashAccount=account("101LT","ASSET");
        equityAccount=account("501LT","EQUITY");
        finance.openPeriod(new FinanceService.PeriodInput(2026,12),"qa");
        cashWallet=(UUID)finance.createWallet(
            new FinanceService.WalletInput("CAJALT","Caja ficticia QA","CASH",cashAccount,null,null),"qa").get("id");
    }
    @AfterEach void rollback(){if(tx!=null)tm.rollback(tx);}
    private UUID account(String code,String kind){
        return (UUID)finance.createAccount(new FinanceService.AccountInput(code,code,kind),"qa").get("id");
    }
    private BigDecimal num(Object n){return new BigDecimal(String.valueOf(n));}
    private UUID debt(String side,String ref,String amount){
        return (UUID)obligations.create(side,new ObligationService.CreateInput(
            "AR".equals(side)?client:supplier,"INTERNAL","INTERNAL",ref,
            "AR".equals(side)?arAccount:apAccount,null,null,
            DAY,DAY.plusDays(30),new BigDecimal(amount),"Control de letras ficticias"),"qa").get("id");
    }
    private UUID newLetter(String side,UUID obligation,String principal){
        return (UUID)letters.create(side,new FinanceLettersService.CreateInput(
            obligation,DAY,DAY.plusDays(30),new BigDecimal(principal),"Letra interna de prueba","QA-CREATE-"+UUID.randomUUID()),"qa").get("id");
    }
    private FinanceLettersService.PayInput payment(String amount,String key){
        return new FinanceLettersService.PayInput(cashWallet,DAY,new BigDecimal(amount),key);
    }
    private BigDecimal balance(){
        return num(finance.wallets().get(0).get("balance"));
    }
    @Test void repeatedRegistrationWithSameKeyReturnsSameLetterWithoutReservingMoreDebt(){
        UUID obligation=debt("AR","CONTROL-IDEMP-LETTER","50");
        var input=new FinanceLettersService.CreateInput(obligation,DAY,DAY.plusDays(30),
            new BigDecimal("20"),"Registro interno","QA-CREATE-IDEMP");
        var original=letters.create("AR",input,"qa");
        var again=letters.create("AR",input,"qa");
        assertEquals(original.get("id"),again.get("id"));
        assertEquals(1,letters.list("AR").size());
        assertThrows(IllegalArgumentException.class,()->letters.create("AR",
            new FinanceLettersService.CreateInput(obligation,DAY,DAY.plusDays(30),
                new BigDecimal("21"),"Registro interno","QA-CREATE-IDEMP"),"qa"));
        UUID second=newLetter("AR",obligation,"30");
        assertNotNull(second);
        assertThrows(IllegalArgumentException.class,()->newLetter("AR",obligation,"1"));
        assertEquals(0,finance.entries().size());
    }

    @Test void letterReservesExistingReceivableAndPaymentUsesOnlyOneTreasuryEntry(){
        UUID obligation=debt("AR","CONTROL-CXC-001","25");
        UUID letterId=newLetter("AR",obligation,"25");
        assertEquals(0,finance.entries().size(),"La letra no debe crear nuevo devengo");
        assertEquals(0,num(obligations.detail("AR",obligation).get("outstanding"))
            .compareTo(new BigDecimal("25")));
        assertThrows(IllegalArgumentException.class,()->obligations.settle("AR",obligation,
            new ObligationService.SettleInput(cashWallet,DAY,BigDecimal.TEN,"QA-DIRECT-RESERVED"),"qa"));
        assertThrows(IllegalArgumentException.class,()->letters.pay("AR",letterId,
            payment("10","QA-EARLY-LETTER"),"qa"));
        letters.accept("AR",letterId,"qa");
        var partiallyPaid=letters.pay("AR",letterId,payment("10","QA-LETTER-001"),"qa");
        assertEquals("PARTIAL",partiallyPaid.get("effective_status"));
        assertEquals(0,num(partiallyPaid.get("remaining")).compareTo(new BigDecimal("15")));
        assertEquals(1,finance.entries().size());
        assertEquals(1,finance.movements().size());
        assertEquals(0,balance().compareTo(new BigDecimal("10")));
        assertEquals(0,num(obligations.detail("AR",obligation).get("outstanding"))
            .compareTo(new BigDecimal("15")));
        var paid=letters.pay("AR",letterId,payment("15","QA-LETTER-002"),"qa");
        assertEquals("PAID",paid.get("effective_status"));
        assertEquals(2,finance.entries().size(),"Solo dos asientos de cobro, sin deuda duplicada");
        assertEquals(2,finance.movements().size());
        assertEquals(0,balance().compareTo(new BigDecimal("25")));
        assertEquals("PAID",obligations.detail("AR",obligation).get("payment_status"));
        assertEquals(2,((List<?>)paid.get("payments")).size());
        assertThrows(IllegalArgumentException.class,()->letters.pay("AR",letterId,payment("1","QA-EXTRA"),"qa"));
    }

    @Test void partialLetterAndUnreservedDebtCanBothBeSettledIndependently(){
        UUID obligation=debt("AR","CONTROL-CXC-PART","50");
        UUID letterId=newLetter("AR",obligation,"30");
        assertThrows(IllegalArgumentException.class,()->newLetter("AR",obligation,"21"));
        obligations.settle("AR",obligation,new ObligationService.SettleInput(
            cashWallet,DAY,new BigDecimal("20"),"QA-FREE-20"),"qa");
        assertEquals(0,num(obligations.detail("AR",obligation).get("outstanding"))
            .compareTo(new BigDecimal("30")));
        assertThrows(IllegalArgumentException.class,()->obligations.settle("AR",obligation,
            new ObligationService.SettleInput(cashWallet,DAY,BigDecimal.ONE,"QA-NO-FREE"),"qa"));
        letters.accept("AR",letterId,"qa");
        letters.pay("AR",letterId,payment("30","QA-LETTER-30"),"qa");
        assertEquals("PAID",letters.detail("AR",letterId).get("effective_status"));
        assertEquals(0,num(obligations.detail("AR",obligation).get("outstanding"))
            .compareTo(BigDecimal.ZERO));
        assertEquals(2,finance.entries().size());
    }

    @Test void repeatedPaymentAndWrongKeyCannotDuplicateAccounting(){
        UUID obligation=debt("AR","CONTROL-RETRY","25");
        UUID letterId=newLetter("AR",obligation,"25");
        letters.accept("AR",letterId,"qa");
        var in=payment("10","QA-SAME-KEY");
        var result=letters.pay("AR",letterId,in,"qa");
        var retry=letters.pay("AR",letterId,in,"qa");
        assertEquals(result.get("id"),retry.get("id"));
        assertEquals(1,finance.entries().size());
        assertEquals(1,finance.movements().size());
        assertEquals(0,num(result.get("applied")).compareTo(new BigDecimal("10")));
        assertThrows(IllegalArgumentException.class,()->letters.pay("AR",letterId,
            payment("11","QA-SAME-KEY"),"qa"));
        UUID second=newLetter("AR",obligation,"15");
        letters.accept("AR",second,"qa");
        assertThrows(IllegalArgumentException.class,()->letters.pay("AR",second,
            payment("10","QA-SAME-KEY"),"qa"));
        assertEquals(1,finance.entries().size());
    }

    @Test void acceptanceCancellationAndFullUnpaidRenewalKeepSameObligation(){
        UUID obligation=debt("AP","CONTROL-CXP-REN","100");
        UUID letter=newLetter("AP",obligation,"100");
        var accepted=letters.accept("AP",letter,"qa");
        assertEquals("ACCEPTED",accepted.get("effective_status"));
        assertEquals("ACCEPTED",letters.accept("AP",letter,"qa").get("status"));
        assertThrows(IllegalArgumentException.class,()->letters.renew("AP",letter,
            new FinanceLettersService.RenewInput(DAY,DAY.plusDays(30),"No amplía vencimiento"),"qa"));
        var renewed=letters.renew("AP",letter,
            new FinanceLettersService.RenewInput(DAY.plusDays(10),DAY.plusDays(60),
                "Prórroga de vencimiento aprobada internamente"),"qa");
        assertEquals(letter,renewed.get("previous_letter_id"));
        assertEquals("REGISTERED",renewed.get("status"));
        assertEquals("RENEWED",letters.detail("AP",letter).get("status"));
        assertEquals(0,num(obligations.detail("AP",obligation).get("outstanding"))
            .compareTo(new BigDecimal("100")));
        assertEquals(0,finance.entries().size());
        assertThrows(IllegalArgumentException.class,()->letters.pay("AP",letter,payment("1","QA-OLD"),"qa"));
        UUID replacement=(UUID)renewed.get("id");
        assertEquals("CANCELLED",letters.cancel("AP",replacement,
            new FinanceLettersService.CancelInput("Operación anulada administrativamente"),"qa").get("status"));
        assertThrows(IllegalArgumentException.class,()->letters.pay("AP",replacement,payment("1","QA-CANCELLED"),"qa"));
        // La reserva desapareció; una salida todavía requiere efectivo real.
        assertThrows(IllegalArgumentException.class,()->obligations.settle(
            "AP",obligation,new ObligationService.SettleInput(
                cashWallet,DAY,BigDecimal.ONE,"QA-FREE-AFTER-CANCEL"),"qa"));
        assertEquals(0,finance.entries().size());
    }

    @Test void providerLetterPaymentUsesExistingPayableAndBankCashRules(){
        UUID obligation=debt("AP","CONTROL-CXP-001","40");
        UUID letterId=newLetter("AP",obligation,"40");
        finance.recordMovement(new FinanceService.MovementInput(
            cashWallet,DAY,"IN",new BigDecimal("50"),"Fondo ficticio","QA",
            equityAccount,"QA-FUND-LETTER"),"qa");
        letters.accept("AP",letterId,"qa");
        var paid=letters.pay("AP",letterId,payment("40","QA-CXP-PAY"),"qa");
        assertEquals("PAID",paid.get("effective_status"));
        assertEquals(0,balance().compareTo(new BigDecimal("10")));
        assertEquals(2,finance.entries().size());
        assertEquals(0,num(obligations.detail("AP",obligation).get("outstanding"))
            .compareTo(BigDecimal.ZERO));
    }

    @Test void cancelledLetterReleasesReservationWithoutCreatingMovements(){
        UUID debt=debt("AR","CONTROL-CANCEL","25");
        UUID letter=newLetter("AR",debt,"25");
        letters.cancel("AR",letter,new FinanceLettersService.CancelInput(
            "Error de registro de la letra"),"qa");
        assertEquals("CANCELLED",letters.detail("AR",letter).get("status"));
        var receipt=obligations.settle("AR",debt,new ObligationService.SettleInput(
            cashWallet,DAY,new BigDecimal("10"),"QA-FREE-AFTER-CANCEL"),"qa");
        assertEquals("PARTIAL",receipt.get("payment_status"));
        assertEquals(1,finance.entries().size());
    }

    @Test void compensatingLetterPaymentRestoresBothLetterAndReceivable(){
        UUID obligation=debt("AR","CONTROL-COMP-LETTER","25");
        UUID letterId=newLetter("AR",obligation,"25");
        letters.accept("AR",letterId,"qa");
        var paid=letters.pay("AR",letterId,payment("25","QA-LETTER-COMP"),"qa");
        assertEquals("PAID",paid.get("effective_status"));
        @SuppressWarnings("unchecked") List<Map<String,Object>> payments=
            (List<Map<String,Object>>)paid.get("payments");
        UUID allocation=(UUID)payments.get(0).get("allocation_id");
        var compensated=compensation.compensate("AR",obligation,allocation,
            new ObligationCompensationService.CompensationInput(
                DAY,"Devolución de cobro de letra verificada","VOUCHER-QA-LTR01","QA-LTR-RETURN",true),"qa");
        assertEquals(0,num(compensated.get("outstanding")).compareTo(new BigDecimal("25")));
        var reopened=letters.detail("AR",letterId);
        assertEquals("ACCEPTED",reopened.get("effective_status"));
        assertEquals(0,num(reopened.get("applied")).compareTo(BigDecimal.ZERO));
        @SuppressWarnings("unchecked") List<Map<String,Object>> history=
            (List<Map<String,Object>>)reopened.get("payments");
        assertNotNull(history.get(0).get("compensation_id"));
        assertEquals(2,finance.entries().size());
        assertEquals(0,balance().compareTo(BigDecimal.ZERO));
        assertThrows(IllegalArgumentException.class,()->obligations.settle("AR",obligation,
            new ObligationService.SettleInput(cashWallet,DAY,BigDecimal.ONE,"QA-RESERVED-RESTORED"),"qa"));
    }

    @Test void partialPaidLetterCannotBeCancelledOrRenewedWithoutSpecificFlow(){
        UUID obligation=debt("AR","CONTROL-NOT-RENEW","25");
        UUID letterId=newLetter("AR",obligation,"25");
        letters.accept("AR",letterId,"qa");
        letters.pay("AR",letterId,payment("10","QA-PARTIAL-10"),"qa");
        assertThrows(IllegalArgumentException.class,()->letters.cancel("AR",letterId,
            new FinanceLettersService.CancelInput("Intento de cancelación con abono"),"qa"));
        assertThrows(IllegalArgumentException.class,()->letters.renew("AR",letterId,
            new FinanceLettersService.RenewInput(DAY,DAY.plusDays(60),
                "Intento de renovación parcial sin canje"),"qa"));
        assertEquals(1,finance.movements().size());
    }

    @Test void invalidDatesAndUnauthorizedPrincipalAreRejected(){
        UUID obligation=debt("AR","CONTROL-INVALID-LETTER","20");
        assertThrows(IllegalArgumentException.class,()->letters.create("AR",
            new FinanceLettersService.CreateInput(obligation,DAY,DAY.minusDays(1),
                new BigDecimal("10"),null,"QA-INVALID-1"),"qa"));
        assertThrows(IllegalArgumentException.class,()->letters.create("AR",
            new FinanceLettersService.CreateInput(obligation,DAY,DAY.plusDays(5),
                new BigDecimal("20.125"),null,"QA-INVALID-2"),"qa"));
        assertThrows(IllegalArgumentException.class,()->letters.create("AP",
            new FinanceLettersService.CreateInput(obligation,DAY,DAY.plusDays(5),
                new BigDecimal("10"),null,"QA-INVALID-3"),"qa"));
        UUID letter=newLetter("AR",obligation,"20");
        letters.accept("AR",letter,"qa");
        assertThrows(IllegalArgumentException.class,()->letters.pay("AR",letter,
            new FinanceLettersService.PayInput(cashWallet,DAY.minusDays(1),
                BigDecimal.ONE,"QA-BEFORE-LETTER"),"qa"));
    }
}

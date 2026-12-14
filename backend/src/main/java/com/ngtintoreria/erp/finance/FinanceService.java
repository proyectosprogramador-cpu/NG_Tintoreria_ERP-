package com.ngtintoreria.erp.finance;

import com.ngtintoreria.erp.audit.AuditService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.*;

@Service
public class FinanceService {
    private final JdbcTemplate db;
    private final AuditService audit;
    public FinanceService(JdbcTemplate db, AuditService audit) {
        this.db=db; this.audit=audit;
    }

    public record AccountInput(String code,String name,String kind){}
    public record PeriodInput(Integer year,Integer month){}
    public record LineInput(UUID accountId,BigDecimal debit,BigDecimal credit,String detail){}
    public record JournalInput(LocalDate date,String description,List<LineInput> lines){}
    public record ReversalInput(LocalDate date,String reason){}
    public record WalletInput(String code,String name,String type,UUID glAccountId,
                              String bankName,String accountLastFour){}
    public record MovementInput(UUID walletId,LocalDate date,String direction,BigDecimal amount,
                                String description,String counterparty,UUID counterAccountId,String externalKey){}

    public List<Map<String,Object>> accounts() {
        return db.queryForList("select id,code,name,kind,active from fin_accounts order by code");
    }
    public List<Map<String,Object>> periods(){
        return db.queryForList("select * from fin_periods order by fiscal_year desc,fiscal_month desc");
    }
    public List<Map<String,Object>> entries(){
        return db.queryForList("""
            select e.id,e.entry_number,e.entry_date,e.description,e.source_type,e.created_by,e.posted_at,
                   coalesce(sum(l.debit),0) total
            from fin_entries e join fin_entry_lines l on l.entry_id=e.id
            group by e.id order by e.posted_at desc limit 200
            """);
    }
    public Map<String,Object> entry(UUID id){
        Map<String,Object> result=new LinkedHashMap<>(db.queryForMap(
                "select * from fin_entries where id=?",id));
        result.put("lines",db.queryForList("""
                select l.line_no,l.account_id,a.code,a.name,l.debit,l.credit,l.detail
                from fin_entry_lines l join fin_accounts a on a.id=l.account_id
                where l.entry_id=? order by l.line_no
                """,id));
        List<Map<String,Object>> reverse=db.queryForList("""
                select reversal_entry_id,reason,reversal_date,created_by
                from fin_entry_reversals where original_entry_id=?
                """,id);
        result.put("reversal",reverse.isEmpty()?null:reverse.get(0));
        return result;
    }
    public List<Map<String,Object>> trialBalance(){
        return db.queryForList("""
                select a.id,a.code,a.name,a.kind,
                  coalesce(sum(l.debit),0) debit,coalesce(sum(l.credit),0) credit,
                  coalesce(sum(l.debit-l.credit),0) balance
                from fin_accounts a left join fin_entry_lines l on l.account_id=a.id
                group by a.id order by a.code
                """);
    }

    @Transactional
    public Map<String,Object> createAccount(AccountInput v,String actor){
        if(v==null)throw new IllegalArgumentException("Complete la cuenta contable");
        String code=required(v.code(),"Código",24).toUpperCase(Locale.ROOT);
        String name=required(v.name(),"Nombre",180);
        String kind=required(v.kind(),"Naturaleza",16).toUpperCase(Locale.ROOT);
        if(!code.matches("[0-9A-Z.\\-]{2,24}"))throw new IllegalArgumentException("Código de cuenta inválido");
        if(!Set.of("ASSET","LIABILITY","EQUITY","REVENUE","EXPENSE").contains(kind))
            throw new IllegalArgumentException("Naturaleza contable inválida");
        UUID id=db.queryForObject("""
           insert into fin_accounts(code,name,kind) values (?,?,?) returning id
           """,UUID.class,code,name,kind);
        audit.recordAs(actor,"CREATE","FINANCE_ACCOUNT",id.toString(),code,true);
        return db.queryForMap("select id,code,name,kind,active from fin_accounts where id=?",id);
    }

    @Transactional
    public Map<String,Object> openPeriod(PeriodInput v,String actor){
        if(v==null||v.year()==null||v.month()==null||v.year()<2000||v.year()>2100
                ||v.month()<1||v.month()>12)throw new IllegalArgumentException("Año o mes inválido");
        UUID id=db.queryForObject("""
            insert into fin_periods(fiscal_year,fiscal_month,created_by) values(?,?,?) returning id
            """,UUID.class,v.year(),v.month(),actor);
        audit.recordAs(actor,"OPEN","FINANCE_PERIOD",id.toString(),v.year()+"-"+v.month(),true);
        return db.queryForMap("select * from fin_periods where id=?",id);
    }

    @Transactional
    public Map<String,Object> closePeriod(UUID id,String actor) {
        Map<String,Object> period=db.queryForMap("select * from fin_periods where id=? for update",id);
        if(!"OPEN".equals(period.get("status")))throw new IllegalArgumentException("El período ya está cerrado");
        db.update("update fin_periods set status='CLOSED',closed_by=?,closed_at=now() where id=?",actor,id);
        audit.recordAs(actor,"CLOSE","FINANCE_PERIOD",id.toString(),"Cierre contable",true);
        return db.queryForMap("select * from fin_periods where id=?",id);
    }

    private UUID lockedPeriod(LocalDate date) {
        if(date==null)throw new IllegalArgumentException("Indique fecha de contabilización");
        List<UUID> ids=db.query("""
            select id from fin_periods where fiscal_year=? and fiscal_month=? and status='OPEN' for update
            """,(rs,i)->(UUID)rs.getObject("id"),date.getYear(),date.getMonthValue());
        if(ids.isEmpty())throw new IllegalArgumentException("No existe un período contable abierto para la fecha");
        return ids.get(0);
    }
    private static String required(String value,String label,int max){
        String s=value==null?"":value.trim();
        if(s.isEmpty()||s.length()>max)throw new IllegalArgumentException(label+" obligatorio (máx. "+max+")");
        return s;
    }
    private static BigDecimal money(BigDecimal n,boolean allowZero) {
        if(n==null)throw new IllegalArgumentException("Importe obligatorio");
        BigDecimal x;
        try{x=n.setScale(2,RoundingMode.UNNECESSARY);}
        catch(ArithmeticException e){throw new IllegalArgumentException("El importe admite como máximo dos decimales");}
        if(x.signum()<0||(!allowZero&&x.signum()==0)||x.precision()>18)
            throw new IllegalArgumentException("Importe fuera de rango");
        return x;
    }
    private void activeAccount(UUID id){
        if(id==null)throw new IllegalArgumentException("Seleccione una cuenta contable");
        List<Boolean> enabled=db.query(
            "select active from fin_accounts where id=?",(rs,i)->rs.getBoolean(1),id);
        if(enabled.isEmpty()||!enabled.get(0))
            throw new IllegalArgumentException("La cuenta contable no existe o está inactiva");
    }
    private UUID post(LocalDate date,String description,List<LineInput> lines,
                      String source,UUID sourceId,String actor){
        String memo=required(description,"Glosa",350);
        if(lines==null||lines.size()<2||lines.size()>100)
            throw new IllegalArgumentException("Un asiento debe tener entre 2 y 100 líneas");
        // Lock the period before any posting; closing uses the same row lock.
        UUID periodId=lockedPeriod(date);
        BigDecimal debits=BigDecimal.ZERO,credits=BigDecimal.ZERO;
        List<BigDecimal[]> amounts=new ArrayList<>();
        for(LineInput line:lines){
            if(line==null)throw new IllegalArgumentException("Línea contable inválida");
            // Historical manual accounts may be inactive at reversal time.
            // Reversal uses exactly the existing original entry accounts.
            if(!"REVERSAL".equals(source))activeAccount(line.accountId());
            BigDecimal debit=money(line.debit()==null?BigDecimal.ZERO:line.debit(),true);
            BigDecimal credit=money(line.credit()==null?BigDecimal.ZERO:line.credit(),true);
            if((debit.signum()>0)==(credit.signum()>0))
                throw new IllegalArgumentException("Cada línea debe tener solo un debe o un haber positivo");
            if(line.detail()!=null&&line.detail().length()>250)
                throw new IllegalArgumentException("Detalle de línea demasiado largo");
            debits=debits.add(debit);credits=credits.add(credit);
            amounts.add(new BigDecimal[]{debit,credit});
        }
        if(debits.signum()==0||debits.compareTo(credits)!=0)
            throw new IllegalArgumentException("El asiento no cuadra: total debe y haber deben ser iguales");
        UUID id=UUID.randomUUID();
        Long seq=db.queryForObject("select nextval('fin_entry_number_seq')",Long.class);
        String number="FIN-"+date.getYear()+"-"+String.format(Locale.ROOT,"%07d",seq);
        db.update("""
            insert into fin_entries(id,entry_number,period_id,entry_date,description,source_type,source_id,created_by)
            values(?,?,?,?,?,?,?,?)
            """,id,number,periodId,date,memo,source,sourceId,actor);
        for(int i=0;i<lines.size();i++){
            LineInput line=lines.get(i);BigDecimal[] a=amounts.get(i);
            db.update("""
                insert into fin_entry_lines(entry_id,line_no,account_id,debit,credit,detail)
                values(?,?,?,?,?,?)
                """,id,i+1,line.accountId(),a[0],a[1],line.detail());
        }
        audit.recordAs(actor,"POST","FINANCE_ENTRY",id.toString(),number+" / "+memo,true);
        return id;
    }

    @Transactional
    public Map<String,Object> postJournal(JournalInput data,String actor){
        if(data==null)throw new IllegalArgumentException("Asiento inválido");
        UUID id=post(data.date(),data.description(),data.lines(),"MANUAL",null,actor);
        return entry(id);
    }

    /**
     * Reversión mediante asiento nuevo, con Debe/Haber invertidos y fecha en
     * un período abierto. Nunca revierte asientos automáticos de tesorería:
     * hacerlo aisladamente dejaría los auxiliares de caja o banco inconsistentes.
     */
    @Transactional
    public Map<String,Object> reverseManualEntry(UUID originalId,ReversalInput input,String actor){
        if(input==null||input.date()==null)
            throw new IllegalArgumentException("Indique la fecha del asiento de reversión");
        String reason=required(input.reason(),"Motivo de reversión",500);
        if(reason.length()<10)
            throw new IllegalArgumentException("Explique el motivo con al menos diez caracteres");
        List<Map<String,Object>> originals=db.queryForList(
            "select id,entry_number,entry_date,source_type from fin_entries where id=? for update",originalId);
        if(originals.isEmpty())throw new NoSuchElementException("Asiento original no encontrado");
        Map<String,Object> original=originals.get(0);
        if(!"MANUAL".equals(original.get("source_type")))
            throw new IllegalArgumentException("Solo se puede revertir un asiento manual. Los movimientos de tesorería deben compensarse con su propio procedimiento.");
        LocalDate originalDate=LocalDate.parse(String.valueOf(original.get("entry_date")));
        if(input.date().isBefore(originalDate))
            throw new IllegalArgumentException("La reversión no puede tener fecha anterior al asiento original");
        Integer already=db.queryForObject(
            "select count(*) from fin_entry_reversals where original_entry_id=?",Integer.class,originalId);
        if(already!=null&&already>0)
            throw new IllegalArgumentException("El asiento manual ya tiene una reversión registrada");
        List<Map<String,Object>> lines=db.queryForList("""
                select account_id,debit,credit,detail from fin_entry_lines
                where entry_id=? order by line_no
                """,originalId);
        if(lines.size()<2)throw new IllegalArgumentException("El asiento original no tiene suficientes líneas");
        List<LineInput> switched=new ArrayList<>();
        for(Map<String,Object> row:lines){
            switched.add(new LineInput((UUID)row.get("account_id"),
                (BigDecimal)row.get("credit"),(BigDecimal)row.get("debit"),
                row.get("detail")==null?null:String.valueOf(row.get("detail"))));
        }
        String label="Reversión "+original.get("entry_number")+" · "+reason;
        if(label.length()>350)label=label.substring(0,350);
        UUID newId=post(input.date(),label,switched,"REVERSAL",originalId,actor);
        UUID reversalId=UUID.randomUUID();
        db.update("""
            insert into fin_entry_reversals(id,original_entry_id,reversal_entry_id,
                reversal_date,reason,created_by)
            values(?,?,?,?,?,?)
            """,reversalId,originalId,newId,input.date(),reason,actor);
        audit.recordAs(actor,"REVERSE","FINANCE_ENTRY",originalId.toString(),
            "Reversión "+newId+" · "+reason,true);
        return Map.of("originalEntryId",originalId,"reversalEntryId",newId,
                      "reason",reason,"entry",entry(newId));
    }

    // Un movimiento interno entre dos cajas/bancos usa un solo asiento de partida doble.
    // El servicio de tesorería bloquea primero ambas cuentas en orden estable.
    UUID postInternalTransfer(LocalDate date,String description,UUID originAccount,
                              UUID destinationAccount,BigDecimal amount,UUID transferId,String actor){
        BigDecimal value=money(amount,false);
        if(originAccount==null||destinationAccount==null||originAccount.equals(destinationAccount))
            throw new IllegalArgumentException("Las cuentas de origen y destino deben ser distintas");
        return post(date,description,List.of(
            new LineInput(destinationAccount,value,BigDecimal.ZERO,"Transferencia recibida"),
            new LineInput(originAccount,BigDecimal.ZERO,value,"Transferencia enviada")
        ),"TRANSFER",transferId,actor);
    }

    public List<Map<String,Object>> wallets(){
        return db.queryForList("""
             select w.id,w.code,w.name,w.wallet_type,w.currency,w.bank_name,w.account_last_four,w.gl_account_id,
               w.active,coalesce(sum(case when m.direction='IN' then m.amount else -m.amount end),0) balance
             from fin_wallets w left join fin_money_movements m on m.wallet_id=w.id
             group by w.id order by w.wallet_type,w.code
             """);
    }
    public List<Map<String,Object>> movements(){
        return db.queryForList("""
            select m.id,m.movement_number,m.wallet_id,w.code wallet_code,m.direction,m.amount,
                   m.movement_date,m.description,m.counterparty,m.entry_id,m.created_by
            from fin_money_movements m join fin_wallets w on w.id=m.wallet_id
            order by m.created_at desc limit 300
            """);
    }

    @Transactional
    public Map<String,Object> createWallet(WalletInput v,String actor){
        if(v==null)throw new IllegalArgumentException("Complete los datos de la caja o banco");
        String code=required(v.code(),"Código",40).toUpperCase(Locale.ROOT);
        if(!code.matches("[A-Z0-9._-]{2,40}"))throw new IllegalArgumentException("Código inválido");
        String name=required(v.name(),"Descripción",180);
        String type=required(v.type(),"Tipo",8).toUpperCase(Locale.ROOT);
        if(!Set.of("CASH","BANK").contains(type))throw new IllegalArgumentException("Tipo de cuenta inválido");
        activeAccount(v.glAccountId());
        String kind=db.queryForObject("select kind from fin_accounts where id=?",String.class,v.glAccountId());
        if(!"ASSET".equals(kind))throw new IllegalArgumentException("Caja/Banco requiere cuenta contable de activo");
        String bank=v.bankName()==null?null:v.bankName().trim();
        if("BANK".equals(type)&&(bank==null||bank.isBlank()||bank.length()>120))
            throw new IllegalArgumentException("Indique el banco");
        String last=v.accountLastFour()==null||v.accountLastFour().isBlank()?null:v.accountLastFour().trim();
        if(last!=null&&!last.matches("[0-9]{4}"))
            throw new IllegalArgumentException("Solo se guardan los cuatro últimos dígitos de la cuenta");
        UUID id=db.queryForObject("""
            insert into fin_wallets(code,name,wallet_type,gl_account_id,bank_name,account_last_four)
            values(?,?,?,?,?,?) returning id
            """,UUID.class,code,name,type,v.glAccountId(),bank,last);
        audit.recordAs(actor,"CREATE","TREASURY_WALLET",id.toString(),code,true);
        return db.queryForMap("select * from fin_wallets where id=?",id);
    }

    /** Ensure a repeated client request has exactly the same accounting meaning. */
    private Map<String,Object> verifiedRepeat(Map<String,Object> saved,MovementInput v) {
        if(!Objects.equals(saved.get("wallet_id"),v.walletId()) ||
           !Objects.equals(saved.get("counter_account_id"),v.counterAccountId()) ||
           !Objects.equals(String.valueOf(saved.get("movement_date")),String.valueOf(v.date())) ||
           !Objects.equals(saved.get("direction"),v.direction()) ||
           money(v.amount(),false).compareTo((BigDecimal)saved.get("amount"))!=0 ||
           !Objects.equals(saved.get("description"),v.description()==null?null:v.description().trim()) ||
           !Objects.equals(saved.get("counterparty"),
                   v.counterparty()==null||v.counterparty().isBlank()?null:v.counterparty().trim()))
            throw new IllegalArgumentException("La clave única ya corresponde a una operación diferente");
        return saved;
    }

    @Transactional
    public Map<String,Object> recordMovement(MovementInput v,String actor) {
        if(v==null||v.walletId()==null)throw new IllegalArgumentException("Seleccione caja o banco");
        String key=required(v.externalKey(),"Clave única de operación",100);
        // A repeat of the exact same request returns the original movement, not another posting.
        List<Map<String,Object>> prior=db.queryForList("select * from fin_money_movements where external_key=?",key);
        if(!prior.isEmpty())return verifiedRepeat(prior.get(0),v);
        Map<String,Object> wallet=db.queryForMap("select * from fin_wallets where id=? for update",v.walletId());
        if(!Boolean.TRUE.equals(wallet.get("active")))throw new IllegalArgumentException("Caja o banco inactivo");
        if("CASH".equals(wallet.get("wallet_type"))){
            LocalDate lastClosed=db.query(
               "select max(closing_date) from fin_cash_daily_closures where wallet_id=?",
               rs->rs.next()?rs.getObject(1,LocalDate.class):null,v.walletId());
            if(lastClosed!=null && v.date()!=null && !v.date().isAfter(lastClosed))
                throw new IllegalArgumentException("La caja tiene cierre diario hasta "+lastClosed+"; no se permiten registros retroactivos");
        }
        // Re-check after wallet lock to make retries on the same wallet safe.
        prior=db.queryForList("select * from fin_money_movements where external_key=?",key);
        if(!prior.isEmpty())return verifiedRepeat(prior.get(0),v);
        String direction=required(v.direction(),"Tipo de movimiento",4).toUpperCase(Locale.ROOT);
        if(!Set.of("IN","OUT").contains(direction))throw new IllegalArgumentException("Movimiento inválido");
        BigDecimal amount=money(v.amount(),false);
        String description=required(v.description(),"Concepto",350);
        if(v.counterparty()!=null&&v.counterparty().length()>180)
            throw new IllegalArgumentException("Referencia de tercero demasiado larga");
        activeAccount(v.counterAccountId());
        UUID cashAccount=(UUID)wallet.get("gl_account_id");
        if(cashAccount.equals(v.counterAccountId()))
            throw new IllegalArgumentException("La cuenta contrapartida debe ser diferente");
        BigDecimal balance=db.queryForObject("""
              select coalesce(sum(case when direction='IN' then amount else -amount end),0)
              from fin_money_movements where wallet_id=?
              """,BigDecimal.class,v.walletId());
        if("OUT".equals(direction)&&balance.compareTo(amount)<0)
            throw new IllegalArgumentException("Fondos insuficientes; no se permiten saldos negativos");
        UUID movementId=UUID.randomUUID();
        List<LineInput> lines="IN".equals(direction)
            ? List.of(new LineInput(cashAccount,amount,BigDecimal.ZERO,description),
                      new LineInput(v.counterAccountId(),BigDecimal.ZERO,amount,description))
            : List.of(new LineInput(v.counterAccountId(),amount,BigDecimal.ZERO,description),
                      new LineInput(cashAccount,BigDecimal.ZERO,amount,description));
        UUID entryId=post(v.date(),description,lines,"TREASURY",movementId,actor);
        Long seq=db.queryForObject("select nextval('fin_movement_number_seq')",Long.class);
        db.update("""
             insert into fin_money_movements(id,movement_number,wallet_id,counter_account_id,entry_id,movement_date,direction,
                                             amount,description,counterparty,external_key,created_by)
             values(?,?,?,?,?,?,?,?,?,?,?,?)
             """,movementId,"MOV-"+String.format(Locale.ROOT,"%07d",seq),v.walletId(),v.counterAccountId(),entryId,
                  v.date(),direction,amount,description,
                  v.counterparty()==null||v.counterparty().isBlank()?null:v.counterparty().trim(),key,actor);
        audit.recordAs(actor,"REGISTER","TREASURY",movementId.toString(),description,true);
        return db.queryForMap("select * from fin_money_movements where id=?",movementId);
    }
}

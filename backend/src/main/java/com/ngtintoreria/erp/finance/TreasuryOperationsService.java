package com.ngtintoreria.erp.finance;

import com.ngtintoreria.erp.audit.AuditService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.*;

/** Operaciones internas de tesorería: no ejecutan transferencias en bancos externos. */
@Service
public class TreasuryOperationsService {
    private final JdbcTemplate db;
    private final FinanceService finance;
    private final AuditService audit;

    public TreasuryOperationsService(JdbcTemplate db,FinanceService finance,AuditService audit){
        this.db=db;this.finance=finance;this.audit=audit;
    }
    public record TransferInput(UUID originWalletId,UUID destinationWalletId,LocalDate date,
                                BigDecimal amount,String description,String requestKey){}
    public record CountInput(UUID walletId,LocalDate date,BigDecimal countedAmount,
                             String notes,String requestKey){}

    private static String text(String raw,String label,int maximum){
        String value=raw==null?"":raw.trim();
        if(value.isEmpty()||value.length()>maximum)
            throw new IllegalArgumentException(label+" obligatorio (máximo "+maximum+" caracteres)");
        return value;
    }
    private static BigDecimal amount(BigDecimal input,boolean canBeZero){
        if(input==null)throw new IllegalArgumentException("Importe obligatorio");
        BigDecimal a;
        try{a=input.setScale(2,RoundingMode.UNNECESSARY);}
        catch(ArithmeticException ex){throw new IllegalArgumentException("El importe admite dos decimales como máximo");}
        if(a.precision()>18||a.signum()<0||(!canBeZero&&a.signum()==0))
            throw new IllegalArgumentException("Importe fuera de rango");
        return a;
    }
    /** Bloqueo transaccional por clave: dos peticiones idénticas no pueden crear dos asientos. */
    private void lockRequest(String namespace,String key){
        db.query("select pg_advisory_xact_lock(hashtextextended(?,0))",
                 (rs,index)->1,namespace+":"+key);
    }
    private static boolean sameDate(Object saved,LocalDate requested){
        return Objects.equals(String.valueOf(saved),String.valueOf(requested));
    }
    private static void validateTransferRepeat(Map<String,Object> row,TransferInput data,BigDecimal value,String memo){
        if(!Objects.equals(row.get("origin_wallet_id"),data.originWalletId())||
           !Objects.equals(row.get("destination_wallet_id"),data.destinationWalletId())||
           !sameDate(row.get("transfer_date"),data.date())||
           ((BigDecimal)row.get("amount")).compareTo(value)!=0||
           !Objects.equals(row.get("description"),memo))
            throw new IllegalArgumentException("La clave de transferencia ya corresponde a otra operación");
    }
    private static void validateCountRepeat(Map<String,Object> row,CountInput data,BigDecimal value,String notes){
        if(!Objects.equals(row.get("wallet_id"),data.walletId())||
           !sameDate(row.get("count_date"),data.date())||
           ((BigDecimal)row.get("counted_amount")).compareTo(value)!=0||
           !Objects.equals(row.get("notes"),notes))
            throw new IllegalArgumentException("La clave de arqueo ya corresponde a otro registro");
    }
    private BigDecimal walletBalance(UUID wallet){
        return db.queryForObject("""
            select coalesce(sum(case when direction='IN' then amount else -amount end),0)
            from fin_money_movements where wallet_id=?
            """,BigDecimal.class,wallet);
    }
    private Map<String,Object> lockOneWallet(UUID walletId){
        List<Map<String,Object>> rows=db.queryForList("""
            select id,code,name,wallet_type,currency,gl_account_id,active
            from fin_wallets where id=? for update
            """,walletId);
        if(rows.isEmpty()||!Boolean.TRUE.equals(rows.get(0).get("active")))
            throw new IllegalArgumentException("La caja/banco no existe o está inactiva");
        return rows.get(0);
    }
    public List<Map<String,Object>> transfers(){
        return db.queryForList("""
            select t.*,o.code origin_code,o.name origin_name,
                   d.code destination_code,d.name destination_name
            from fin_transfers t join fin_wallets o on o.id=t.origin_wallet_id
                join fin_wallets d on d.id=t.destination_wallet_id
            order by t.created_at desc limit 300
            """);
    }
    public List<Map<String,Object>> cashCounts(){
        return db.queryForList("""
            select c.*,w.code wallet_code,w.name wallet_name
            from fin_cash_counts c join fin_wallets w on w.id=c.wallet_id
            order by c.created_at desc limit 300
            """);
    }

    @Transactional
    public Map<String,Object> transfer(TransferInput data,String actor){
        if(data==null||data.originWalletId()==null||data.destinationWalletId()==null||data.date()==null)
            throw new IllegalArgumentException("Indique dos cajas/bancos y la fecha");
        if(data.originWalletId().equals(data.destinationWalletId()))
            throw new IllegalArgumentException("Las cuentas origen y destino deben ser distintas");
        BigDecimal value=amount(data.amount(),false);
        String memo=text(data.description(),"Concepto",350);
        String key=text(data.requestKey(),"Clave de operación",80);
        lockRequest("FIN_TRANSFER",key);

        List<Map<String,Object>> prior=db.queryForList("select * from fin_transfers where request_key=?",key);
        if(!prior.isEmpty()){
            validateTransferRepeat(prior.get(0),data,value,memo);
            return prior.get(0);
        }
        // Bloquear ambas filas en orden estable para evitar dobles egresos y deadlocks.
        List<Map<String,Object>> locked=db.queryForList("""
            select id,code,name,gl_account_id,active,currency
            from fin_wallets where id in (?,?) order by id for update
            """,data.originWalletId(),data.destinationWalletId());
        if(locked.size()!=2)throw new IllegalArgumentException("Caja/banco inexistente");
        Map<UUID,Map<String,Object>> wallets=new HashMap<>();
        for(Map<String,Object> wallet:locked){
            if(!Boolean.TRUE.equals(wallet.get("active"))||!"PEN".equals(wallet.get("currency")))
                throw new IllegalArgumentException("Las dos cuentas deben estar activas y usar PEN");
            wallets.put((UUID)wallet.get("id"),wallet);
        }
        Map<String,Object> from=wallets.get(data.originWalletId()),to=wallets.get(data.destinationWalletId());
        for(Map<String,Object> w:locked){
            UUID walletId=(UUID)w.get("id");
            List<String> types=db.query("select wallet_type from fin_wallets where id=?",
                (rs,i)->rs.getString(1),walletId);
            if(!types.isEmpty()&&"CASH".equals(types.get(0))){
                LocalDate lastClosed=db.query(
                    "select max(closing_date) from fin_cash_daily_closures where wallet_id=?",
                    rs->rs.next()?rs.getObject(1,LocalDate.class):null,walletId);
                if(lastClosed!=null&&!data.date().isAfter(lastClosed))
                    throw new IllegalArgumentException("La caja "+w.get("code")+" ya cerró hasta "+lastClosed);
            }
        }
        if(Objects.equals(from.get("gl_account_id"),to.get("gl_account_id")))
            throw new IllegalArgumentException("Las cajas/bancos deben tener cuentas contables diferentes");
        BigDecimal available=walletBalance(data.originWalletId());
        if(available.compareTo(value)<0)
            throw new IllegalArgumentException("Fondos insuficientes en la cuenta de origen");
        UUID transferId=UUID.randomUUID();
        UUID entryId=finance.postInternalTransfer(data.date(),memo,
                (UUID)from.get("gl_account_id"),(UUID)to.get("gl_account_id"),
                value,transferId,actor);
        Long seq=db.queryForObject("select nextval('fin_transfer_number_seq')",Long.class);
        String number="TRF-"+String.format(Locale.ROOT,"%07d",seq);
        db.update("""
            insert into fin_transfers(id,transfer_number,origin_wallet_id,destination_wallet_id,
                entry_id,transfer_date,amount,description,request_key,created_by)
            values(?,?,?,?,?,?,?,?,?,?)
            """,transferId,number,data.originWalletId(),data.destinationWalletId(),
                entryId,data.date(),value,memo,key,actor);
        UUID outId=UUID.randomUUID(),inId=UUID.randomUUID();
        Long outSeq=db.queryForObject("select nextval('fin_movement_number_seq')",Long.class);
        Long inSeq=db.queryForObject("select nextval('fin_movement_number_seq')",Long.class);
        db.update("""
            insert into fin_money_movements(id,movement_number,wallet_id,counter_account_id,
                 entry_id,movement_date,direction,amount,description,counterparty,external_key,created_by)
            values(?,?,?,?,?,?,?,?,?,?,?,?)
            """,outId,"MOV-"+String.format(Locale.ROOT,"%07d",outSeq),
                data.originWalletId(),to.get("gl_account_id"),entryId,
                data.date(),"OUT",value,memo,to.get("name"),"TRF:"+key+":OUT",actor);
        db.update("""
            insert into fin_money_movements(id,movement_number,wallet_id,counter_account_id,
                 entry_id,movement_date,direction,amount,description,counterparty,external_key,created_by)
            values(?,?,?,?,?,?,?,?,?,?,?,?)
            """,inId,"MOV-"+String.format(Locale.ROOT,"%07d",inSeq),
                data.destinationWalletId(),from.get("gl_account_id"),entryId,
                data.date(),"IN",value,memo,from.get("name"),"TRF:"+key+":IN",actor);
        audit.recordAs(actor,"TRANSFER","TREASURY",transferId.toString(),
                       number+" / "+memo,true);
        return db.queryForMap("select * from fin_transfers where id=?",transferId);
    }

    @Transactional
    public Map<String,Object> recordCashCount(CountInput data,String actor){
        if(data==null||data.walletId()==null||data.date()==null)
            throw new IllegalArgumentException("Indique caja y fecha del arqueo");
        BigDecimal counted=amount(data.countedAmount(),true);
        String key=text(data.requestKey(),"Clave de arqueo",80);
        String notes=data.notes()==null||data.notes().isBlank()?null:data.notes().trim();
        if(notes!=null&&notes.length()>500)throw new IllegalArgumentException("Observaciones demasiado extensas");
        lockRequest("FIN_CASH_COUNT",key);
        List<Map<String,Object>> prior=db.queryForList("select * from fin_cash_counts where request_key=?",key);
        if(!prior.isEmpty()){
            validateCountRepeat(prior.get(0),data,counted,notes);
            return prior.get(0);
        }
        Map<String,Object> wallet=lockOneWallet(data.walletId());
        if(!"CASH".equals(wallet.get("wallet_type")))
            throw new IllegalArgumentException("Solo se realiza arqueo físico de una caja");
        BigDecimal expected=walletBalance(data.walletId());
        BigDecimal difference=counted.subtract(expected);
        if(difference.signum()!=0&&notes==null)
            throw new IllegalArgumentException("Explique la diferencia entre efectivo contado y saldo registrado");
        UUID id=UUID.randomUUID();
        Long n=db.queryForObject("select nextval('fin_cash_count_number_seq')",Long.class);
        db.update("""
            insert into fin_cash_counts(id,count_number,wallet_id,count_date,expected_amount,
                  counted_amount,difference,notes,request_key,counted_by)
            values(?,?,?,?,?,?,?,?,?,?)
            """,id,"ARQ-"+String.format(Locale.ROOT,"%07d",n),
                data.walletId(),data.date(),expected,counted,difference,notes,key,actor);
        audit.recordAs(actor,"CASH_COUNT","TREASURY",id.toString(),
                       "Arqueo de "+wallet.get("code")+" (diferencia "+difference+")",true);
        // No se genera movimiento ni se ajusta el saldo de la caja automáticamente.
        return db.queryForMap("select * from fin_cash_counts where id=?",id);
    }
}

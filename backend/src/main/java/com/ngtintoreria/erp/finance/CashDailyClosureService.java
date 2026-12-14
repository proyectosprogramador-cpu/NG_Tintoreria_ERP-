package com.ngtintoreria.erp.finance;

import com.ngtintoreria.erp.audit.AuditService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;

@Service
public class CashDailyClosureService {
    private final JdbcTemplate db;
    private final AuditService audit;
    public CashDailyClosureService(JdbcTemplate db,AuditService audit){
        this.db=db;this.audit=audit;
    }
    public record ClosureInput(UUID walletId,LocalDate closingDate,BigDecimal countedAmount,
                               String notes,String requestKey,Boolean confirmed){}

    public List<Map<String,Object>> closures(){
        return db.queryForList("""
            select c.*,w.code wallet_code,w.name wallet_name
              from fin_cash_daily_closures c
              join fin_wallets w on w.id=c.wallet_id
             order by c.closed_at desc limit 300
            """);
    }
    public Map<String,Object> close(ClosureInput data,String actor){
        return doClose(data,actor);
    }

    @Transactional
    public Map<String,Object> doClose(ClosureInput data,String actor){
        if(data==null||data.walletId()==null||data.closingDate()==null)
            throw new IllegalArgumentException("Indique caja y fecha");
        if(!Boolean.TRUE.equals(data.confirmed()))
            throw new IllegalArgumentException("Confirme el conteo físico y revisión del responsable");
        if(data.closingDate().isAfter(LocalDate.now(ZoneId.of("America/Lima"))))
            throw new IllegalArgumentException("No se permite cerrar una fecha futura");
        if(data.countedAmount()==null)throw new IllegalArgumentException("Ingrese efectivo contado");
        BigDecimal counted;
        try{counted=data.countedAmount().setScale(2,RoundingMode.UNNECESSARY);}
        catch(ArithmeticException e){throw new IllegalArgumentException("El contado admite solo dos decimales");}
        if(counted.signum()<0||counted.precision()>18)
            throw new IllegalArgumentException("El efectivo contado debe ser válido y no negativo");
        String key=data.requestKey()==null?"":data.requestKey().trim();
        if(key.isEmpty()||key.length()>80)
            throw new IllegalArgumentException("Identificador de cierre obligatorio");
        String notes=data.notes()==null||data.notes().isBlank()?null:data.notes().trim();
        if(notes!=null&&notes.length()>500)throw new IllegalArgumentException("Observaciones muy extensas");

        // Todos los movimientos por caja/traspaso adquieren el mismo bloqueo de wallet.
        List<Map<String,Object>> rows=db.queryForList("""
             select id,code,name,wallet_type,active,currency from fin_wallets where id=? for update
             """,data.walletId());
        if(rows.size()!=1||!"CASH".equals(rows.get(0).get("wallet_type"))
                ||!Boolean.TRUE.equals(rows.get(0).get("active"))
                ||!"PEN".equals(rows.get(0).get("currency")))
            throw new IllegalArgumentException("Debe seleccionar una caja activa en PEN");

        List<Map<String,Object>> duplicates=db.queryForList("""
             select * from fin_cash_daily_closures where request_key=? or
             (wallet_id=? and closing_date=?)
             """,key,data.walletId(),data.closingDate());
        if(!duplicates.isEmpty()){
            Map<String,Object> saved=duplicates.get(0);
            if(!Objects.equals(saved.get("request_key"),key)
                    ||!Objects.equals(saved.get("wallet_id"),data.walletId())
                    ||!Objects.equals(String.valueOf(saved.get("closing_date")),String.valueOf(data.closingDate()))
                    ||((BigDecimal)saved.get("counted_amount")).compareTo(counted)!=0
                    ||!Objects.equals(saved.get("notes"),notes))
                throw new IllegalArgumentException("El cierre del día o identificador ya corresponde a otra operación");
            return saved;
        }
        LocalDate latest=db.query(
            "select max(closing_date) from fin_cash_daily_closures where wallet_id=?",
            rs->rs.next()?rs.getObject(1,LocalDate.class):null,data.walletId());
        if(latest!=null&&!data.closingDate().isAfter(latest))
            throw new IllegalArgumentException("Ya existe un cierre posterior o igual: "+latest);
        Integer later=db.queryForObject(
            "select count(*) from fin_money_movements where wallet_id=? and movement_date>?",
            Integer.class,data.walletId(),data.closingDate());
        if(later!=null&&later>0)
            throw new IllegalArgumentException("Existen movimientos de días posteriores; revise la secuencia de cierres");
        BigDecimal expected=db.queryForObject("""
             select coalesce(sum(case when direction='IN' then amount else -amount end),0)
              from fin_money_movements where wallet_id=? and movement_date<=?
             """,BigDecimal.class,data.walletId(),data.closingDate());
        BigDecimal diff=counted.subtract(expected);
        if(diff.signum()!=0&&(notes==null||notes.length()<10))
            throw new IllegalArgumentException("Explique la diferencia de caja con al menos 10 caracteres");
        UUID id=UUID.randomUUID();
        Long n=db.queryForObject("select nextval('fin_cash_closure_seq')",Long.class);
        String number="CIERRE-"+String.format(Locale.ROOT,"%07d",n);
        db.update("""
             insert into fin_cash_daily_closures(id,closure_number,wallet_id,closing_date,
                         expected_amount,counted_amount,difference,notes,request_key,closed_by)
             values(?,?,?,?,?,?,?,?,?,?)
             """,id,number,data.walletId(),data.closingDate(),expected,counted,diff,notes,key,actor);
        audit.recordAs(actor,"CLOSE","CASH_CLOSURE",id.toString(),
            number+" · "+data.closingDate()+" · diferencia "+diff,true);
        // El arqueo/cierre nunca ajusta saldos automáticamente.
        return db.queryForMap("select * from fin_cash_daily_closures where id=?",id);
    }
}

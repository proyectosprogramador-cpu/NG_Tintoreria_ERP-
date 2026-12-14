package com.ngtintoreria.erp.finance;

import com.ngtintoreria.erp.audit.AuditService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.*;

@Service
public class BankReconciliationService {
    private final JdbcTemplate db;
    private final AuditService audit;

    public BankReconciliationService(JdbcTemplate db,AuditService audit){
        this.db=db;this.audit=audit;
    }

    public record BankLineInput(LocalDate transactionDate,String externalReference,
                                String description,String direction,BigDecimal amount){}
    public record StatementInput(UUID walletId,String externalReference,LocalDate dateFrom,LocalDate dateTo,
                                 BigDecimal openingBalance,BigDecimal closingBalance,List<BankLineInput> lines){}
    public record MatchInput(UUID movementId){}

    private static String required(String raw,String name,int max){
        String s=raw==null?"":raw.trim();
        if(s.isEmpty()||s.length()>max)throw new IllegalArgumentException(name+" obligatorio (máximo "+max+")");
        return s;
    }
    private static BigDecimal decimal(BigDecimal value,boolean positive){
        if(value==null)throw new IllegalArgumentException("Importe obligatorio");
        BigDecimal n;
        try{n=value.setScale(2,RoundingMode.UNNECESSARY);}
        catch(ArithmeticException ex){throw new IllegalArgumentException("Use como máximo dos decimales");}
        if(n.precision()>18||(positive&&n.signum()<=0))
            throw new IllegalArgumentException("Importe fuera de rango");
        return n;
    }

    public List<Map<String,Object>> statements(){
        return db.queryForList("""
           select s.id,s.statement_number,s.wallet_id,w.code wallet_code,w.name wallet_name,
             s.external_reference,s.date_from,s.date_to,s.opening_balance,s.closing_balance,
             s.status,s.created_by,s.created_at,s.reconciled_by,s.reconciled_at,
             (select count(*) from fin_bank_statement_lines l where l.statement_id=s.id) line_count,
             (select count(*) from fin_bank_statement_lines l
                 where l.statement_id=s.id and l.matched_movement_id is not null) matched_count
           from fin_bank_statements s join fin_wallets w on w.id=s.wallet_id
           order by s.created_at desc limit 200
           """);
    }

    public Map<String,Object> statement(UUID id){
        List<Map<String,Object>> rows=db.queryForList("""
          select s.*,w.code wallet_code,w.name wallet_name
          from fin_bank_statements s join fin_wallets w on w.id=s.wallet_id
          where s.id=?
          """,id);
        if(rows.isEmpty())throw new NoSuchElementException("Extracto bancario no encontrado");
        Map<String,Object> out=new LinkedHashMap<>(rows.get(0));
        List<Map<String,Object>> lines=db.queryForList("""
          select l.*,m.movement_number,m.description movement_description,
            m.movement_date,m.direction movement_direction,m.amount movement_amount
          from fin_bank_statement_lines l
          left join fin_money_movements m on m.id=l.matched_movement_id
          where l.statement_id=? order by l.line_no
          """,id);
        out.put("lines",lines);
        out.put("lineCount",lines.size());
        out.put("matchedCount",lines.stream().filter(l->l.get("matched_movement_id")!=null).count());
        return out;
    }

    @Transactional
    public Map<String,Object> create(StatementInput input,String actor){
        if(input==null||input.walletId()==null||input.dateFrom()==null||input.dateTo()==null)
            throw new IllegalArgumentException("Complete el banco y las fechas del extracto");
        if(input.dateFrom().isAfter(input.dateTo()))
            throw new IllegalArgumentException("La fecha inicial supera a la final");
        String ref=required(input.externalReference(),"Referencia del extracto",100).toUpperCase(Locale.ROOT);
        BigDecimal opening=decimal(input.openingBalance(),false);
        BigDecimal closing=decimal(input.closingBalance(),false);
        if(input.lines()==null||input.lines().isEmpty()||input.lines().size()>500)
            throw new IllegalArgumentException("Indique entre 1 y 500 movimientos del extracto");
        List<Map<String,Object>> wallet=db.queryForList("""
            select id,wallet_type,active,currency from fin_wallets where id=? for update
            """,input.walletId());
        if(wallet.size()!=1||!"BANK".equals(wallet.get(0).get("wallet_type"))
                ||!Boolean.TRUE.equals(wallet.get(0).get("active"))
                ||!"PEN".equals(wallet.get(0).get("currency")))
            throw new IllegalArgumentException("Solo puede importar un extracto de banco activo en PEN");

        BigDecimal calculated=opening;
        Set<String> references=new HashSet<>();
        for(BankLineInput line:input.lines()){
            if(line==null||line.transactionDate()==null
                  ||line.transactionDate().isBefore(input.dateFrom())
                  ||line.transactionDate().isAfter(input.dateTo()))
                throw new IllegalArgumentException("Una fecha de movimiento no pertenece al extracto");
            String key=required(line.externalReference(),"Referencia bancaria",100).toUpperCase(Locale.ROOT);
            if(!references.add(key))throw new IllegalArgumentException("Referencia repetida dentro del extracto: "+key);
            required(line.description(),"Descripción del movimiento",300);
            if(!Set.of("IN","OUT").contains(line.direction()))
                throw new IllegalArgumentException("Dirección bancaria inválida");
            BigDecimal amount=decimal(line.amount(),true);
            calculated="IN".equals(line.direction())?calculated.add(amount):calculated.subtract(amount);
        }
        if(calculated.compareTo(closing)!=0)
            throw new IllegalArgumentException("Los movimientos del extracto no explican el saldo final (calculado "
                +calculated+", informado "+closing+")");

        UUID id=UUID.randomUUID();
        Long n=db.queryForObject("select nextval('fin_bank_statement_seq')",Long.class);
        String number="EXT-"+String.format(Locale.ROOT,"%07d",n);
        db.update("""
            insert into fin_bank_statements(id,statement_number,wallet_id,external_reference,
                   date_from,date_to,opening_balance,closing_balance,created_by)
            values(?,?,?,?,?,?,?,?,?)
            """,id,number,input.walletId(),ref,input.dateFrom(),input.dateTo(),opening,closing,actor);
        int position=1;
        for(BankLineInput l:input.lines()){
            db.update("""
                insert into fin_bank_statement_lines(statement_id,line_no,transaction_date,
                         external_reference,description,direction,amount)
                values(?,?,?,?,?,?,?)
                """,id,position++,l.transactionDate(),
                   l.externalReference().trim().toUpperCase(Locale.ROOT),l.description().trim(),
                   l.direction(),decimal(l.amount(),true));
        }
        audit.recordAs(actor,"IMPORT","BANK_STATEMENT",id.toString(),
            number+" · "+ref+" · "+input.lines().size()+" movimientos",true);
        return statement(id);
    }

    public List<Map<String,Object>> candidates(UUID statementId,UUID lineId){
        Map<String,Object> statement=statement(statementId);
        @SuppressWarnings("unchecked") List<Map<String,Object>> lines=
            (List<Map<String,Object>>)statement.get("lines");
        Map<String,Object> line=lines.stream()
            .filter(l->lineId.equals(l.get("id"))).findFirst()
            .orElseThrow(()->new NoSuchElementException("Línea bancaria no encontrada"));
        if(line.get("matched_movement_id")!=null)return List.of();
        return db.queryForList("""
            select m.id,m.movement_number,m.wallet_id,m.movement_date,
                 m.direction,m.amount,m.description,m.counterparty
            from fin_money_movements m
            where m.wallet_id=? and m.direction=? and m.amount=?
              and m.movement_date between (?::date - interval '31 day')
                                      and (?::date + interval '31 day')
              and not exists (select 1 from fin_bank_statement_lines l where l.matched_movement_id=m.id)
            order by abs(m.movement_date-?::date),m.created_at desc limit 100
            """,statement.get("wallet_id"),line.get("direction"),line.get("amount"),
                line.get("transaction_date"),line.get("transaction_date"),line.get("transaction_date"));
    }

    @Transactional
    public Map<String,Object> match(UUID statementId,UUID lineId,MatchInput input,String actor){
        if(input==null||input.movementId()==null)
            throw new IllegalArgumentException("Seleccione un movimiento del ERP");
        Map<String,Object> bank=db.queryForMap(
            "select * from fin_bank_statements where id=? for update",statementId);
        if(!"OPEN".equals(bank.get("status")))
            throw new IllegalArgumentException("El extracto ya está conciliado");
        Map<String,Object> line=db.queryForMap(
            "select * from fin_bank_statement_lines where statement_id=? and id=? for update",
            statementId,lineId);
        UUID current=(UUID)line.get("matched_movement_id");
        if(current!=null){
            if(current.equals(input.movementId()))return statement(statementId);
            throw new IllegalArgumentException("La línea bancaria ya está conciliada con otro movimiento");
        }
        List<Map<String,Object>> money=db.queryForList("""
            select * from fin_money_movements where id=? and wallet_id=? for update
            """,input.movementId(),bank.get("wallet_id"));
        if(money.isEmpty())throw new IllegalArgumentException("Movimiento inexistente para ese banco");
        Map<String,Object> movement=money.get(0);
        if(!Objects.equals(line.get("direction"),movement.get("direction"))
            ||((BigDecimal)line.get("amount")).compareTo((BigDecimal)movement.get("amount"))!=0)
            throw new IllegalArgumentException("El importe y sentido deben coincidir exactamente");
        LocalDate bankDate=LocalDate.parse(String.valueOf(line.get("transaction_date")));
        LocalDate erpDate=LocalDate.parse(String.valueOf(movement.get("movement_date")));
        if(Math.abs(ChronoUnit.DAYS.between(bankDate,erpDate))>31)
            throw new IllegalArgumentException("La diferencia de fechas supera 31 días; requiere revisión");
        Integer already=db.queryForObject("""
            select count(*) from fin_bank_statement_lines where matched_movement_id=?
            """,Integer.class,input.movementId());
        if(already!=null&&already>0)
            throw new IllegalArgumentException("El movimiento del ERP ya fue conciliado con otro extracto");
        db.update("""
            update fin_bank_statement_lines
               set matched_movement_id=?,matched_by=?,matched_at=now()
             where id=? and statement_id=?
            """,input.movementId(),actor,lineId,statementId);
        audit.recordAs(actor,"MATCH","BANK_STATEMENT",statementId.toString(),
            "Línea "+lineId+" ligada al movimiento "+input.movementId(),true);
        return statement(statementId);
    }

    @Transactional
    public Map<String,Object> finish(UUID id,String actor){
        Map<String,Object> original=db.queryForMap(
            "select * from fin_bank_statements where id=? for update",id);
        if("RECONCILED".equals(original.get("status")))return statement(id);
        Integer unmatched=db.queryForObject("""
            select count(*) from fin_bank_statement_lines
            where statement_id=? and matched_movement_id is null
            """,Integer.class,id);
        if(unmatched==null||unmatched!=0)
            throw new IllegalArgumentException("Existen "+unmatched+" movimientos bancarios sin conciliar");
        db.update("""
            update fin_bank_statements set status='RECONCILED',
                    reconciled_by=?,reconciled_at=now() where id=?
            """,actor,id);
        audit.recordAs(actor,"RECONCILE","BANK_STATEMENT",id.toString(),
            "Extracto conciliado sin ajustes automáticos",true);
        return statement(id);
    }
}

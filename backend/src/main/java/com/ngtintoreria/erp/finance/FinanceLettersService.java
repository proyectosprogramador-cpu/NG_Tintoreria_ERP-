package com.ngtintoreria.erp.finance;

import com.ngtintoreria.erp.audit.AuditService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.*;

/**
 * Registro de instrumentos internos de cartera sobre la deuda ya existente.
 * No crea segunda obligación, asiento de devengo ni título valor legal.
 */
@Service
public class FinanceLettersService {
    private final JdbcTemplate db;
    private final ObligationService obligations;
    private final AuditService audit;

    public FinanceLettersService(JdbcTemplate db, ObligationService obligations, AuditService audit) {
        this.db=db; this.obligations=obligations; this.audit=audit;
    }

    public record CreateInput(UUID obligationId,LocalDate issueDate,LocalDate dueDate,
                              BigDecimal principal,String notes,String requestKey){}
    public record CancelInput(String reason){}
    public record RenewInput(LocalDate issueDate,LocalDate dueDate,String reason){}
    public record PayInput(UUID walletId,LocalDate date,BigDecimal amount,String requestKey){}

    private static String required(String raw,String label,int min,int max){
        String s=raw==null?"":raw.trim();
        if(s.length()<min||s.length()>max)
            throw new IllegalArgumentException(label+" debe contener entre "+min+" y "+max+" caracteres");
        return s;
    }
    private static BigDecimal positive(BigDecimal raw){
        if(raw==null)throw new IllegalArgumentException("Importe obligatorio");
        BigDecimal n;
        try{n=raw.setScale(2,RoundingMode.UNNECESSARY);}
        catch(ArithmeticException e){throw new IllegalArgumentException("El importe admite solo dos decimales");}
        if(n.signum()<=0||n.precision()>18)throw new IllegalArgumentException("Importe positivo fuera de rango");
        return n;
    }
    private static void side(String side){
        if(!Set.of("AR","AP").contains(side))
            throw new IllegalArgumentException("Tipo de letra inválido");
    }
    private static LocalDate date(Object value){
        return LocalDate.parse(String.valueOf(value));
    }
    private static BigDecimal asDecimal(Object raw){
        return raw instanceof BigDecimal b?b:new BigDecimal(String.valueOf(raw));
    }
    private Map<String,Object> obligationLocked(String kind,UUID id){
        List<Map<String,Object>> rows=db.queryForList(
                "select * from fin_obligations where id=? and side=? for update",id,kind);
        if(rows.isEmpty())throw new NoSuchElementException("Obligación no encontrada para esta letra");
        return rows.get(0);
    }
    private Map<String,Object> letterLocked(String kind,UUID id){
        List<Map<String,Object>> head=db.queryForList(
                "select obligation_id from fin_letters where id=? and side=?",id,kind);
        if(head.isEmpty())throw new NoSuchElementException("Letra no encontrada");
        UUID obligationId=(UUID)head.get(0).get("obligation_id");
        obligationLocked(kind,obligationId);
        List<Map<String,Object>> rows=db.queryForList(
                "select * from fin_letters where id=? and side=? for update",id,kind);
        if(rows.isEmpty())throw new NoSuchElementException("Letra no encontrada");
        if(!Objects.equals(rows.get(0).get("obligation_id"),obligationId))
            throw new IllegalArgumentException("Inconsistencia de obligación vinculada");
        return rows.get(0);
    }
    private BigDecimal reserved(UUID obligationId){
        return db.queryForObject("""
            select coalesce(sum(principal-applied),0)
            from fin_letters
            where obligation_id=? and status in ('REGISTERED','ACCEPTED')
            """,BigDecimal.class,obligationId);
    }

    private String select(){
        return """
            select l.*,o.document_reference,o.reference_number obligation_number,
                   o.total obligation_total,o.applied obligation_applied,
                   (o.total-o.applied) obligation_outstanding,
                   coalesce(c.name,s.name) party_name,
                   (l.principal-l.applied) remaining,
                   case when l.status='ACCEPTED' and l.applied=l.principal then 'PAID'
                        when l.status='ACCEPTED' and l.applied>0 then 'PARTIAL'
                        else l.status end effective_status
            from fin_letters l join fin_obligations o on o.id=l.obligation_id
                 left join clients c on c.id=o.client_id
                 left join suppliers s on s.id=o.supplier_id
            """;
    }
    public List<Map<String,Object>> list(String kind){
        side(kind);
        return db.queryForList(select()+" where l.side=? order by l.created_at desc,l.letter_number desc limit 500",kind);
    }
    public Map<String,Object> detail(String kind,UUID id){
        side(kind);
        List<Map<String,Object>> rows=db.queryForList(select()+" where l.side=? and l.id=?",kind,id);
        if(rows.isEmpty())throw new NoSuchElementException("Letra no encontrada");
        Map<String,Object> result=new LinkedHashMap<>(rows.get(0));
        result.put("payments",db.queryForList("""
            select p.id,p.allocation_id,p.amount,p.request_key,p.created_by,p.created_at,
                   p.compensation_id,a.applied_date,a.wallet_id,w.name wallet_name,
                   m.movement_number,c.evidence_reference compensation_evidence,
                   c.reason compensation_reason
            from fin_letter_payments p
            join fin_allocations a on a.id=p.allocation_id
            join fin_wallets w on w.id=a.wallet_id
            join fin_money_movements m on m.id=a.movement_id
            left join fin_allocation_compensations c on c.id=p.compensation_id
            where p.letter_id=? order by p.created_at,p.id
            """,id));
        return result;
    }
    @Transactional
    public Map<String,Object> create(String kind,CreateInput input,String actor){
        side(kind);
        if(input==null||input.obligationId()==null||input.issueDate()==null||input.dueDate()==null)
            throw new IllegalArgumentException("Complete la obligación y las fechas de la letra");
        BigDecimal principal=positive(input.principal());
        String requestKey=required(input.requestKey(),"Identificador de registro",1,80);
        if(input.dueDate().isBefore(input.issueDate()))
            throw new IllegalArgumentException("El vencimiento no puede preceder la fecha de registro");
        String notes=input.notes()==null||input.notes().isBlank()?null:input.notes().trim();
        if(notes!=null&&notes.length()>500)
            throw new IllegalArgumentException("Observaciones demasiado largas");
        Map<String,Object> debt=obligationLocked(kind,input.obligationId());
        List<Map<String,Object>> existing=db.queryForList("select * from fin_letters where request_key=?",requestKey);
        if(!existing.isEmpty()){
            Map<String,Object> first=existing.get(0);
            if(!kind.equals(first.get("side"))||
                !input.obligationId().equals(first.get("obligation_id"))||
                !input.issueDate().equals(date(first.get("issue_date")))||
                !input.dueDate().equals(date(first.get("due_date")))||
                principal.compareTo(asDecimal(first.get("principal")))!=0||
                !Objects.equals(notes,first.get("notes")))
                throw new IllegalArgumentException("La clave ya corresponde a otra letra");
            return detail(kind,(UUID)first.get("id"));
        }
        if(input.issueDate().isBefore(date(debt.get("issue_date"))))
            throw new IllegalArgumentException("La fecha de la letra no puede preceder al documento origen");
        BigDecimal remaining=asDecimal(debt.get("total")).subtract(asDecimal(debt.get("applied")));
        BigDecimal available=remaining.subtract(reserved(input.obligationId()));
        if(principal.compareTo(available)>0)
            throw new IllegalArgumentException("Principal mayor que el saldo libre de la obligación: "+available);
        UUID id=insert(kind,input.obligationId(),null,input.issueDate(),input.dueDate(),
                       principal,notes,requestKey,actor);
        audit.recordAs(actor,"REGISTER","FINANCE_LETTER",id.toString(),
                       "Letra interna por "+principal+" ligada a "+input.obligationId(),true);
        return detail(kind,id);
    }
    private UUID insert(String kind,UUID obligationId,UUID previous,LocalDate issued,
                        LocalDate due,BigDecimal principal,String notes,String requestKey,String actor){
        Long n=db.queryForObject("select nextval('fin_letter_seq')",Long.class);
        String number=("AR".equals(kind)?"LC-":"LP-")+String.format(Locale.ROOT,"%07d",n);
        UUID id=UUID.randomUUID();
        db.update("""
            insert into fin_letters(id,letter_number,request_key,side,obligation_id,previous_letter_id,
                                    issue_date,due_date,principal,notes,created_by)
            values(?,?,?,?,?,?,?,?,?,?,?)
            """,id,number,requestKey,kind,obligationId,previous,issued,due,principal,notes,actor);
        return id;
    }

    @Transactional
    public Map<String,Object> accept(String kind,UUID id,String actor){
        side(kind);
        Map<String,Object> current=letterLocked(kind,id);
        if("ACCEPTED".equals(current.get("status")))return detail(kind,id);
        if(!"REGISTERED".equals(current.get("status")))
            throw new IllegalArgumentException("Esta letra no puede aceptarse en su estado actual");
        db.update("update fin_letters set status='ACCEPTED',accepted_by=?,accepted_at=now() where id=?",actor,id);
        audit.recordAs(actor,"ACCEPT","FINANCE_LETTER",id.toString(),"Aceptación administrativa interna",true);
        return detail(kind,id);
    }

    @Transactional
    public Map<String,Object> cancel(String kind,UUID id,CancelInput input,String actor){
        side(kind);
        String reason=required(input==null?null:input.reason(),"Motivo de cancelación",10,500);
        Map<String,Object> current=letterLocked(kind,id);
        if("CANCELLED".equals(current.get("status"))){
            if(Objects.equals(current.get("cancel_reason"),reason))return detail(kind,id);
            throw new IllegalArgumentException("La letra ya fue cancelada con un motivo diferente");
        }
        if(!Set.of("REGISTERED","ACCEPTED").contains(current.get("status")))
            throw new IllegalArgumentException("La letra no admite cancelación administrativa");
        if(asDecimal(current.get("applied")).signum()>0)
            throw new IllegalArgumentException("No se puede cancelar una letra con pagos aplicados; requiere compensación");
        db.update("""
            update fin_letters set status='CANCELLED',cancel_reason=?,cancelled_by=?,cancelled_at=now()
            where id=?
            """,reason,actor,id);
        audit.recordAs(actor,"CANCEL","FINANCE_LETTER",id.toString(),reason,true);
        return detail(kind,id);
    }

    @Transactional
    public Map<String,Object> renew(String kind,UUID id,RenewInput input,String actor){
        side(kind);
        String reason=required(input==null?null:input.reason(),"Motivo de renovación",10,500);
        if(input.issueDate()==null||input.dueDate()==null)
            throw new IllegalArgumentException("Indique las nuevas fechas de la letra");
        Map<String,Object> current=letterLocked(kind,id);
        if("RENEWED".equals(current.get("status"))){
            List<Map<String,Object>> children=db.queryForList(
                "select id,issue_date,due_date from fin_letters where previous_letter_id=?",id);
            if(children.size()==1 && reason.equals(current.get("renew_reason"))
               &&Objects.equals(String.valueOf(children.get(0).get("issue_date")),String.valueOf(input.issueDate()))
               &&Objects.equals(String.valueOf(children.get(0).get("due_date")),String.valueOf(input.dueDate())))
                return detail(kind,(UUID)children.get(0).get("id"));
            throw new IllegalArgumentException("La letra ya fue renovada con datos diferentes");
        }
        if(!"ACCEPTED".equals(current.get("status")))
            throw new IllegalArgumentException("Solo puede renovarse una letra aceptada");
        // Restricción deliberada: el canje de letras parcialmente cobradas
        // necesita una operación especial de cartera y compensaciones.
        if(asDecimal(current.get("applied")).signum()!=0)
            throw new IllegalArgumentException("La renovación de letras con abonos parciales aún no está habilitada");
        if(input.issueDate().isBefore(date(current.get("issue_date")))
                ||!input.dueDate().isAfter(date(current.get("due_date")))
                ||input.dueDate().isBefore(input.issueDate()))
            throw new IllegalArgumentException("La nueva fecha de vencimiento debe ser posterior y válida");
        db.update("""
            update fin_letters set status='RENEWED',renew_reason=?,renewed_by=?,renewed_at=now()
            where id=?
            """,reason,actor,id);
        String memo="Renovación de "+current.get("letter_number")+": "+reason;
        if(memo.length()>500)memo=memo.substring(0,500);
        UUID renewed=insert(kind,(UUID)current.get("obligation_id"),id,input.issueDate(),
                            input.dueDate(),(BigDecimal)current.get("principal"),memo,"RENEW:"+id,actor);
        audit.recordAs(actor,"RENEW","FINANCE_LETTER",id.toString(),
                       "Nueva letra "+renewed+" · "+reason,true);
        return detail(kind,renewed);
    }

    @Transactional
    public Map<String,Object> pay(String kind,UUID id,PayInput input,String actor){
        side(kind);
        if(input==null||input.walletId()==null||input.date()==null)
            throw new IllegalArgumentException("Indique caja/banco y fecha del cobro o pago");
        BigDecimal amount=positive(input.amount());
        String key=required(input.requestKey(),"Clave de operación",1,70);
        Map<String,Object> letter=letterLocked(kind,id);
        List<Map<String,Object>> previous=db.queryForList("""
            select p.letter_id,p.amount,a.wallet_id,a.applied_date
            from fin_letter_payments p join fin_allocations a on a.id=p.allocation_id
            where p.request_key=?
            """,key);
        if(!previous.isEmpty()){
            Map<String,Object> p=previous.get(0);
            if(!Objects.equals(p.get("letter_id"),id)||
               !Objects.equals(p.get("wallet_id"),input.walletId())||
               !Objects.equals(String.valueOf(p.get("applied_date")),String.valueOf(input.date()))||
               asDecimal(p.get("amount")).compareTo(amount)!=0)
                throw new IllegalArgumentException("Esta clave ya corresponde a un pago de otra letra");
            return detail(kind,id);
        }
        if(!"ACCEPTED".equals(letter.get("status")))
            throw new IllegalArgumentException("La letra debe estar aceptada y no renovada/cancelada");
        if(input.date().isBefore(date(letter.get("issue_date"))))
            throw new IllegalArgumentException("El pago no puede tener fecha anterior a la letra");
        if(amount.compareTo(asDecimal(letter.get("principal")).subtract(asDecimal(letter.get("applied"))))>0)
            throw new IllegalArgumentException("El abono supera el saldo pendiente de la letra");
        Map<String,Object> debt=obligationLocked(kind,(UUID)letter.get("obligation_id"));
        if(amount.compareTo(asDecimal(debt.get("total")).subtract(asDecimal(debt.get("applied"))))>0)
            throw new IllegalArgumentException("El abono supera el saldo pendiente del documento original");
        // ObligationService genera el ÚNICO asiento y movimiento monetario.
        // El auxiliar de letras solo referencia la aplicación registrada.
        String paymentKey="LTR:"+key;
        obligations.settleFromLetter(kind,(UUID)letter.get("obligation_id"),
            new ObligationService.SettleInput(input.walletId(),input.date(),amount,paymentKey),actor);
        List<Map<String,Object>> allocations=db.queryForList(
            "select id from fin_allocations where idempotency_key=?",paymentKey);
        if(allocations.size()!=1)throw new IllegalArgumentException("No se pudo vincular el abono con el auxiliar");
        UUID allocationId=(UUID)allocations.get(0).get("id");
        db.update("""
            insert into fin_letter_payments(letter_id,allocation_id,amount,request_key,created_by)
            values(?,?,?,?,?)
            """,id,allocationId,amount,key,actor);
        db.update("update fin_letters set applied=applied+? where id=?",amount,id);
        audit.recordAs(actor,"APPLY","FINANCE_LETTER",id.toString(),
                       "Abono "+amount+" aplicado a "+letter.get("letter_number"),true);
        return detail(kind,id);
    }
}

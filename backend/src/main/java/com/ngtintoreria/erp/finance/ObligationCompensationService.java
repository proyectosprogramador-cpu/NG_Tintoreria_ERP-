package com.ngtintoreria.erp.finance;

import com.ngtintoreria.erp.audit.AuditService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

/**
 * Compensación de un cobro/pago ya aplicado. No anula documentos fiscales ni
 * realiza operaciones bancarias externas. Exige confirmación y referencia
 * del movimiento económico inverso realizado y verificado por el responsable.
 */
@Service
public class ObligationCompensationService {
    private final JdbcTemplate db;
    private final FinanceService treasury;
    private final ObligationService obligations;
    private final AuditService audit;

    public ObligationCompensationService(JdbcTemplate db,FinanceService treasury,
                                         ObligationService obligations,AuditService audit){
        this.db=db;this.treasury=treasury;this.obligations=obligations;this.audit=audit;
    }

    public record CompensationInput(LocalDate date,String reason,String evidenceReference,
                                    String requestKey,Boolean confirmedCashEffect){}

    private static String required(String raw,String title,int min,int max){
        String value=raw==null?"":raw.trim();
        if(value.length()<min||value.length()>max)
            throw new IllegalArgumentException(title+" debe tener entre "+min+" y "+max+" caracteres");
        return value;
    }
    private static String side(String side){
        if(!Set.of("AR","AP").contains(side))throw new IllegalArgumentException("Auxiliar financiero inválido");
        return side;
    }
    private static BigDecimal decimal(Object value){
        if(value instanceof BigDecimal b)return b;
        return new BigDecimal(String.valueOf(value));
    }
    private static void sameCompensation(Map<String,Object> original,UUID allocation,
                                          LocalDate date,String reason,String evidence,String key){
        if(!Objects.equals(original.get("allocation_id"),allocation)
                ||!Objects.equals(String.valueOf(original.get("compensation_date")),String.valueOf(date))
                ||!Objects.equals(original.get("reason"),reason)
                ||!Objects.equals(original.get("evidence_reference"),evidence)
                ||!Objects.equals(original.get("request_key"),key))
            throw new IllegalArgumentException("La compensación ya se registró con otros datos. No puede modificarse.");
    }

    @Transactional
    public Map<String,Object> compensate(String kind,UUID obligationId,UUID allocationId,
                                         CompensationInput input,String actor){
        side(kind);
        if(input==null||input.date()==null||obligationId==null||allocationId==null)
            throw new IllegalArgumentException("Indique la obligación, aplicación y fecha");
        if(!Boolean.TRUE.equals(input.confirmedCashEffect()))
            throw new IllegalArgumentException("Confirme que se efectuó y verificó el movimiento monetario inverso");
        String reason=required(input.reason(),"Motivo de compensación",10,500);
        String evidence=required(input.evidenceReference(),"Referencia del sustento",6,120);
        String key=required(input.requestKey(),"Identificador de compensación",1,80);

        // Igual secuencia de bloqueo obligación -> caja/banco que en el cobro/pago original.
        List<Map<String,Object>> locked=db.queryForList(
            "select * from fin_obligations where id=? and side=? for update",obligationId,kind);
        if(locked.isEmpty())throw new NoSuchElementException("Obligación no encontrada");
        Map<String,Object> debt=locked.get(0);
        List<Map<String,Object>> allocations=db.queryForList(
            "select * from fin_allocations where id=? and obligation_id=? for update",allocationId,obligationId);
        if(allocations.isEmpty())throw new NoSuchElementException("Aplicación no encontrada");
        Map<String,Object> allocation=allocations.get(0);
        // El origen permanece inmutable. No se permite compensar una aplicación dos veces.
        List<Map<String,Object>> prior=db.queryForList(
            "select * from fin_allocation_compensations where allocation_id=?",allocationId);
        if(!prior.isEmpty()){
            sameCompensation(prior.get(0),allocationId,input.date(),reason,evidence,key);
            return obligations.detail(kind,obligationId);
        }
        List<Map<String,Object>> used=db.queryForList(
            "select allocation_id from fin_allocation_compensations where request_key=?",key);
        if(!used.isEmpty())
            throw new IllegalArgumentException("Este identificador ya corresponde a otra compensación");
        LocalDate appliedDate=LocalDate.parse(String.valueOf(allocation.get("applied_date")));
        if(input.date().isBefore(appliedDate))
            throw new IllegalArgumentException("La fecha de compensación no puede anteceder al cobro o pago");
        BigDecimal amount=decimal(allocation.get("amount"));
        if(decimal(debt.get("applied")).compareTo(amount)<0)
            throw new IllegalArgumentException("Saldo aplicado insuficiente para compensación");

        // Verificar el movimiento monetario original y la cuenta de contrapartida.
        List<Map<String,Object>> original=db.queryForList(
            "select * from fin_money_movements where id=? and wallet_id=?",
            allocation.get("movement_id"),allocation.get("wallet_id"));
        if(original.size()!=1)
            throw new IllegalArgumentException("No se encontró el movimiento monetario original");
        Map<String,Object> movement=original.get(0);
        String originalDirection="AR".equals(kind)?"IN":"OUT";
        if(!originalDirection.equals(movement.get("direction"))
                ||decimal(movement.get("amount")).compareTo(amount)!=0
                ||!Objects.equals(movement.get("counter_account_id"),debt.get("control_account_id")))
            throw new IllegalArgumentException("El movimiento original no coincide con la obligación");

        String counterpartyTable="AR".equals(kind)?"clients":"suppliers";
        UUID counterpartyId=(UUID)debt.get("AR".equals(kind)?"client_id":"supplier_id");
        String party=db.queryForObject("select name from "+counterpartyTable+" where id=?",
                                      String.class,counterpartyId);
        String reverseDirection="AR".equals(kind)?"OUT":"IN";
        String description=("AR".equals(kind)?"Devolución de cobro ":"Recuperación de pago ")
                          +debt.get("reference_number")+" · "+reason;
        if(description.length()>350)description=description.substring(0,350);

        // Treasury posts the inverse debit/credit in the SAME open period transaction,
        // creates a distinct audit trail, and rejects insufficient cash for AR refunds.
        FinanceService.MovementInput reverse=new FinanceService.MovementInput(
            (UUID)allocation.get("wallet_id"),input.date(),reverseDirection,amount,
            description,party,(UUID)debt.get("control_account_id"),"ARAP:COMP:"+key);
        Map<String,Object> compensated=treasury.recordMovement(reverse,actor);
        UUID movementId=(UUID)compensated.get("id");
        UUID compensationId=UUID.randomUUID();
        db.update("""
            insert into fin_allocation_compensations(id,allocation_id,obligation_id,
              compensating_movement_id,compensation_date,amount,reason,evidence_reference,
              request_key,created_by)
            values(?,?,?,?,?,?,?,?,?,?)
            """,compensationId,allocationId,obligationId,movementId,input.date(),amount,
               reason,evidence,key,actor);
        // Si el cobro/pago correspondía a una letra, reabrir también su saldo.
        // No se permite compensar pagos históricos de una letra ya renovada:
        // el canje necesita su propio procedimiento de cartera.
        List<Map<String,Object>> letterPayment=db.queryForList("""
            select p.id payment_id,p.letter_id,p.amount,p.compensation_id,l.status
            from fin_letter_payments p join fin_letters l on l.id=p.letter_id
            where p.allocation_id=?
            for update of p,l
            """,allocationId);
        if(!letterPayment.isEmpty()){
            Map<String,Object> linked=letterPayment.get(0);
            if("RENEWED".equals(linked.get("status")))
                throw new IllegalArgumentException(
                    "No se puede compensar un pago de letra ya renovada; requiere revisión de cartera");
            if(linked.get("compensation_id")!=null)
                throw new IllegalArgumentException("Este pago de letra ya está compensado");
            if(((BigDecimal)linked.get("amount")).compareTo(amount)!=0)
                throw new IllegalArgumentException("El monto de la letra no coincide con la compensación");
            int updatedLetter=db.update("""
                update fin_letters set applied=applied-?
                where id=? and applied>=?
                """,amount,linked.get("letter_id"),amount);
            if(updatedLetter!=1)
                throw new IllegalArgumentException("No se pudo restaurar el saldo de la letra");
            db.update("update fin_letter_payments set compensation_id=? where id=?",
                compensationId,linked.get("payment_id"));
        }
        int updated=db.update("""
              update fin_obligations set applied=applied-?
              where id=? and applied>=?
              """,amount,obligationId,amount);
        if(updated!=1)throw new IllegalArgumentException("No fue posible restaurar el saldo pendiente");
        audit.recordAs(actor,"COMPENSATE","AR".equals(kind)?"RECEIVABLE":"PAYABLE",
                       obligationId.toString(),
                       "Aplicación "+allocationId+" compensada · "+evidence+" · S/ "+amount,true);
        return obligations.detail(kind,obligationId);
    }
}

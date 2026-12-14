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
public class ObligationService {
    private final JdbcTemplate db;
    private final FinanceService treasury;
    private final AuditService audit;
    public ObligationService(JdbcTemplate db,FinanceService treasury,AuditService audit){
        this.db=db;this.treasury=treasury;this.audit=audit;
    }
    public record CreateInput(UUID partyId,String sourceKind,String documentType,String documentReference,
                              UUID controlAccountId,UUID salesOrderId,UUID purchaseOrderId,
                              LocalDate issueDate,LocalDate dueDate,BigDecimal total,String notes){}
    public record SettleInput(UUID walletId,LocalDate date,BigDecimal amount,String idempotencyKey){}

    private static String required(String value,String name,int max){
        String s=value==null?"":value.trim();
        if(s.isBlank()||s.length()>max)throw new IllegalArgumentException(name+" obligatorio (máx. "+max+" caracteres)");
        return s;
    }
    private static BigDecimal positive(BigDecimal value){
        if(value==null)throw new IllegalArgumentException("Importe obligatorio");
        try{BigDecimal n=value.setScale(2,RoundingMode.UNNECESSARY);
            if(n.signum()<=0||n.precision()>18)throw new IllegalArgumentException("Importe positivo fuera de rango");
            return n;
        }catch(ArithmeticException e){throw new IllegalArgumentException("El importe solo permite dos decimales");}
    }
    private static String side(String value){
        if(!Set.of("AR","AP").contains(value))throw new IllegalArgumentException("Tipo de obligación inválido");
        return value;
    }
    private String partyName(String type,UUID id){
        if(id==null)throw new IllegalArgumentException("Seleccione cliente o proveedor");
        String table="AR".equals(type)?"clients":"suppliers";
        List<String> names=db.query("select name from "+table+" where id=? and active=true",
                (rs,i)->rs.getString(1),id);
        if(names.isEmpty())throw new IllegalArgumentException("Cliente o proveedor inexistente/inactivo");
        return names.get(0);
    }
    private void validOrder(String type,UUID partyId,UUID salesId,UUID purchaseId){
        if("AR".equals(type)){
            if(purchaseId!=null)throw new IllegalArgumentException("Una deuda por cobrar no puede vincularse a una OC");
            if(salesId!=null){
                List<UUID> matches=db.query("select client_id from sales_orders where id=? and status<>'CANCELLED'",
                        (rs,i)->(UUID)rs.getObject(1),salesId);
                if(matches.size()!=1||!partyId.equals(matches.get(0)))
                    throw new IllegalArgumentException("El pedido no pertenece al cliente o está cancelado");
            }
        }else{
            if(salesId!=null)throw new IllegalArgumentException("Una deuda por pagar no puede vincularse a un pedido de venta");
            if(purchaseId!=null){
                List<UUID> matches=db.query("select supplier_id from purchase_orders where id=? and status<>'CANCELLED'",
                        (rs,i)->(UUID)rs.getObject(1),purchaseId);
                if(matches.size()!=1||!partyId.equals(matches.get(0)))
                    throw new IllegalArgumentException("La OC no pertenece al proveedor o está cancelada");
            }
        }
    }
    private void controlAccount(String type,UUID id){
        if(id==null)throw new IllegalArgumentException("Seleccione la cuenta contable de control");
        List<Map<String,Object>> accounts=db.queryForList("select kind,active from fin_accounts where id=?",id);
        String expected="AR".equals(type)?"ASSET":"LIABILITY";
        if(accounts.size()!=1||!Boolean.TRUE.equals(accounts.get(0).get("active"))
                ||!expected.equals(accounts.get(0).get("kind")))
            throw new IllegalArgumentException("CxC requiere cuenta activa de activo; CxP requiere cuenta activa de pasivo");
    }

    @Transactional
    public Map<String,Object> create(String type,CreateInput data,String actor){
        side(type);
        if(data==null)throw new IllegalArgumentException("Complete el documento");
        String source=required(data.sourceKind(),"Origen",20).toUpperCase(Locale.ROOT);
        String docType=required(data.documentType(),"Tipo de documento",20).toUpperCase(Locale.ROOT);
        if(!Set.of("SUNAT_REGISTERED","OPENING","INTERNAL").contains(source))
            throw new IllegalArgumentException("Origen de documento no admitido");
        if(("OPENING".equals(source)&&!"OPENING".equals(docType))||
           ("INTERNAL".equals(source)&&!"INTERNAL".equals(docType))||
           ("SUNAT_REGISTERED".equals(source)&&!Set.of("INVOICE","RECEIPT","OTHER").contains(docType)))
            throw new IllegalArgumentException("El tipo de documento no corresponde al origen");
        String reference=required(data.documentReference(),"Referencia",100).toUpperCase(Locale.ROOT);
        String party=partyName(type,data.partyId());
        controlAccount(type,data.controlAccountId());
        validOrder(type,data.partyId(),data.salesOrderId(),data.purchaseOrderId());
        if(data.issueDate()==null||data.dueDate()==null||data.dueDate().isBefore(data.issueDate()))
            throw new IllegalArgumentException("Las fechas de emisión y vencimiento son inválidas");
        if(data.notes()!=null&&data.notes().length()>500)
            throw new IllegalArgumentException("Observaciones demasiado extensas");
        BigDecimal amount=positive(data.total());
        String seq="AR".equals(type)?"fin_receivable_seq":"fin_payable_seq";
        Long n=db.queryForObject("select nextval('"+seq+"')",Long.class);
        String number=("AR".equals(type)?"CXC-":"CXP-")+String.format(Locale.ROOT,"%07d",n);
        UUID id=UUID.randomUUID();
        db.update("""
            insert into fin_obligations(id,reference_number,side,client_id,supplier_id,control_account_id,
                source_kind,document_type,document_reference,sales_order_id,purchase_order_id,
                issue_date,due_date,total,notes,created_by)
            values(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)
            """,id,number,type,"AR".equals(type)?data.partyId():null,
            "AP".equals(type)?data.partyId():null,data.controlAccountId(),source,docType,
            reference,data.salesOrderId(),data.purchaseOrderId(),
            data.issueDate(),data.dueDate(),amount,data.notes(),actor);
        audit.recordAs(actor,"REGISTER","AR".equals(type)?"RECEIVABLE":"PAYABLE",id.toString(),
                number+" · "+party+" · "+amount,true);
        return detail(type,id);
    }

    private String query(){
        return """
            select o.*,coalesce(c.name,s.name) party_name,
                   (o.total-o.applied) outstanding,
                   case when o.applied=o.total then 'PAID'
                        when o.applied>0 then 'PARTIAL'
                        when o.due_date<current_date then 'OVERDUE'
                        else 'OPEN' end payment_status
            from fin_obligations o
            left join clients c on c.id=o.client_id
            left join suppliers s on s.id=o.supplier_id
            """;
    }
    public List<Map<String,Object>> list(String type){
        side(type);
        return db.queryForList(query()+" where o.side=? order by o.created_at desc limit 500",type);
    }
    public Map<String,Object> detail(String type,UUID id){
        side(type);
        List<Map<String,Object>> rows=db.queryForList(query()+" where o.id=? and o.side=?",id,type);
        if(rows.isEmpty())throw new NoSuchElementException("Obligación no encontrada");
        Map<String,Object> result=new LinkedHashMap<>(rows.get(0));
        result.put("allocations",db.queryForList("""
            select a.id,a.movement_id,m.movement_number,a.wallet_id,w.name wallet_name,
                   a.applied_date,a.amount,a.created_by,a.created_at,
                   case when cmp.id is null then 'ACTIVE' else 'COMPENSATED' end allocation_status,
                   cmp.id compensation_id,cmp.compensating_movement_id,
                   cmp.compensation_date,cmp.reason compensation_reason,
                   cmp.evidence_reference,cmp.created_by compensated_by,
                   inverse.movement_number compensating_movement_number
            from fin_allocations a
            join fin_money_movements m on m.id=a.movement_id
            join fin_wallets w on w.id=a.wallet_id
            left join fin_allocation_compensations cmp on cmp.allocation_id=a.id
            left join fin_money_movements inverse on inverse.id=cmp.compensating_movement_id
            where a.obligation_id=? order by a.created_at,a.id
            """,id));
        return result;
    }
    public Map<String,Object> summary(String type){
        side(type);
        return db.queryForMap("""
             select count(*) documents,
               coalesce(sum(total),0) total,
               coalesce(sum(applied),0) applied,
               coalesce(sum(total-applied),0) outstanding,
               count(*) filter (where applied<total and due_date<current_date) overdue_documents
             from fin_obligations where side=?
             """,type);
    }

    private Map<String,Object> compareRepeat(Map<String,Object> existing,UUID id,SettleInput input,BigDecimal amount){
        if(!id.equals(existing.get("obligation_id")) ||
           !Objects.equals(existing.get("wallet_id"),input.walletId())||
           !Objects.equals(String.valueOf(existing.get("applied_date")),String.valueOf(input.date()))||
           ((BigDecimal)existing.get("amount")).compareTo(amount)!=0)
            throw new IllegalArgumentException("La clave de operación ya pertenece a otro cobro/pago");
        return existing;
    }

    @Transactional
    public Map<String,Object> settle(String type,UUID obligationId,SettleInput data,String actor){
        return settleInternal(type,obligationId,data,actor,false);
    }

    /** Called only by FinanceLettersService, inside the same DB transaction. */
    Map<String,Object> settleFromLetter(String type,UUID obligationId,SettleInput data,String actor){
        return settleInternal(type,obligationId,data,actor,true);
    }

    private Map<String,Object> settleInternal(String type,UUID obligationId,SettleInput data,
                                               String actor,boolean fromLetter){
        side(type);
        if(data==null||data.walletId()==null||data.date()==null)
            throw new IllegalArgumentException("Indique caja o banco y fecha");
        BigDecimal amount=positive(data.amount());
        String key=required(data.idempotencyKey(),"Identificador del cobro/pago",80);
        List<Map<String,Object>> locked=db.queryForList(
                "select * from fin_obligations where id=? and side=? for update",obligationId,type);
        if(locked.isEmpty())throw new NoSuchElementException("Obligación no encontrada");
        Map<String,Object> obligation=locked.get(0);
        List<Map<String,Object>> repeats=db.queryForList(
                "select * from fin_allocations where idempotency_key=?",key);
        if(!repeats.isEmpty()){
            compareRepeat(repeats.get(0),obligationId,data,amount);
            return detail(type,obligationId);
        }
        BigDecimal remaining=((BigDecimal)obligation.get("total")).subtract(
                (BigDecimal)obligation.get("applied"));
        if(amount.compareTo(remaining)>0)
            throw new IllegalArgumentException("El cobro o pago supera el saldo pendiente");
        if(remaining.signum()<=0)
            throw new IllegalArgumentException("La obligación ya está cancelada");
        // Amounts committed to active letters must not also be settled as a
        // normal account payment. A letter payment uses settleFromLetter after
        // checking its individual unpaid principal under the obligation lock.
        if(!fromLetter){
            BigDecimal reserved=db.queryForObject("""
                select coalesce(sum(principal-applied),0)
                from fin_letters
                where obligation_id=? and status in ('REGISTERED','ACCEPTED')
                """,BigDecimal.class,obligationId);
            BigDecimal free=remaining.subtract(reserved);
            if(amount.compareTo(free)>0)
                throw new IllegalArgumentException(
                    "El monto disponible sin letras es "+free+"; registre el pago desde la letra correspondiente");
        }
        UUID partnerId=(UUID)obligation.get("AR".equals(type)?"client_id":"supplier_id");
        // Se permite cobrar/pagar obligaciones históricas aun si luego el tercero se inactivó.
        String table="AR".equals(type)?"clients":"suppliers";
        String partner=db.queryForObject("select name from "+table+" where id=?",
                String.class,partnerId);
        String direction="AR".equals(type)?"IN":"OUT";
        String concept=("AR".equals(type)?"Cobro ":"Pago ")+obligation.get("reference_number")+
                " / "+obligation.get("document_reference");
        // El asiento de aplicación afecta la cuenta control. El asiento de devengo
        // de la obligación sigue pendiente de registro/concilación contable.
        FinanceService.MovementInput movement=new FinanceService.MovementInput(
                data.walletId(),data.date(),direction,amount,concept,partner,
                (UUID)obligation.get("control_account_id"),"ARAP:"+key);
        Map<String,Object> moved=treasury.recordMovement(movement,actor);
        UUID movementId=(UUID)moved.get("id");
        db.update("""
            insert into fin_allocations(obligation_id,movement_id,wallet_id,applied_date,amount,
                                        idempotency_key,created_by)
            values(?,?,?,?,?,?,?)
            """,obligationId,movementId,data.walletId(),data.date(),amount,key,actor);
        db.update("update fin_obligations set applied=applied+? where id=?",amount,obligationId);
        audit.recordAs(actor,"APPLY","AR".equals(type)?"RECEIVABLE":"PAYABLE",
                obligationId.toString(),concept+" · "+amount,true);
        return detail(type,obligationId);
    }
}

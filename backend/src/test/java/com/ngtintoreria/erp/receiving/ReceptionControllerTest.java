package com.ngtintoreria.erp.receiving;

import com.ngtintoreria.erp.audit.AuditService;
import com.ngtintoreria.erp.crm.ClientRepository;
import com.ngtintoreria.erp.sales.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class ReceptionControllerTest {
    private FabricReceptionRepository receptions;
    private ReceptionRollRepository rolls;
    private SalesOrderRepository orders;
    private ReceptionEventRepository events;
    private ReceptionController controller;
    private Authentication auth;
    private SalesOrder order;
    private final List<SalesOrderItem> items=new ArrayList<>();
    private final Map<UUID,FabricReception> savedReceptions=new LinkedHashMap<>();
    private final Map<UUID,ReceptionRoll> savedRolls=new LinkedHashMap<>();

    @BeforeEach void setup(){
        receptions=mock(FabricReceptionRepository.class);rolls=mock(ReceptionRollRepository.class);
        orders=mock(SalesOrderRepository.class);events=mock(ReceptionEventRepository.class);
        SalesOrderItemRepository orderItems=mock(SalesOrderItemRepository.class);
        controller=new ReceptionController(receptions,rolls,events,mock(ReceptionAttachmentRepository.class),
                mock(ReceptionStorageService.class),orders,orderItems,mock(SalesOrderEventRepository.class),
                mock(ClientRepository.class),mock(AuditService.class));
        order=new SalesOrder();setId(order,UUID.randomUUID());order.setClientId(UUID.randomUUID());
        order.setOrderNumber("PED-000011");order.setStatus("PARTIALLY_RECEIVED");
        auth=mock(Authentication.class);when(auth.getName()).thenReturn("Almacén");
        when(auth.getAuthorities()).thenAnswer(x->List.of(new SimpleGrantedAuthority("RECEPTIONS_RELEASE")));
        when(orders.findById(order.getId())).thenReturn(Optional.of(order));
        when(orders.findLockedById(order.getId())).thenReturn(Optional.of(order));
        when(orderItems.findBySalesOrderIdOrderByLineNo(order.getId())).thenAnswer(x->List.copyOf(items));
        when(receptions.findById(any())).thenAnswer(x->Optional.ofNullable(savedReceptions.get(x.getArgument(0))));
        when(receptions.findSalesOrderIdById(any())).thenAnswer(x->Optional.ofNullable(savedReceptions.get(x.getArgument(0))).map(FabricReception::getSalesOrderId));
        when(receptions.findBySalesOrderId(order.getId())).thenAnswer(x->List.copyOf(savedReceptions.values()));
        when(rolls.findByReceptionIdOrderByLineNo(any())).thenAnswer(x->savedRolls.values().stream()
                .filter(r->r.getReceptionId().equals(x.getArgument(0))).sorted(Comparator.comparingInt(ReceptionRoll::getLineNo)).toList());
        when(receptions.save(any())).thenAnswer(x->{FabricReception r=x.getArgument(0);if(r.getId()==null)setId(r,UUID.randomUUID());savedReceptions.put(r.getId(),r);return r;});
        when(rolls.save(any())).thenAnswer(x->{ReceptionRoll r=x.getArgument(0);if(r.getId()==null)setId(r,UUID.randomUUID());savedRolls.put(r.getId(),r);return r;});
        doAnswer(x->{ReceptionRoll r=x.getArgument(0);savedRolls.remove(r.getId());return null;}).when(rolls).delete(any());
        AtomicLong receptionNumbers=new AtomicLong(20),rollNumbers=new AtomicLong(30);
        when(receptions.nextNumber()).thenAnswer(x->receptionNumbers.incrementAndGet());
        when(rolls.nextNumber()).thenAnswer(x->rollNumbers.incrementAndGet());
    }

    @Test void createWithoutRollsIsRejectedBeforePersistence(){
        assertThatThrownBy(()->controller.create(request(null,List.of()),auth)).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("al menos un rollo");
        verifyNoInteractions(receptions,orders);
    }

    @Test void pendingRollCannotBeReleased(){
        SalesOrderItem item=item("m","100");FabricReception reception=seed("IN_INSPECTION",item,"0","50");
        rollOf(reception).setInspectionStatus("PENDING");
        assertThatThrownBy(()->controller.status(reception.getId(),status("RELEASED"),auth)).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("Todos los rollos");
        verify(receptions,never()).save(any());
    }

    @Test void staleVersionCannotOverwriteReceptionAfterAcquiringOrderLock(){
        SalesOrderItem item=item("m","100");FabricReception reception=seed("DRAFT",item,"0","50");reception.setVersionNo(3);
        assertThatThrownBy(()->controller.update(reception.getId(),request(2,List.of(rollRequest(item,"0","0","50"))),auth))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("otro usuario");
        var sequence=inOrder(receptions,orders);
        sequence.verify(receptions).findSalesOrderIdById(reception.getId());
        sequence.verify(orders).findLockedById(order.getId());
        sequence.verify(receptions).findById(reception.getId());
        verify(receptions,never()).save(any());
    }

    @Test void completedHundredMeterLineCannotBeReceivedAgain(){
        SalesOrderItem item=item("m","100");seed("RELEASED",item,"98","100");
        assertThatThrownBy(()->controller.create(request(null,List.of(rollRequest(item,"100","2","100"))),auth))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("partida #1").hasMessageContaining("Pendiente: 0 m");
        verify(receptions,never()).save(any());verify(rolls,never()).save(any());verify(receptions,never()).nextNumber();
    }

    @Test void severalRollsCannotExceedTheLineTogether(){
        SalesOrderItem item=item("m","100");
        assertThatThrownBy(()->controller.create(request(null,List.of(rollRequest(item,"0","0","60"),rollRequest(item,"0","0","60"))),auth))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("esta recepción: 120 m");
        verify(receptions,never()).save(any());
    }

    @Test void severalRollsCanExactlyCompleteTheLine(){
        SalesOrderItem item=item("m","100");
        var result=controller.create(request(null,List.of(rollRequest(item,"0","0","40"),rollRequest(item,"0","0","60"))),auth);
        assertThat(result.rolls()).hasSize(2);assertThat(result.header().getTotalMeters()).isEqualByComparingTo("100");
        assertThat(result.reconciliation().getFirst().remainingQuantity()).isZero();
    }

    @Test void anExistingDraftConsumesTheAvailableBalance(){
        SalesOrderItem item=item("m","100");seed("DRAFT",item,"0","60");
        assertThatThrownBy(()->controller.create(request(null,List.of(rollRequest(item,"0","0","50"))),auth))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("Pendiente: 40 m");
        verify(receptions,never()).save(any());
    }

    @Test void exactRemainderAlongsideDraftIsAllowedWithoutCallingItReleased(){
        SalesOrderItem item=item("m","100");seed("DRAFT",item,"0","60");
        var result=controller.create(request(null,List.of(rollRequest(item,"0","0","40"))),auth);
        assertThat(result.header().getTotalMeters()).isEqualByComparingTo("40");
        assertThat(result.reconciliation().getFirst().previouslyReleased()).isZero();
    }

    @Test void inspectionAndObservedReceptionsAlsoConsumeBalance(){
        SalesOrderItem item=item("m","100");seed("IN_INSPECTION",item,"0","30");seed("OBSERVED",item,"0","40");
        assertThatThrownBy(()->controller.create(request(null,List.of(rollRequest(item,"0","0","31"))),auth))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("Pendiente: 30 m");
    }

    @Test void kilogramsUseNetWeightInsteadOfGrossDeclaredOrMeters(){
        SalesOrderItem item=item("kg","100");
        var result=controller.create(request(null,List.of(rollRequest(item,"102","2","500"))),auth);
        assertThat(result.header().getTotalNetKg()).isEqualByComparingTo("100");
        assertThat(result.reconciliation().getFirst().currentQuantity()).isEqualByComparingTo("100");
    }

    @Test void kilogramsAboveTheNetBalanceAreRejected(){
        SalesOrderItem item=item("kg","100");seed("RELEASED",item,"60","500");
        assertThatThrownBy(()->controller.create(request(null,List.of(rollRequest(item,"43","2","1"))),auth))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("Pendiente: 40 kg").hasMessageContaining("esta recepción: 41 kg");
    }

    @Test void rollUnitCountsEachRollOnce(){
        SalesOrderItem item=item("rollo","2");seed("DRAFT",item,"90","400");
        assertThatThrownBy(()->controller.create(request(null,List.of(rollRequest(item,"0","0","0"),rollRequest(item,"0","0","0"))),auth))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("Pendiente: 1 rollo").hasMessageContaining("esta recepción: 2 rollo");
        var result=controller.create(request(null,List.of(rollRequest(item,"0","0","0"))),auth);
        assertThat(result.rolls()).hasSize(1);
    }

    @Test void cancelledReceptionDoesNotConsumeBalance(){
        SalesOrderItem item=item("m","100");seed("CANCELLED",item,"0","100");
        var result=controller.create(request(null,List.of(rollRequest(item,"0","0","100"))),auth);
        assertThat(result.header().getTotalMeters()).isEqualByComparingTo("100");
    }

    @Test void editingReceptionExcludesItsPreviouslySavedRolls(){
        SalesOrderItem item=item("m","100");FabricReception reception=seed("DRAFT",item,"0","100");ReceptionRoll existing=rollOf(reception);
        var edited=new ReceptionController.RollRequest(existing.getId(),item.getId(),null,"CLIENT",BigDecimal.ZERO,BigDecimal.ZERO,BigDecimal.ZERO,new BigDecimal("100"),null,null,"INSPECTED",null,null);
        var result=controller.update(reception.getId(),request(1,List.of(edited)),auth);
        assertThat(result.rolls()).hasSize(1);assertThat(result.header().getVersionNo()).isEqualTo(2);
        assertThat(result.header().getTotalMeters()).isEqualByComparingTo("100");
    }

    @Test void editCannotConsumeBalanceAssignedToAnotherReception(){
        SalesOrderItem item=item("m","100");FabricReception reception=seed("DRAFT",item,"0","60");seed("IN_INSPECTION",item,"0","40");
        assertThatThrownBy(()->controller.update(reception.getId(),request(1,List.of(rollRequest(item,"0","0","80"))),auth))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("Pendiente: 60 m");
        assertThat(reception.getVersionNo()).isEqualTo(1);verify(receptions,never()).save(any());
    }

    @Test void historicalExcessCannotBeReleased(){
        SalesOrderItem item=item("m","100");seed("RELEASED",item,"0","100");FabricReception reception=seed("IN_INSPECTION",item,"0","100");
        assertThatThrownBy(()->controller.status(reception.getId(),status("RELEASED"),auth))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("Pendiente: 0 m");
        assertThat(reception.getStatus()).isEqualTo("IN_INSPECTION");assertThat(reception.getReleasedAt()).isNull();
        verify(receptions,never()).save(any());verify(events,never()).save(any());
    }

    @Test void historicalExcessCannotStartInspection(){
        SalesOrderItem item=item("m","100");seed("RELEASED",item,"0","100");FabricReception reception=seed("DRAFT",item,"0","100");
        assertThatThrownBy(()->controller.status(reception.getId(),status("IN_INSPECTION"),auth))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("Pendiente: 0 m");
        assertThat(reception.getStatus()).isEqualTo("DRAFT");verify(receptions,never()).save(any());
    }

    @Test void anotherLineRemainsAvailableEvenIfHistoricalLineHasExcess(){
        SalesOrderItem completed=item("m","100"),pending=item("kg","100");seed("RELEASED",completed,"98","200");
        var result=controller.create(request(null,List.of(rollRequest(pending,"102","2","0"))),auth);
        assertThat(result.rolls()).singleElement().extracting(ReceptionRoll::getSalesOrderItemId).isEqualTo(pending.getId());
        assertThat(result.header().getTotalNetKg()).isEqualByComparingTo("100");
    }

    @Test void cancellationFreesBalanceAndLocksBeforeReadingReception(){
        SalesOrderItem item=item("m","100");FabricReception reception=seed("DRAFT",item,"0","100");
        controller.status(reception.getId(),status("CANCELLED"),auth);
        var sequence=inOrder(receptions,orders);
        sequence.verify(receptions).findSalesOrderIdById(reception.getId());
        sequence.verify(orders).findLockedById(order.getId());
        sequence.verify(receptions).findById(reception.getId());
        assertThat(reception.getStatus()).isEqualTo("CANCELLED");
        var result=controller.create(request(null,List.of(rollRequest(item,"0","0","100"))),auth);
        assertThat(result.header().getTotalMeters()).isEqualByComparingTo("100");
    }

    @Test void validReleaseCompletesOrderAndPreservesReleasedReconciliation(){
        SalesOrderItem item=item("m","100");seed("RELEASED",item,"0","40");FabricReception reception=seed("IN_INSPECTION",item,"0","60");
        var result=controller.status(reception.getId(),status("RELEASED"),auth);
        assertThat(result.header().getStatus()).isEqualTo("RELEASED");assertThat(order.getStatus()).isEqualTo("RECEIVED");
        assertThat(result.reconciliation().getFirst().previouslyReleased()).isEqualByComparingTo("40");
        assertThat(result.reconciliation().getFirst().remainingQuantity()).isZero();
    }

    @Test void quantitiesAreRoundedToStoragePrecisionBeforeCheckingTheTotal(){
        SalesOrderItem item=item("m","100");
        var request=request(null,List.of(rollRequest(item,"0","0","24.9996"),rollRequest(item,"0","0","24.9996"),
                rollRequest(item,"0","0","24.9996"),rollRequest(item,"0","0","25.0008")));
        assertThatThrownBy(()->controller.create(request,auth)).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("esta recepción: 100.001 m");
        verify(receptions,never()).save(any());
    }

    private SalesOrderItem item(String unit,String quantity){
        SalesOrderItem item=new SalesOrderItem();setId(item,UUID.randomUUID());item.setSalesOrderId(order.getId());
        item.setFabricId(UUID.randomUUID());item.setLineNo(items.size()+1);item.setUnit(unit);item.setQuantity(new BigDecimal(quantity));items.add(item);return item;
    }
    private FabricReception seed(String status,SalesOrderItem item,String netKg,String meters){
        FabricReception reception=new FabricReception();setId(reception,UUID.randomUUID());reception.setSalesOrderId(order.getId());reception.setClientId(order.getClientId());
        reception.setReceptionNumber("REC-"+(savedReceptions.size()+1));reception.setStatus(status);savedReceptions.put(reception.getId(),reception);
        ReceptionRoll roll=new ReceptionRoll();setId(roll,UUID.randomUUID());roll.setReceptionId(reception.getId());roll.setSalesOrderItemId(item.getId());
        roll.setFabricId(item.getFabricId());roll.setLineNo(1);roll.setRollCode("ROL-"+(savedRolls.size()+1));roll.setInspectionStatus("INSPECTED");
        roll.setGrossKg(new BigDecimal(netKg));roll.setNetKg(new BigDecimal(netKg));roll.setMeters(new BigDecimal(meters));savedRolls.put(roll.getId(),roll);return reception;
    }
    private ReceptionRoll rollOf(FabricReception reception){return savedRolls.values().stream().filter(r->r.getReceptionId().equals(reception.getId())).findFirst().orElseThrow();}
    private ReceptionController.RollRequest rollRequest(SalesOrderItem item,String gross,String tare,String meters){
        return new ReceptionController.RollRequest(null,item.getId(),null,"CLIENT",new BigDecimal("999"),new BigDecimal(gross),new BigDecimal(tare),new BigDecimal(meters),null,null,"INSPECTED",null,null);
    }
    private ReceptionController.ReceptionRequest request(Integer version,List<ReceptionController.RollRequest> rows){
        return new ReceptionController.ReceptionRequest(order.getId(),LocalDate.now(ZoneId.of("America/Lima")),null,null,null,"Almacén",null,null,version,rows);
    }
    private ReceptionController.StatusRequest status(String target){return new ReceptionController.StatusRequest(target,"Prueba de saldo");}
    private static void setId(Object entity,UUID id){ReflectionTestUtils.setField(entity,"id",id);}
}

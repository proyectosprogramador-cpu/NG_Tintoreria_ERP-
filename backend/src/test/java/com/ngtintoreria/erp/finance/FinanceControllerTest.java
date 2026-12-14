package com.ngtintoreria.erp.finance;

import org.junit.jupiter.api.Test;
import org.springframework.security.core.Authentication;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class FinanceControllerTest {
    @Test void manualMovementCannotUseReservedReceivableOrPayableKey() {
        FinanceService finance=mock(FinanceService.class);
        FinanceController controller=new FinanceController(finance);
        Authentication auth=mock(Authentication.class);
        FinanceService.MovementInput attempted=new FinanceService.MovementInput(
                UUID.randomUUID(),LocalDate.of(2026,12,13),"IN",BigDecimal.TEN,
                "Intento de movimiento manual","QA",UUID.randomUUID(),"ARAP:qa-reserved");
        assertThrows(IllegalArgumentException.class,()->controller.movement(attempted,auth));
        verifyNoInteractions(finance);
    }

    @Test void normalManualMovementCanBeForwarded() {
        FinanceService finance=mock(FinanceService.class);
        FinanceController controller=new FinanceController(finance);
        Authentication auth=mock(Authentication.class);
        when(auth.getName()).thenReturn("qa");
        FinanceService.MovementInput input=new FinanceService.MovementInput(
                UUID.randomUUID(),LocalDate.of(2026,12,13),"IN",BigDecimal.TEN,
                "Movimiento normal","QA",UUID.randomUUID(),"manual-qa-unique");
        when(finance.recordMovement(input,"qa")).thenReturn(Map.of("id",UUID.randomUUID()));
        assertNotNull(controller.movement(input,auth).get("id"));
        verify(finance).recordMovement(input,"qa");
    }
}

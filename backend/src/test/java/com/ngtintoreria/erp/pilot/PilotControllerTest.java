package com.ngtintoreria.erp.pilot;

import com.ngtintoreria.erp.audit.AuditService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class PilotControllerTest {
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final AuditService audit = mock(AuditService.class);
    private final PilotReadinessService readiness = mock(PilotReadinessService.class);
    private final PilotController controller = new PilotController(jdbc, audit, readiness);
    private final UUID id = UUID.randomUUID();
    private final Authentication admin = new UsernamePasswordAuthenticationToken("qa", "unused",
            List.of(new SimpleGrantedAuthority("ROLE_ADMIN")));

    @BeforeEach void item() {
        when(jdbc.queryForList(startsWith("select * from pilot_checklist_items"), eq(id)))
                .thenReturn(List.of(Map.of("id", id, "status", "PENDING", "title", "Recepción parcial")));
        when(jdbc.queryForList(startsWith("select id,sort_order"), eq(id))).thenReturn(List.of(Map.of("id", id)));
    }

    @ParameterizedTest
    @ValueSource(strings = {"PASSED", "NOT_APPLICABLE"})
    void validationRequiresAResponsiblePerson(String status) {
        var error = assertThrows(IllegalArgumentException.class, () -> controller.updateChecklist(id,
                Map.of("status", status, "responsible", "  ", "evidence", "Prueba documentada"), admin));
        assertTrue(error.getMessage().contains("responsable"));
        verifyNoInteractions(audit);
        verify(jdbc, never()).update(anyString(), any(Object[].class));
    }

    @ParameterizedTest
    @ValueSource(strings = {"PASSED", "NOT_APPLICABLE"})
    void validationRequiresEvidenceOrAJustification(String status) {
        assertThrows(IllegalArgumentException.class, () -> controller.updateChecklist(id,
                Map.of("status", status, "responsible", "Almacén", "evidence", " \n "), admin));
        verifyNoInteractions(audit);
        verify(jdbc, never()).update(anyString(), any(Object[].class));
    }

    @Test void evidenceDoesNotBypassValidationPermissions() {
        Authentication writer = new UsernamePasswordAuthenticationToken("operador", "unused",
                List.of(new SimpleGrantedAuthority("PILOT_WRITE")));
        var error = assertThrows(IllegalArgumentException.class, () -> controller.updateChecklist(id,
                Map.of("status", "NOT_APPLICABLE", "responsible", "Almacén", "evidence", "Motivo documentado"), writer));
        assertTrue(error.getMessage().contains("PILOT_VALIDATE"));
        verifyNoInteractions(audit);
    }

    @Test void storesTheValidatingActorAndDateWithTheEvidence() {
        controller.updateChecklist(id, Map.of("status", "PASSED", "responsible", " Almacén ",
                "evidence", " Recepción de 10 kg y saldo de 15 kg comprobados "), admin);
        verify(jdbc).update(startsWith("update pilot_checklist_items"), eq("PASSED"), eq("Almacén"),
                eq("Recepción de 10 kg y saldo de 15 kg comprobados"), eq("qa"),
                any(OffsetDateTime.class), eq("qa"), eq(id));
    }

    @Test void aPendingItemCanRemainIncompleteAndLosesItsValidationStamp() {
        controller.updateChecklist(id, Map.of("status", "PENDING"), admin);
        verify(jdbc).update(startsWith("update pilot_checklist_items"), eq("PENDING"), isNull(), isNull(),
                isNull(), isNull(), eq("qa"), eq(id));
    }

    @ParameterizedTest
    @ValueSource(strings = {"READY", "GO_LIVE"})
    void aCycleWithoutMandatoryChecksCannotAdvance(String stage) {
        Map<String, Object> cycle = Map.of("id", id, "name", "Piloto", "status", "IN_PROGRESS");
        when(readiness.activeCycle()).thenReturn(cycle);
        when(readiness.evaluateCycle(cycle)).thenReturn(PilotReadinessService.evaluate(cycle, List.of(), List.of()));
        assertThrows(IllegalArgumentException.class, () -> controller.updateCycle(Map.of("status", stage), admin));
        verifyNoInteractions(audit);
        verify(jdbc, never()).update(anyString(), any(Object[].class));
    }
}

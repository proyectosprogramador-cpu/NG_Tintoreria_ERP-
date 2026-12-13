package com.ngtintoreria.erp.pilot;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class PilotReadinessServiceTest {
    private final Map<String, Object> cycle = Map.of("id", UUID.randomUUID(), "code", "PILOT-QA", "status", "IN_PROGRESS");

    @Test void acceptsJustifiedNotApplicableWithoutReportingItAsPassed() {
        var result = evaluate(List.of(check(true, "PASSED"), check(true, "NOT_APPLICABLE")), List.of());
        assertTrue(result.readyForGoLive());
        assertEquals(100, result.readinessPercent());
        assertEquals(2, result.checklist().mandatoryDone());
        assertEquals(1, result.checklist().mandatoryPassed());
        assertEquals(1, result.checklist().mandatoryNotApplicable());
        assertEquals(result.readyForGoLive(), result.healthInfo().get("ready"));
        assertEquals(result.readinessPercent(), result.healthInfo().get("readinessPercent"));
        assertEquals(2L, result.healthInfo().get("mandatoryDone"));
    }

    @Test void aCycleWithoutMandatoryItemsCannotBeDeclaredReady() {
        assertFalse(evaluate(List.of(), List.of()).readyForGoLive());
        var optionalOnly = evaluate(List.of(check(false, "PASSED")), List.of());
        assertFalse(optionalOnly.readyForGoLive());
        assertEquals(0, optionalOnly.readinessPercent());
    }

    @Test void incompleteChecklistCannotRoundUpToOneHundredPercent() {
        List<Map<String, Object>> checks = new ArrayList<>();
        for (int i = 0; i < 199; i++) checks.add(check(true, "PASSED"));
        checks.add(check(true, "PENDING"));
        var result = evaluate(checks, List.of());
        assertEquals(99, result.readinessPercent());
        assertFalse(result.readyForGoLive());
    }

    @ParameterizedTest
    @ValueSource(strings = {"responsible", "evidence", "validated_by", "validated_at"})
    void historicalCompletionWithoutSupportRemainsPending(String field) {
        for (String status : List.of("PASSED", "NOT_APPLICABLE")) {
            Map<String, Object> old = check(true, status);
            old.remove(field);
            var result = evaluate(List.of(old), List.of());
            assertFalse(result.readyForGoLive());
            assertEquals(0, result.readinessPercent());
            assertEquals(0, result.checklist().mandatoryDone());
            assertEquals(1, result.checklist().missingEvidence());
            assertEquals(1, result.checklist().pending());
            assertEquals(1, result.blockers());
        }
    }

    @Test void whitespaceIsNotEvidenceAndOptionalUnsubstantiatedClaimsAlsoNeedReview() {
        Map<String, Object> optional = check(false, "PASSED");
        optional.put("evidence", " \n\t ");
        var result = evaluate(List.of(check(true, "PASSED"), optional), List.of());
        assertEquals(100, result.readinessPercent());
        assertFalse(result.readyForGoLive());
        assertEquals(1, result.blockers());
    }

    @Test void anOptionalBlockedItemBlocksBothReadinessViews() {
        var result = evaluate(List.of(check(true, "PASSED"), check(false, "BLOCKED")), List.of());
        assertEquals(0, result.checklist().mandatoryBlocked());
        assertEquals(1, result.checklist().blocked());
        assertFalse(result.readyForGoLive());
        assertEquals(false, result.healthInfo().get("ready"));
        assertEquals(1L, result.healthInfo().get("blockedChecks"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"OPEN", "IN_PROGRESS", "RESOLVED"})
    void highAndCriticalIncidentsBlockUntilVerified(String status) {
        var result = evaluate(List.of(check(true, "PASSED")),
                List.of(incident("HIGH", status), incident("CRITICAL", status)));
        assertFalse(result.readyForGoLive());
        assertEquals(2, result.blockingIncidents());
        assertEquals(2L, result.healthInfo().get("blockingIncidents"));
        assertEquals("RESOLVED".equals(status) ? 2 : 0, result.incidents().awaitingVerification());
    }

    @Test void verifiedCriticalAndClosedHighIncidentsDoNotBlock() {
        var result = evaluate(List.of(check(true, "PASSED")), List.of(incident("CRITICAL", "VERIFIED"),
                incident("HIGH", "CLOSED"), incident("LOW", "OPEN")));
        assertTrue(result.readyForGoLive());
        assertEquals(0, result.blockingIncidents());
        assertEquals(1, result.incidents().openTotal());
    }

    private PilotReadinessService.Evaluation evaluate(List<Map<String, Object>> checks, List<Map<String, Object>> incidents) {
        return PilotReadinessService.evaluate(cycle, checks, incidents);
    }

    private static Map<String, Object> check(boolean mandatory, String status) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("mandatory", mandatory);
        row.put("status", status);
        row.put("responsible", "Responsable de operaciones");
        row.put("evidence", "Prueba QA-001: resultado y ubicación del sustento");
        row.put("validated_by", "qa");
        row.put("validated_at", OffsetDateTime.now());
        return row;
    }

    private static Map<String, Object> incident(String severity, String status) {
        return Map.of("severity", severity, "status", status);
    }
}

package com.ngtintoreria.erp.pilot;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Una sola evaluación para el checklist, el cambio de etapa y el preflight. */
@Service
@Transactional(readOnly = true)
public class PilotReadinessService {
    private static final Set<String> COMPLETED = Set.of("PASSED", "NOT_APPLICABLE");
    private final JdbcTemplate jdbc;

    public PilotReadinessService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Map<String, Object> activeCycle() {
        List<Map<String, Object>> cycles = jdbc.queryForList("""
                select * from pilot_cycles
                order by case when status='CLOSED' then 1 else 0 end, created_at desc, id desc
                limit 1
                """);
        if (cycles.isEmpty()) throw new IllegalStateException("No existe ciclo de piloto configurado");
        return cycles.getFirst();
    }

    public Evaluation evaluateActiveCycle() {
        return evaluateCycle(activeCycle());
    }

    public Evaluation evaluateCycle(Map<String, Object> cycle) {
        UUID id = cycle.get("id") instanceof UUID value ? value : UUID.fromString(String.valueOf(cycle.get("id")));
        List<Map<String, Object>> checks = jdbc.queryForList("""
                select mandatory,status,responsible,evidence,validated_by,validated_at
                from pilot_checklist_items where cycle_id=?
                """, id);
        List<Map<String, Object>> incidents = jdbc.queryForList(
                "select severity,status from pilot_incidents where cycle_id=?", id);
        return evaluate(cycle, checks, incidents);
    }

    static Evaluation evaluate(Map<String, Object> cycle, List<Map<String, Object>> checks,
                               List<Map<String, Object>> incidents) {
        long mandatoryTotal = 0, mandatoryDone = 0, mandatoryPassed = 0, mandatoryNotApplicable = 0;
        long passed = 0, notApplicable = 0, blocked = 0, mandatoryBlocked = 0, pending = 0, missingEvidence = 0;
        for (Map<String, Object> check : checks) {
            boolean mandatory = Boolean.TRUE.equals(check.get("mandatory"));
            String status = String.valueOf(check.get("status"));
            if (mandatory) mandatoryTotal++;
            if ("BLOCKED".equals(status)) {
                blocked++;
                if (mandatory) mandatoryBlocked++;
            } else if (requiresValidationEvidence(status)) {
                if (isValidatedCompletion(check)) {
                    if (mandatory) mandatoryDone++;
                    if ("PASSED".equals(status)) {
                        passed++;
                        if (mandatory) mandatoryPassed++;
                    } else {
                        notApplicable++;
                        if (mandatory) mandatoryNotApplicable++;
                    }
                } else {
                    // Los estados históricos sin respaldo no acreditan una validación.
                    missingEvidence++;
                    pending++;
                }
            } else {
                pending++;
            }
        }
        long open = 0, critical = 0, high = 0, awaitingVerification = 0;
        for (Map<String, Object> incident : incidents) {
            String status = String.valueOf(incident.get("status"));
            if (!Set.of("VERIFIED", "CLOSED").contains(status)) {
                open++;
                if ("CRITICAL".equals(incident.get("severity"))) critical++;
                if ("HIGH".equals(incident.get("severity"))) high++;
            }
            if ("RESOLVED".equals(status)) awaitingVerification++;
        }
        return new Evaluation(new LinkedHashMap<>(cycle),
                new ChecklistCounts(checks.size(), mandatoryTotal, mandatoryDone, mandatoryPassed,
                        mandatoryNotApplicable, passed, notApplicable, blocked, mandatoryBlocked,
                        pending, missingEvidence),
                new IncidentCounts(incidents.size(), open, critical, high, awaitingVerification));
    }

    public static boolean requiresValidationEvidence(String status) {
        return COMPLETED.contains(status);
    }

    public static boolean isValidatedCompletion(Map<String, Object> check) {
        return requiresValidationEvidence(String.valueOf(check.get("status")))
                && nonBlank(check.get("responsible")) && nonBlank(check.get("evidence"))
                && nonBlank(check.get("validated_by")) && check.get("validated_at") != null;
    }

    private static boolean nonBlank(Object value) {
        return value != null && !String.valueOf(value).isBlank();
    }

    public record ChecklistCounts(long total, long mandatoryTotal, long mandatoryDone,
                                  long mandatoryPassed, long mandatoryNotApplicable,
                                  long passed, long notApplicable, long blocked, long mandatoryBlocked,
                                  long pending, long missingEvidence) {
        Map<String, Object> asMap() {
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("total", total);
            out.put("mandatory_total", mandatoryTotal);
            out.put("mandatory_done", mandatoryDone);
            out.put("mandatory_passed", mandatoryPassed);
            out.put("mandatory_not_applicable", mandatoryNotApplicable);
            out.put("passed", passed);
            out.put("not_applicable", notApplicable);
            out.put("blocked", blocked);
            out.put("mandatory_blocked", mandatoryBlocked);
            out.put("pending", pending);
            out.put("missing_evidence", missingEvidence);
            return out;
        }
    }

    public record IncidentCounts(long total, long openTotal, long criticalOpen, long highOpen,
                                 long awaitingVerification) {
        Map<String, Object> asMap() {
            return Map.of("total", total, "open_total", openTotal, "critical_open", criticalOpen,
                    "high_open", highOpen, "awaiting_verification", awaitingVerification);
        }
    }

    public record Evaluation(Map<String, Object> cycle, ChecklistCounts checklist, IncidentCounts incidents) {
        public long blockingIncidents() {
            return incidents.criticalOpen() + incidents.highOpen();
        }

        public long blockers() {
            return checklist.blocked() + checklist.missingEvidence() + blockingIncidents();
        }

        public boolean readyForGoLive() {
            return checklist.mandatoryTotal() > 0 && checklist.mandatoryDone() == checklist.mandatoryTotal()
                    && blockers() == 0;
        }

        public int readinessPercent() {
            if (checklist.mandatoryTotal() == 0) return 0;
            // 100% se reserva para todos los obligatorios; redondear 199/200 daría un falso 100%.
            return (int) Math.floor(100d * checklist.mandatoryDone() / checklist.mandatoryTotal());
        }

        public Map<String, Object> summary() {
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("cycle", cycle);
            out.put("checklist", checklist.asMap());
            out.put("incidents", incidents.asMap());
            out.put("readinessPercent", readinessPercent());
            out.put("readyForGoLive", readyForGoLive());
            out.put("blockers", blockers());
            return out;
        }

        public Map<String, Object> healthInfo() {
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("id", cycle.get("id"));
            out.put("code", cycle.get("code"));
            out.put("status", cycle.get("status"));
            out.put("evaluated", true);
            out.put("mandatoryTotal", checklist.mandatoryTotal());
            out.put("mandatoryDone", checklist.mandatoryDone());
            out.put("mandatoryPassed", checklist.mandatoryPassed());
            out.put("mandatoryNotApplicable", checklist.mandatoryNotApplicable());
            out.put("mandatoryBlocked", checklist.mandatoryBlocked());
            out.put("blockedChecks", checklist.blocked());
            out.put("missingEvidenceCount", checklist.missingEvidence());
            out.put("blockingIncidents", blockingIncidents());
            out.put("readinessPercent", readinessPercent());
            out.put("ready", readyForGoLive());
            out.put("detail", checklist.mandatoryDone() + "/" + checklist.mandatoryTotal()
                    + " obligatorios con respaldo (" + checklist.mandatoryNotApplicable() + " no aplican justificados)"
                    + " · " + checklist.blocked() + " puntos bloqueados"
                    + " · " + checklist.missingEvidence() + " validaciones sin respaldo"
                    + " · " + blockingIncidents() + " incidencias críticas/altas pendientes");
            return out;
        }
    }
}

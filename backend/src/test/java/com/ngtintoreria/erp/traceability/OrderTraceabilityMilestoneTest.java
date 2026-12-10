package com.ngtintoreria.erp.traceability;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.ngtintoreria.erp.traceability.TraceabilityDtos.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class OrderTraceabilityMilestoneTest {
    private static final UUID ORDER = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final String ACTOR = "admin@example.test";
    private static final String TIME = "2026-12-10T02:00:00Z";

    @Test void equivalentTransitionWithinTwoSecondsKeepsItsOriginalIdentityAndActorWithoutTheDerivedMilestone() {
        for (long offsetMillis : List.of(0L, 250L, -250L, 2_000L)) {
            Map<String, Object> persisted = event("confirmation", "STATUS", "NEW", "CONFIRMED", offsetMillis);
            OrderTrace result = trace(List.of(persisted), List.of());
            assertThat(result.timeline()).extracting(TraceEvent::id).contains("confirmation").doesNotContain(ORDER + ":confirmed_at");
            assertThat(result.timeline()).filteredOn(e -> "confirmation".equals(e.id())).singleElement().satisfies(e -> {
                assertThat(e.actor()).isEqualTo("Neul Guzman");
                assertThat(e.occurredAt()).isEqualTo(persisted.get("created_at"));
                assertThat(e.detail()).isEqualTo("Comentario original");
            });
        }
    }

    @Test void missingUnrelatedAmbiguousOrDistantTransitionsKeepTheFallbackWithoutInventingAnActor() {
        List<List<Map<String, Object>>> histories = List.of(
                List.of(),
                List.of(event("edit", "UPDATED", "CONFIRMED", "CONFIRMED", 0)),
                List.of(event("hold", "STATUS", "CONFIRMED", "ON_HOLD", 0)),
                List.of(event("late", "STATUS", "NEW", "CONFIRMED", 2_001)),
                List.of(event("first", "STATUS", "NEW", "CONFIRMED", 100),
                        event("second", "STATUS", "ON_HOLD", "CONFIRMED", 200)));
        for (List<Map<String, Object>> history : histories) {
            OrderTrace result = trace(history, List.of());
            assertThat(result.timeline()).filteredOn(e -> (ORDER + ":confirmed_at").equals(e.id())).singleElement()
                    .satisfies(e -> assertThat(e.actor()).isNull());
            for (Map<String, Object> persisted : history) {
                assertThat(result.timeline()).filteredOn(e -> persisted.get("id").equals(e.id())).singleElement()
                        .satisfies(e -> assertThat(e.actor()).isEqualTo("Neul Guzman"));
            }
        }
    }

    @Test void productionStartRequiresTheInitialTransitionAndDoesNotConsumeAResumeOrAnotherOrdersHistory() {
        OrderTrace resumed = trace(List.of(), List.of(event("resume", "STATUS", "PAUSED", "IN_PROCESS", 100)));
        assertThat(resumed.timeline()).extracting(TraceEvent::id).contains("production:actual_start", "resume", ORDER + ":confirmed_at");
        OrderTrace started = trace(List.of(), List.of(event("start", "STATUS", "PLANNED", "IN_PROCESS", 100)));
        assertThat(started.timeline()).extracting(TraceEvent::id).contains("start", ORDER + ":confirmed_at").doesNotContain("production:actual_start");
        assertThat(started.timeline()).filteredOn(e -> "start".equals(e.id())).singleElement()
                .satisfies(e -> assertThat(e.actor()).isEqualTo("Neul Guzman"));
        OrderTrace differentOrder = trace(List.of(), List.of(event("other-confirmation", "STATUS", "NEW", "CONFIRMED", 100)));
        assertThat(differentOrder.timeline()).extracting(TraceEvent::id).contains(ORDER + ":confirmed_at", "other-confirmation");
    }

    private static OrderTrace trace(List<Map<String, Object>> orderEvents, List<Map<String, Object>> productionEvents) {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        Map<String, Object> order = row("id", ORDER, "order_number", "PED-000015", "quote_number", "COT-000015",
                "client_id", UUID.fromString("00000000-0000-0000-0000-000000000002"), "client_name", "Cliente demo",
                "status", "CONFIRMED", "created_at", "2026-12-10T01:00:00Z", "created_by", ACTOR, "confirmed_at", TIME);
        Map<String, Object> production = row("id", "production", "production_number", "OP-000015", "status", "IN_PROCESS",
                "created_at", "2026-12-10T01:00:00Z", "created_by", ACTOR, "actual_start", TIME);
        when(jdbc.queryForList(anyString(), any(Object[].class))).thenAnswer(invocation -> {
            String sql = invocation.getArgument(0, String.class).replaceAll("\\s+", " ");
            if (sql.contains("from sales_orders o join clients") || sql.contains("from sales_orders where id=?")) return List.of(order);
            if (sql.contains("from sales_order_events")) return copies(orderEvents, null);
            if (sql.contains("from production_orders p join sales_order_items")) return List.of(production);
            if (sql.contains("from production_events e")) return copies(productionEvents, "production");
            if (sql.contains("from app_users")) return List.of(row("email", ACTOR, "display_name", "Neul Guzman"));
            return List.of();
        });
        var authentication = UsernamePasswordAuthenticationToken.authenticated(ACTOR, "", List.of(
                new SimpleGrantedAuthority("ORDERS_READ"), new SimpleGrantedAuthority("PRODUCTION_ORDERS_READ")));
        return new OrderTraceabilityService(jdbc).detail(ORDER, authentication);
    }

    private static List<Map<String, Object>> copies(List<Map<String, Object>> rows, String parent) {
        List<Map<String, Object>> result = new ArrayList<>();
        for (Map<String, Object> source : rows) {
            Map<String, Object> copy = new LinkedHashMap<>(source);
            if (parent != null) copy.put("parent_id", parent);
            result.add(copy);
        }
        return result;
    }

    private static Map<String, Object> event(String id, String type, String from, String to, long millis) {
        return row("id", id, "event_type", type, "from_status", from, "to_status", to,
                "created_at", Instant.parse(TIME).plusMillis(millis).toString(), "actor", ACTOR, "comment", "Comentario original");
    }

    private static Map<String, Object> row(Object... fields) {
        Map<String, Object> result = new LinkedHashMap<>();
        for (int i = 0; i < fields.length; i += 2) result.put((String) fields[i], fields[i + 1]);
        return result;
    }
}

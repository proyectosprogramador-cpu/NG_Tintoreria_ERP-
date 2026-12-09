package com.ngtintoreria.erp.traceability;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.DefaultTransactionDefinition;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.UUID;

import static com.ngtintoreria.erp.traceability.TraceabilityDtos.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mockingDetails;
import static org.mockito.Mockito.spy;

/** Ejecuta las consultas reales contra las migraciones en un esquema temporal aislado. */
@EnabledIfEnvironmentVariable(named = "TRACEABILITY_TEST_DB_URL", matches = ".+")
class OrderTraceabilityPostgresTest {
    private static final String SCHEMA = "trace_test_" + UUID.randomUUID().toString().replace("-", "");
    private static final String CREATED_BY = "creator@example.test";
    private static final String INSPECTOR = "inspector@example.test";
    private static final String DECIDER = "decider@example.test";
    private static final String FINANCIAL_SENTINEL = "998877.66";
    private static JdbcTemplate jdbc;
    private static DriverManagerDataSource dataSource;
    private static DataSourceTransactionManager transactions;
    private TransactionStatus transaction;
    private OrderTraceabilityService service;
    private UUID client, otherClient, emptyClient, order, dayEndOrder, nextDayOrder, previousDayOrder;
    private UUID fabric, color, process, formula, formulaVersion, machine, quotation;
    private UUID item1, item2, reception1, reception2, lab1, lab2, recipe1, recipe2, recipe3;
    private UUID op1, op2, oldReprocess, currentReprocess, quality1, quality2, dispatch1, dispatch2, customerReturn;
    private UUID historicalIncident, historicalRecipe;

    @BeforeAll static void database() {
        String url = System.getenv("TRACEABILITY_TEST_DB_URL");
        String user = System.getenv().getOrDefault("TRACEABILITY_TEST_DB_USER", "postgres");
        String password = System.getenv().getOrDefault("TRACEABILITY_TEST_DB_PASSWORD", "");
        Flyway.configure().dataSource(url, user, password).schemas(SCHEMA).defaultSchema(SCHEMA)
                .locations("classpath:db/migration").load().migrate();
        dataSource = new DriverManagerDataSource(url + (url.contains("?") ? "&" : "?") + "currentSchema=" + SCHEMA, user, password);
        jdbc = new JdbcTemplate(dataSource);
        transactions = new DataSourceTransactionManager(dataSource);
    }

    @AfterAll static void cleanup() {
        if (jdbc != null) jdbc.execute("drop schema " + SCHEMA + " cascade");
    }

    @BeforeEach void setup() {
        transaction = transactions.getTransaction(new DefaultTransactionDefinition());
        service = new OrderTraceabilityService(jdbc);
        seed();
    }

    @AfterEach void rollback() {
        if (transaction != null) transactions.rollback(transaction);
    }

    @Test void creationDateIncludesEveryInstantOfTheLimaDayAndSupportsCombinedFiltersAndPagination() {
        LocalDate day = LocalDate.of(2026, 6, 1);
        OrderPage page = service.orders(null, null, day, day, 0, 50);
        assertThat(page.total()).isEqualTo(2);
        assertThat(page.orders()).extracting(OrderSummary::id).containsExactly(dayEndOrder.toString(), order.toString());
        assertThat(page.orders()).extracting(OrderSummary::requestedDate).contains("2030-01-01");
        assertThat(service.orders("0005", client, day, day, 0, 50).orders()).extracting(OrderSummary::id).containsExactly(order.toString());
        assertThat(service.orders("PED-0005", client, day, day, 0, 50).orders()).extracting(OrderSummary::id).containsExactly(order.toString());
        assertThat(service.orders("COT-0021", client, day, day, 0, 50).orders()).extracting(OrderSummary::id).containsExactly(order.toString());
        assertThat(service.orders(null, otherClient, day, day, 0, 50).total()).isZero();
        OrderPage second = service.orders(null, null, day, day, 1, 1);
        assertThat(second.total()).isEqualTo(2);
        assertThat(second.offset()).isOne();
        assertThat(second.limit()).isOne();
        assertThat(second.orders()).extracting(OrderSummary::id).containsExactly(order.toString());
        assertThat(service.orders("%' OR 1=1 --", null, null, null, 0, 50).orders()).isEmpty();
        assertThat(service.orders("%", null, null, null, 0, 50).orders()).isEmpty();
    }

    @Test void clientOptionsComeOnlyFromExistingOrdersWithoutAClientReadPermission() {
        assertThat(service.clients()).extracting(ClientOption::id).contains(client.toString(), otherClient.toString()).doesNotContain(emptyClient.toString());
        assertThat(service.orders(null, client, null, null, 0, 50).orders()).allSatisfy(o -> assertThat(o.createdBy()).isEqualTo("Persona creadora"));
    }

    @Test void keepsEveryLineLotInspectionDispatchAndHistoricalReprocessUsingTheirOriginalIds() throws Exception {
        OrderTrace trace = service.detail(order, fullAccess());
        assertThat(trace.items()).extracting(OrderItem::lineNo).containsExactly(1, 2);
        assertThat(trace.items()).extracting(OrderItem::unit).containsExactly("kg", "m");
        assertThat(stage(trace, "reception").records()).extracting(TraceRecord::id).containsExactly(reception1.toString(), reception2.toString());
        assertThat(stage(trace, "laboratory").records()).extracting(TraceRecord::id).containsExactly(lab1.toString(), lab2.toString());
        assertThat(stage(trace, "production").records()).extracting(TraceRecord::id)
                .containsExactly(op1.toString(), op2.toString(), oldReprocess.toString(), currentReprocess.toString());
        assertThat(stage(trace, "quality").records()).extracting(TraceRecord::id).containsExactly(quality1.toString(), quality2.toString());
        assertThat(stage(trace, "dispatch").records()).extracting(TraceRecord::id).containsExactly(dispatch1.toString(), dispatch2.toString());
        TraceRecord returned = stage(trace, "returns").records().getFirst();
        assertThat(returned.id()).isEqualTo(customerReturn.toString());
        assertThat(table(returned, "Todas las OP de reproceso vinculadas").rows()).hasSize(2);
        assertThat(table(stage(trace, "laboratory").records().getFirst(), "Todas las versiones de receta").rows()).hasSize(2);
        assertThat(table(stage(trace, "production").records().getFirst(), "Movimientos de consumo").rows()).hasSize(2);
        assertThat(table(stage(trace, "quality").records().getFirst(), "Pruebas de calidad").rows()).hasSize(2);
        assertThat(fact(returned, "Despacho de origen")).isEqualTo("DES-001001");
        assertThat(fact(returned, "OP de reproceso actual")).isEqualTo("OP-003001");
        assertThat(fact(stage(trace, "production").records().getFirst(), "Receta utilizada")).isEqualTo("LAB-000041 · A · V2");
        String json = new ObjectMapper().writeValueAsString(trace);
        assertThat(json).doesNotContain(FINANCIAL_SENTINEL, "password_hash", "unit_price", "standard_cost", "return_transport_cost", "credit_amount", " (ID)");
        assertThat(trace.stages().stream().flatMap(s -> s.records().stream()).flatMap(r -> r.facts().stream()).map(Fact::value)
                .filter(v -> v != null).toList()).noneMatch(v -> v.matches("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}"));
    }

    @Test void chronologyUsesRealInstantsAndDecisionAuthorsAndRetainsPartialImportedHistory() {
        OrderTrace trace = service.detail(order, fullAccess());
        assertThat(trace.timeline().stream().map(TraceEvent::occurredAt).filter(t -> t != null).map(Instant::parse).toList()).isSorted();
        assertThat(trace.timeline()).anySatisfy(event -> {
            assertThat(event.reference()).isEqualTo("CAL-000101");
            assertThat(event.action()).contains("Decisión");
            assertThat(event.actor()).isEqualTo("Persona que decidió");
        });
        TraceRecord inspected = stage(trace, "quality").records().getFirst();
        assertThat(inspected.actor()).isEqualTo("Persona creadora");
        assertThat(fact(inspected, "Inspección enviada por")).isEqualTo("Persona inspectora");
        assertThat(fact(inspected, "Decisión registrada por")).isEqualTo("Persona que decidió");
        assertThat(trace.timeline()).anyMatch(event -> event.id().equals(historicalRecipe + ":created"));
        assertThat(trace.timeline()).anyMatch(event -> event.id().equals(historicalIncident.toString()));
        assertThat(trace.timeline()).anyMatch(event -> event.id().equals(lab1 + ":created"));
        assertThat(trace.timeline()).anyMatch(event -> event.occurredAt() != null && Instant.parse(event.occurredAt()).isAfter(Instant.parse("2026-06-07T00:00:00Z")));
        assertThat(trace.timeZone()).isEqualTo("America/Lima");
        assertThat(trace.generatedAt()).endsWith("-05:00");
    }

    @Test void restrictedStagesDoNotQueryTheirRecordsOrLeakMirroredModuleEvents() throws Exception {
        JdbcTemplate observed = spy(jdbc);
        OrderTrace trace = new OrderTraceabilityService(observed).detail(order, auth("ORDERS_READ"));
        assertThat(trace.stages()).filteredOn(stage -> !"order".equals(stage.key()))
                .allSatisfy(stage -> { assertThat(stage.visibility()).isEqualTo("RESTRICTED"); assertThat(stage.records()).isEmpty(); });
        assertThat(trace.timeline()).allSatisfy(event -> assertThat(event.stage()).isEqualTo("order"));
        assertThat(new ObjectMapper().writeValueAsString(trace)).doesNotContain("reception-secret", "dispatch-secret", "quality-secret", "return-secret");
        List<String> statements = mockingDetails(observed).getInvocations().stream()
                .filter(invocation -> invocation.getMethod().getName().equals("queryForList"))
                .map(invocation -> invocation.getArgument(0, String.class).toLowerCase()).toList();
        assertThat(String.join("\n", statements)).doesNotContain("from fabric_receptions", "from lab_requests", "from production_orders",
                "from quality_inspections", "from dispatches", "from customer_returns", "from quotation_events", "from quotation_items");
        OrderTrace productionOnly = service.detail(order, auth("ORDERS_READ", "PRODUCTION_ORDERS_READ"));
        assertThat(new ObjectMapper().writeValueAsString(productionOnly)).doesNotContain("quality-secret", "dispatch-secret", "return-secret", "reception-secret");
        assertThat(stage(productionOnly, "production").records()).hasSize(4);
    }

    @Test void missingRecordedDecisionAuthorStaysUnknownRatherThanUsingCreatorOrInspector() {
        jdbc.update("update quality_inspections set decision_by=null where id=?", quality2);
        OrderTrace trace = service.detail(order, auth("ORDERS_READ", "QUALITY_READ"));
        TraceRecord record = stage(trace, "quality").records().stream().filter(r -> r.id().equals(quality2.toString())).findFirst().orElseThrow();
        assertThat(fact(record, "Decisión registrada por")).isNull();
        assertThat(trace.timeline()).anySatisfy(event -> {
            assertThat(event.id()).isEqualTo(quality2 + ":decision_at");
            assertThat(event.actor()).isNull();
        });
        assertThat(record.facts()).extracting(Fact::label).doesNotContain("Orden de producción", "Lote");
    }

    @Test void futureStagesStayExplicitlyEmptyAndUnknownOrdersAreNotFound() {
        OrderTrace trace = service.detail(nextDayOrder, fullAccess());
        assertThat(trace.stages()).filteredOn(stage -> !List.of("order", "quotation").contains(stage.key())).allSatisfy(stage -> {
            assertThat(stage.visibility()).isEqualTo("VISIBLE");
            assertThat(stage.records()).isEmpty();
            assertThat(stage.emptyMessage()).startsWith("Sin ");
        });
        assertThatThrownBy(() -> service.detail(UUID.randomUUID(), fullAccess())).isInstanceOf(NoSuchElementException.class);
    }

    @Test void printingRequiresExportPermissionAndTheExistingRolePolicy() {
        assertThat(service.detail(nextDayOrder, auth("ROLE_ADMIN", "REPORTS_EXPORT")).canPrint()).isTrue();
        assertThat(service.detail(nextDayOrder, auth("ROLE_ADMIN")).canPrint()).isFalse();
        assertThat(service.detail(nextDayOrder, auth("ORDERS_READ", "REPORTS_EXPORT", "ROLE_PRODUCTION")).canPrint()).isFalse();
        assertThat(service.detail(nextDayOrder, auth("ORDERS_READ", "REPORTS_EXPORT", "ROLE_PRODUCTION", "ROLE_QUALITY")).canPrint()).isTrue();
    }

    private void seed() {
        user(CREATED_BY, "Persona creadora"); user(INSPECTOR, "Persona inspectora"); user(DECIDER, "Persona que decidió");
        client = client("Cliente A"); otherClient = client("Cliente B"); emptyClient = client("Cliente sin pedidos");
        fabric = master("fabrics", "TEL-01", "Algodón"); color = master("dye_colors", "COL-01", "Azul");
        process = master("process_types", "PRO-01", "Teñido"); machine = master("machines", "MAQ-01", "Máquina de prueba");
        formula = row("formulas", "code", "FOR-01", "name", "Fórmula de prueba", "fabric_id", fabric, "color_id", color,
                "process_id", process, "created_at", time("2026-05-01T00:00:00Z"), "updated_at", time("2026-05-01T00:00:00Z"));
        formulaVersion = row("formula_versions", "formula_id", formula, "version_no", 1, "status", "RELEASED",
                "created_by", CREATED_BY, "created_at", time("2026-05-01T00:00:00Z"));
        order = salesOrder(client, "PED-000005", "COT-000021", "2026-06-01T05:00:00Z");
        quotation = jdbc.queryForObject("select quotation_id from sales_orders where id=?", UUID.class, order);
        dayEndOrder = salesOrder(client, "PED-000006", "COT-000022", "2026-06-02T04:59:59.999999Z");
        nextDayOrder = salesOrder(otherClient, "PED-000007", "COT-000023", "2026-06-02T05:00:00Z");
        previousDayOrder = salesOrder(otherClient, "PED-000008", "COT-000024", "2026-06-01T04:59:59.999999Z");
        item1 = item(1, "kg", "100"); item2 = item(2, "m", "200");
        reception1 = reception("REC-000031", "2026-06-01T09:00:00Z");
        reception2 = reception("REC-000032", "2026-06-01T10:00:00Z");
        UUID roll1 = receptionRoll(reception1, item1, "ROL-000071");
        receptionRoll(reception2, item2, "ROL-000072");
        lab1 = lab("LAB-000041", reception1, item1, "2026-06-01T11:00:00Z");
        lab2 = lab("LAB-000042", reception2, item2, "2026-06-01T12:00:00Z");
        recipe1 = recipe(lab1, 1, "SUPERSEDED", "2026-06-01T11:10:00Z"); historicalRecipe = recipe1;
        recipe2 = recipe(lab1, 2, "RELEASED", "2026-06-01T11:20:00Z");
        recipe3 = recipe(lab2, 1, "RELEASED", "2026-06-01T12:20:00Z");
        jdbc.update("update lab_requests set released_recipe_id=? where id=?", recipe2, lab1);
        row("lab_events", "lab_request_id", lab1, "event_type", "RECIPE_VERSION", "actor", CREATED_BY,
                "created_at", time("2026-06-01T11:20:00Z"), "comment", "Versión posterior documentada");
        row("lab_alternatives", "lab_request_id", lab1, "alternative_code", "A", "delta_e", new BigDecimal("0.5"),
                "visual_result", "MATCH", "updated_at", time("2026-06-01T11:20:00Z"));
        op1 = production("OP-001001", "LOTE-A", item1, lab1, recipe2, "DISPATCHED", "2026-06-01T13:00:00Z", null);
        op2 = production("OP-002001", "LOTE-B", item2, lab2, recipe3, "READY_FOR_DISPATCH", "2026-06-01T14:00:00Z", null);
        row("production_order_rolls", "production_order_id", op1, "reception_roll_id", roll1, "sequence_no", 1, "net_kg", new BigDecimal("100"));
        row("production_operations", "production_order_id", op1, "sequence_no", 1, "operation_code", "DYE", "operation_name", "Teñido",
                "planned_minutes", 60, "status", "COMPLETED", "operator_name", INSPECTOR,
                "actual_start", time("2026-06-01T14:00:00Z"), "actual_end", time("2026-06-01T15:00:00Z"));
        materials();
        historicalIncident = row("production_incidents", "production_order_id", op1, "incident_type", "PROCESS", "severity", "LOW",
                "description", "Incidencia importada", "actor", INSPECTOR, "created_at", time("2026-06-01T14:10:00Z"));
        row("production_incidents", "production_order_id", op1, "incident_type", "MACHINE", "severity", "MEDIUM",
                "description", "Incidencia con evento", "actor", INSPECTOR, "created_at", time("2026-06-01T14:20:00Z"));
        productionEvent(op1, "INCIDENT", "incidente registrado", "2026-06-01T14:20:00Z");
        quality1 = quality("CAL-000101", 1, "REPROCESS", "2026-06-02T09:00:00Z", "2026-06-02T12:00:00Z");
        quality2 = quality("CAL-000102", 2, "APPROVED", "2026-06-03T09:00:00Z", "2026-06-03T12:00:00Z");
        row("quality_events", "quality_inspection_id", quality1, "event_type", "DECISION", "from_status", "SUBMITTED",
                "to_status", "DECIDED", "from_result", "PENDING", "to_result", "REPROCESS", "actor", DECIDER,
                "created_at", time("2026-06-02T12:00:00Z"), "comment", "quality-secret");
        productionEvent(op1, "QUALITY_DECISION", "quality-secret", "2026-06-03T12:00:00Z");
        dispatch1 = dispatch("DES-001001", "DELIVERED", "40", "2026-06-03T13:00:00Z");
        dispatch2 = dispatch("DES-002001", "DISPATCHED", "60", "2026-06-03T14:00:00Z");
        UUID dispatchRoll = row("dispatch_rolls", "dispatch_id", dispatch1, "line_no", 1, "roll_code", "ROL-S-01", "weight_kg", new BigDecimal("40"));
        row("dispatch_rolls", "dispatch_id", dispatch2, "line_no", 1, "roll_code", "ROL-S-02", "weight_kg", new BigDecimal("60"));
        productionEvent(op1, "DISPATCH_STATUS", "dispatch-secret", "2026-06-03T15:00:00Z");
        row("sales_order_events", "sales_order_id", order, "from_status", "NEW", "to_status", "RECEIVED", "comment", "reception-secret",
                "actor", INSPECTOR, "created_at", time("2026-06-01T09:30:00Z"));
        row("sales_order_events", "sales_order_id", order, "from_status", "RECEIVED", "to_status", "PARTIALLY_DISPATCHED",
                "comment", "dispatch-secret", "actor", INSPECTOR, "created_at", time("2026-06-03T15:00:00Z"));
        customerReturn = row("customer_returns", "return_number", "DEV-001001", "dispatch_id", dispatch1, "source_production_order_id", op1,
                "sales_order_id", order, "client_id", client, "status", "REPROCESS_CREATED", "decision", "REPROCESS", "reason_code", "COLOR_VARIATION",
                "return_date", LocalDate.of(2026, 6, 4), "created_by", CREATED_BY, "created_at", time("2026-06-04T08:00:00Z"),
                "received_by", INSPECTOR, "received_at", time("2026-06-04T09:00:00Z"), "decision_by", DECIDER, "decision_at", time("2026-06-04T10:00:00Z"),
                "return_transport_cost", new BigDecimal(FINANCIAL_SENTINEL), "credit_amount", new BigDecimal(FINANCIAL_SENTINEL));
        row("customer_return_lines", "customer_return_id", customerReturn, "dispatch_roll_id", dispatchRoll, "line_no", 1,
                "roll_code", "ROL-S-01", "dispatched_weight_kg", new BigDecimal("40"), "returned_weight_kg", new BigDecimal("10"));
        oldReprocess = production("OP-003000", "LOTE-R-ANTERIOR", item1, lab1, recipe2, "CANCELLED", "2026-06-04T11:00:00Z", customerReturn);
        currentReprocess = production("OP-003001", "LOTE-R-ACTUAL", item1, lab1, recipe2, "PLANNED", "2026-06-05T11:00:00Z", customerReturn);
        jdbc.update("update customer_returns set reprocess_production_order_id=?,closed_by=?,closed_at=? where id=?",
                currentReprocess, DECIDER, time("2026-06-08T12:00:00Z"), customerReturn);
        productionEvent(currentReprocess, "RETURN_REPROCESS", "return-secret", "2026-06-05T11:00:00Z");
    }

    private void user(String email, String name) {
        row("app_users", "email", email, "display_name", name, "password_hash", "test-value-never-returned",
                "created_at", time("2026-01-01T00:00:00Z"), "updated_at", time("2026-01-01T00:00:00Z"));
    }

    private UUID client(String name) {
        return row("clients", "name", name, "document_number", UUID.randomUUID().toString().substring(0, 20),
                "created_at", time("2026-01-01T00:00:00Z"), "updated_at", time("2026-01-01T00:00:00Z"));
    }

    private UUID master(String table, String code, String name) {
        return row(table, "code", code, "name", name, "created_at", time("2026-01-01T00:00:00Z"), "updated_at", time("2026-01-01T00:00:00Z"));
    }

    private UUID salesOrder(UUID clientId, String number, String quoteNumber, String createdAt) {
        UUID quote = row("quotations", "quote_number", quoteNumber, "client_id", clientId, "status", "APPROVED",
                "total", new BigDecimal(FINANCIAL_SENTINEL), "created_by", CREATED_BY,
                "created_at", time("2026-05-30T09:00:00Z"), "updated_at", time("2026-05-30T09:00:00Z"));
        UUID id = row("sales_orders", "order_number", number, "quotation_id", quote, "client_id", clientId,
                "total", new BigDecimal(FINANCIAL_SENTINEL), "created_by", CREATED_BY, "created_at", time(createdAt), "updated_at", time(createdAt),
                "requested_date", LocalDate.of(2030, 1, 1));
        row("sales_order_events", "sales_order_id", id, "to_status", "NEW", "actor", CREATED_BY, "created_at", time(createdAt));
        return id;
    }

    private UUID item(int line, String unit, String quantity) {
        UUID quoteItem = row("quotation_items", "quotation_id", quotation, "line_no", line, "fabric_id", fabric, "color_id", color,
                "process_id", process, "quantity", new BigDecimal(quantity), "billable_quantity", new BigDecimal(quantity), "unit", unit,
                "unit_price", new BigDecimal(FINANCIAL_SENTINEL), "line_subtotal", new BigDecimal(FINANCIAL_SENTINEL), "line_total", new BigDecimal(FINANCIAL_SENTINEL));
        return row("sales_order_items", "sales_order_id", order, "quotation_item_id", quoteItem, "line_no", line, "fabric_id", fabric,
                "color_id", color, "process_id", process, "quantity", new BigDecimal(quantity), "billable_quantity", new BigDecimal(quantity),
                "unit", unit, "unit_price", new BigDecimal(FINANCIAL_SENTINEL), "line_total", new BigDecimal(FINANCIAL_SENTINEL));
    }

    private UUID reception(String number, String createdAt) {
        return row("fabric_receptions", "reception_number", number, "sales_order_id", order, "client_id", client, "status", "RELEASED",
                "received_date", LocalDate.of(2026, 6, 1), "received_by", INSPECTOR, "created_by", CREATED_BY,
                "created_at", time(createdAt), "updated_at", time(createdAt));
    }

    private UUID receptionRoll(UUID reception, UUID item, String code) {
        return row("reception_rolls", "reception_id", reception, "sales_order_item_id", item, "line_no", 1, "roll_code", code,
                "fabric_id", fabric, "inspection_status", "INSPECTED", "net_kg", new BigDecimal("100"),
                "created_at", time("2026-06-01T10:00:00Z"), "updated_at", time("2026-06-01T10:00:00Z"));
    }

    private UUID lab(String number, UUID reception, UUID item, String createdAt) {
        return row("lab_requests", "lab_number", number, "source_reception_id", reception, "sales_order_id", order,
                "sales_order_item_id", item, "client_id", client, "fabric_id", fabric, "color_id", color, "process_id", process,
                "status", "APPROVED", "reference_method", "Muestra", "color_standard", "Azul", "substrate", "Algodón", "actual_weight_kg", new BigDecimal("100"),
                "created_by", CREATED_BY, "created_at", time(createdAt), "updated_at", time(createdAt));
    }

    private UUID recipe(UUID lab, int version, String status, String createdAt) {
        UUID id = row("lab_recipe_versions", "lab_request_id", lab, "alternative_code", "A", "version_no", version, "status", status,
                "actual_weight_kg", new BigDecimal("100"), "bath_ratio", new BigDecimal("5"), "bath_volume_l", new BigDecimal("500"),
                "formula_id", formula, "formula_version_id", formulaVersion, "created_by", CREATED_BY, "created_at", time(createdAt));
        row("lab_recipe_components", "recipe_version_id", id, "line_no", 1, "material_name", "Colorante azul", "dosage", new BigDecimal("1"),
                "dosage_unit", "PCT_OWF", "calculated_quantity_kg", new BigDecimal("1"));
        return id;
    }

    private UUID production(String number, String batch, UUID item, UUID lab, UUID recipe, String status, String createdAt, UUID sourceReturn) {
        return row("production_orders", "production_number", number, "batch_number", batch, "lab_request_id", lab, "lab_recipe_version_id", recipe,
                "formula_id", formula, "formula_version_id", formulaVersion, "sales_order_id", order, "sales_order_item_id", item, "client_id", client,
                "machine_id", machine, "status", status, "batch_weight_kg", new BigDecimal("100"), "bath_volume_l", new BigDecimal("500"),
                "scheduled_start", time("2026-06-05T14:00:00Z"), "scheduled_end", time("2026-06-05T15:00:00Z"), "estimated_minutes", 60,
                "created_by", CREATED_BY, "created_at", time(createdAt), "updated_at", time(createdAt), "source_return_id", sourceReturn);
    }

    private void productionEvent(UUID op, String type, String detail, String at) {
        row("production_events", "production_order_id", op, "event_type", type, "from_status", "IN_PROCESS", "to_status", "IN_PROCESS",
                "comment", detail, "actor", DECIDER, "created_at", time(at));
    }

    private void materials() {
        UUID inventory = row("inventory_items", "code", "INS-01", "name", "Colorante azul", "standard_cost", new BigDecimal(FINANCIAL_SENTINEL));
        UUID material = row("production_material_requirements", "production_order_id", op1, "line_no", 1, "material_name", "Colorante azul",
                "inventory_item_id", inventory, "dosage", new BigDecimal("1"), "dosage_unit", "PCT_OWF", "planned_quantity_kg", new BigDecimal("1"),
                "actual_quantity_kg", new BigDecimal("1.5"), "consumption_confirmed", true, "consumption_confirmed_by", INSPECTOR,
                "consumption_confirmed_at", time("2026-06-01T15:10:00Z"));
        for (String kind : List.of("ISSUE", "RETURN")) row("production_material_consumptions", "production_order_id", op1,
                "production_material_requirement_id", material, "inventory_item_id", inventory, "movement_kind", kind,
                "quantity_kg", new BigDecimal("0.5"), "actor", INSPECTOR, "created_at", time("2026-06-01T15:10:00Z"));
    }

    private UUID quality(String number, int attempt, String result, String createdAt, String decidedAt) {
        UUID id = row("quality_inspections", "inspection_number", number, "production_order_id", op1, "attempt_no", attempt,
                "status", "DECIDED", "result", result, "created_by", CREATED_BY, "created_at", time(createdAt),
                "inspected_by", INSPECTOR, "inspected_at", time(createdAt), "decision_by", DECIDER, "decision_at", time(decidedAt));
        for (int line = 1; line <= 2; line++) row("quality_checks", "quality_inspection_id", id, "line_no", line, "check_type", "PH",
                "parameter_name", "pH " + line, "target_value", "7", "actual_value", "7", "result", "PASS");
        return id;
    }

    private UUID dispatch(String number, String status, String kg, String createdAt) {
        return row("dispatches", "dispatch_number", number, "production_order_id", op1, "sales_order_id", order, "client_id", client,
                "status", status, "dispatch_date", LocalDate.of(2026, 6, 3), "total_weight_kg", new BigDecimal(kg),
                "created_by", CREATED_BY, "created_at", time(createdAt), "actual_dispatch_at", time(createdAt),
                "delivered_at", "DELIVERED".equals(status) ? time("2026-06-03T18:00:00Z") : null);
    }

    private static UUID row(String table, Object... fields) {
        Map<String, Object> values = new LinkedHashMap<>();
        for (int i = 0; i < fields.length; i += 2) values.put((String) fields[i], fields[i + 1]);
        return jdbc.queryForObject("insert into " + table + " (" + String.join(",", values.keySet()) + ") values ("
                + String.join(",", java.util.Collections.nCopies(values.size(), "?")) + ") returning id", UUID.class, values.values().toArray());
    }

    private static Timestamp time(String iso) { return Timestamp.from(Instant.parse(iso)); }
    private static Authentication fullAccess() { return auth("ROLE_ADMIN", "REPORTS_EXPORT"); }
    private static Authentication auth(String... permissions) {
        return UsernamePasswordAuthenticationToken.authenticated("viewer", "", Arrays.stream(permissions).map(SimpleGrantedAuthority::new).toList());
    }
    private static Stage stage(OrderTrace trace, String key) { return trace.stages().stream().filter(stage -> stage.key().equals(key)).findFirst().orElseThrow(); }
    private static TraceTable table(TraceRecord record, String title) { return record.tables().stream().filter(table -> table.title().equals(title)).findFirst().orElseThrow(); }
    private static String fact(TraceRecord record, String label) { return record.facts().stream().filter(fact -> fact.label().equals(label)).findFirst().orElseThrow().value(); }
}

package com.ngtintoreria.erp.procurement;

import com.ngtintoreria.erp.audit.AuditService;
import com.ngtintoreria.erp.inventory.InventoryController;
import com.ngtintoreria.erp.inventory.InventoryService;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.DefaultTransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

import static com.ngtintoreria.erp.procurement.PurchaseOrderService.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

/**
 * Servicios reales sobre migraciones reales, en un esquema temporal.
 * Cada caso se revierte; cada operación usa un savepoint para comprobar también
 * que un error intermedio no conserva cabeceras, cantidades ni movimientos.
 */
@EnabledIfEnvironmentVariable(named = "TRACEABILITY_TEST_DB_URL", matches = ".+")
class PurchaseOrderPostgresTest {
    private static final String SCHEMA = "purchase_order_test_" + UUID.randomUUID().toString().replace("-", "");
    private static final String ACTOR = "qa-compras";
    private static final LocalDate EXPECTED_DATE = LocalDate.of(2027, 1, 15);
    private static JdbcTemplate jdbc;
    private static DataSourceTransactionManager transactions;
    private TransactionStatus transaction;
    private TransactionTemplate operation;
    private InventoryService inventory;
    private InventoryController inventoryController;
    private PurchaseOrderService orders;
    private UUID supplierId;
    private UUID itemId;
    private final Authentication actor = new UsernamePasswordAuthenticationToken(ACTOR, "unused",
            List.of(new SimpleGrantedAuthority("INVENTORY_ITEMS_WRITE")));

    @BeforeAll static void database() {
        String url = System.getenv("TRACEABILITY_TEST_DB_URL");
        String user = System.getenv().getOrDefault("TRACEABILITY_TEST_DB_USER", "postgres");
        String password = System.getenv().getOrDefault("TRACEABILITY_TEST_DB_PASSWORD", "");
        Flyway.configure().dataSource(url, user, password).schemas(SCHEMA).defaultSchema(SCHEMA)
                .locations("classpath:db/migration").load().migrate();
        DriverManagerDataSource source = new DriverManagerDataSource(
                url + (url.contains("?") ? "&" : "?") + "currentSchema=" + SCHEMA, user, password);
        jdbc = new JdbcTemplate(source);
        transactions = new DataSourceTransactionManager(source);
    }

    @AfterAll static void cleanup() {
        if (jdbc != null) jdbc.execute("drop schema " + SCHEMA + " cascade");
    }

    @BeforeEach void setup() {
        transaction = transactions.getTransaction(new DefaultTransactionDefinition());
        operation = new TransactionTemplate(transactions);
        operation.setPropagationBehavior(TransactionDefinition.PROPAGATION_NESTED);
        AuditService audit = mock(AuditService.class);
        inventory = new InventoryService(jdbc, audit);
        inventoryController = new InventoryController(inventory);
        orders = new PurchaseOrderService(jdbc, audit, inventory);
        supplierId = UUID.randomUUID();
        jdbc.update("""
                insert into suppliers(id,ruc,name,active,created_at,updated_at)
                values(?,'20000000001','Proveedor QA de insumos',true,now(),now())
                """, supplierId);
        itemId = (UUID) quickItem("QA-SAL-001", "Sal industrial QA").get("id");
    }

    @AfterEach void rollback() {
        if (transaction != null && !transaction.isCompleted()) transactions.rollback(transaction);
    }

    @Test void quickCatalogCreationDoesNotCreateStockLotsOrKardexEntries() {
        Map<String, Object> item = stock();
        assertEquals("QA-SAL-001", item.get("code"));
        assertEquals("KG", item.get("baseUnit"));
        assertAmount("0", item.get("physicalQuantity"));
        assertAmount("0", item.get("availableQuantity"));
        assertAmount("0", item.get("reservedQuantity"));
        assertAmount("0", item.get("inPurchaseQuantity"));
        assertEquals(0, count("select count(*) from inventory_lots where inventory_item_id=?", itemId));
        assertEquals(0, count("select count(*) from inventory_movements where inventory_item_id=?", itemId));
    }

    @Test void manualOrderPreservesExpectedDateAndSupportsZeroIgvAndTwoPartialReceipts() {
        Map<String, Object> draft = create("0", "0");
        UUID orderId = id(draft);
        UUID lineId = lineId(draft);
        assertEquals("DRAFT", header(draft).get("status"));
        assertEquals(EXPECTED_DATE, asDate(header(draft).get("expected_date")));
        assertAmount("25", lines(draft).getFirst().get("quantity"));
        assertAmount("10", lines(draft).getFirst().get("unit_price"));
        assertAmount("250", header(draft).get("subtotal"));
        assertAmount("45", header(draft).get("igv_amount"));
        assertAmount("295", header(draft).get("total"));
        assertAmount("0", stock().get("physicalQuantity"));

        Map<String, Object> exempt = inTransaction(() -> orders.updateDraft(orderId,
                update(lineId, "25", "0", "0", "0", EXPECTED_DATE, "Orden QA"), ACTOR));
        assertAmount("0", header(exempt).get("igv_rate"));
        assertAmount("0", header(exempt).get("igv_amount"));
        assertAmount("250", header(exempt).get("total"));
        assertEquals(EXPECTED_DATE, asDate(header(exempt).get("expected_date")));

        Map<String, Object> taxed = inTransaction(() -> orders.updateDraft(orderId,
                update(lineId, "25", "0", "0", "18", EXPECTED_DATE, "Orden QA"), ACTOR));
        assertAmount("18", header(taxed).get("igv_rate"));
        assertAmount("295", header(taxed).get("total"));

        Map<String, Object> issued = issue(orderId);
        assertEquals("ISSUED", header(issued).get("status"));
        assertAmount("25", stock().get("inPurchaseQuantity"));
        assertAmount("0", stock().get("physicalQuantity"));

        Map<String, Object> partial = receive(orderId, lineId, "10", "LOTE-QA-10");
        assertEquals("PARTIALLY_RECEIVED", header(partial).get("status"));
        assertAmount("10", lines(partial).getFirst().get("received_quantity"));
        assertAmount("15", lines(partial).getFirst().get("pending_quantity"));
        assertAmount("10", stock().get("physicalQuantity"));
        assertAmount("15", stock().get("inPurchaseQuantity"));
        assertEquals(1, receipts(partial).size());
        assertMovement(orderId, "LOTE-QA-10", "10", "10");

        Map<String, Object> completed = receive(orderId, lineId, "15", "LOTE-QA-15");
        assertEquals("RECEIVED", header(completed).get("status"));
        assertAmount("25", lines(completed).getFirst().get("received_quantity"));
        assertAmount("0", lines(completed).getFirst().get("pending_quantity"));
        assertAmount("25", stock().get("physicalQuantity"));
        assertAmount("25", stock().get("availableQuantity"));
        assertAmount("0", stock().get("reservedQuantity"));
        assertAmount("0", stock().get("inPurchaseQuantity"));
        assertEquals(2, receipts(completed).size());
        assertEquals(2, count("select count(*) from inventory_movements where inventory_item_id=?", itemId));
        assertAmount("25", jdbc.queryForObject("select sum(quantity) from inventory_movements where inventory_item_id=?", BigDecimal.class, itemId));
        assertAmount("25", jdbc.queryForObject("select sum(current_quantity) from inventory_lots where inventory_item_id=?", BigDecimal.class, itemId));
        assertMovement(orderId, "LOTE-QA-15", "15", "25");
        assertEquals(EXPECTED_DATE, asDate(header(completed).get("expected_date")));
    }

    @Test void receivingMoreThanOrderedLeavesNoReceiptOrStockBehind() {
        Map<String, Object> order = create("0", "0");
        UUID orderId = id(order), lineId = lineId(order);
        issue(orderId);

        var failure = assertThrows(IllegalArgumentException.class,
                () -> receive(orderId, lineId, "26", "EXCESO-QA"));
        assertTrue(failure.getMessage().contains("supera el pendiente"));
        Map<String, Object> after = orders.detail(orderId);
        assertEquals("ISSUED", header(after).get("status"));
        assertAmount("0", lines(after).getFirst().get("received_quantity"));
        assertAmount("25", lines(after).getFirst().get("pending_quantity"));
        assertTrue(receipts(after).isEmpty());
        assertAmount("0", stock().get("physicalQuantity"));
        assertEquals(0, count("select count(*) from inventory_movements where inventory_item_id=?", itemId));
        assertEquals(0, count("select count(*) from inventory_lots where inventory_item_id=?", itemId));
    }

    @Test void anOverReceiptAfterAValidRowRollsBackAllIntermediateWrites() {
        Map<String, Object> order = create("0", "0");
        UUID orderId = id(order), lineId = lineId(order);
        issue(orderId);
        receive(orderId, lineId, "10", "LOTE-VALIDO-QA");
        Object version = header(orders.detail(orderId)).get("version_no");

        // Quedan 15 kg: la primera fila de 5 kg escribe; la segunda de 11 kg debe
        // fallar y revertir también esa primera fila, su lote y su movimiento.
        ReceiptRequest invalid = new ReceiptRequest("GUIA", "QA-ERROR", "Debe revertirse",
                List.of(new ReceiptLine(lineId, decimal("5"), "LOTE-A-REVERTIR", null),
                        new ReceiptLine(lineId, decimal("11"), "LOTE-EXCESO", null)));
        assertThrows(IllegalArgumentException.class,
                () -> inTransaction(() -> orders.receive(orderId, invalid, ACTOR)));

        Map<String, Object> after = orders.detail(orderId);
        assertEquals("PARTIALLY_RECEIVED", header(after).get("status"));
        assertEquals(version, header(after).get("version_no"));
        assertAmount("10", lines(after).getFirst().get("received_quantity"));
        assertAmount("15", lines(after).getFirst().get("pending_quantity"));
        assertAmount("10", stock().get("physicalQuantity"));
        assertEquals(1, receipts(after).size());
        assertEquals(1, count("select count(*) from purchase_receipt_items where inventory_item_id=?", itemId));
        assertEquals(1, count("select count(*) from inventory_movements where inventory_item_id=?", itemId));
        assertEquals(1, count("select count(*) from inventory_lots where inventory_item_id=?", itemId));
        assertEquals(0, count("select count(*) from inventory_lots where inventory_item_id=? and lot_code='LOTE-A-REVERTIR'", itemId));
        assertMovement(orderId, "LOTE-VALIDO-QA", "10", "10");
    }

    @ParameterizedTest
    @ValueSource(strings = {"ORDER", "LINE"})
    void excessiveDiscountOnCreationRollsBackHeaderAndLines(String type) {
        int beforeOrders = count("select count(*) from purchase_orders");
        int beforeLines = count("select count(*) from purchase_order_items");
        var failure = assertThrows(IllegalArgumentException.class,
                () -> create("ORDER".equals(type) ? "251" : "0", "LINE".equals(type) ? "251" : "0"));
        assertTrue(failure.getMessage().contains("descuento"));
        assertEquals(beforeOrders, count("select count(*) from purchase_orders"));
        assertEquals(beforeLines, count("select count(*) from purchase_order_items"));
        assertAmount("0", stock().get("physicalQuantity"));
        assertEquals(0, count("select count(*) from inventory_movements where inventory_item_id=?", itemId));
    }

    @ParameterizedTest
    @ValueSource(strings = {"ORDER", "LINE"})
    void excessiveDiscountOnUpdateRestoresThePreviousHeaderAndLine(String type) {
        Map<String, Object> before = create("0", "0");
        UUID orderId = id(before), lineId = lineId(before);
        DraftUpdate invalid = update(lineId, "26", "LINE".equals(type) ? "261" : "0",
                "ORDER".equals(type) ? "261" : "0", "0", EXPECTED_DATE.plusDays(7), "No debe persistir");
        assertThrows(IllegalArgumentException.class,
                () -> inTransaction(() -> orders.updateDraft(orderId, invalid, ACTOR)));

        Map<String, Object> after = orders.detail(orderId);
        assertEquals(header(before).get("version_no"), header(after).get("version_no"));
        assertEquals(header(before).get("notes"), header(after).get("notes"));
        assertEquals(EXPECTED_DATE, asDate(header(after).get("expected_date")));
        assertAmount("0", header(after).get("discount"));
        assertAmount("18", header(after).get("igv_rate"));
        assertAmount("295", header(after).get("total"));
        assertAmount("25", lines(after).getFirst().get("quantity"));
        assertAmount("10", lines(after).getFirst().get("unit_price"));
        assertAmount("0", lines(after).getFirst().get("line_discount"));
        assertAmount("250", lines(after).getFirst().get("line_total"));
    }

    @Test void quickCreationRejectsExistingCodeOrNameIgnoringCaseWithoutAddingInventory() {
        int before = count("select count(*) from inventory_items");
        var codeFailure = assertThrows(IllegalArgumentException.class,
                () -> quickItem("qa-sal-001", "Insumo distinto QA"));
        var nameFailure = assertThrows(IllegalArgumentException.class,
                () -> quickItem("QA-OTRO", "sal INDUSTRIAL qa"));
        assertTrue(codeFailure.getMessage().contains("código"));
        assertTrue(nameFailure.getMessage().contains("nombre"));
        assertEquals(before, count("select count(*) from inventory_items"));
        assertAmount("0", stock().get("physicalQuantity"));
        assertEquals(0, count("select count(*) from inventory_movements where inventory_item_id=?", itemId));
    }

    private Map<String, Object> quickItem(String code, String name) {
        return inTransaction(() -> inventoryController.createQuickItem(new InventoryService.ItemRequest(
                null, code, name, "KG", BigDecimal.ZERO, BigDecimal.ZERO, decimal("13"), true), actor));
    }

    private Map<String, Object> create(String orderDiscount, String lineDiscount) {
        ManualCreate request = new ManualCreate(supplierId, EXPECTED_DATE, "PEN", "Contado", "Planta QA",
                "Orden QA", decimal(orderDiscount), decimal("18"), List.of(new OrderLineInput(
                null, itemId, decimal("25"), "KG", decimal("10"), decimal(lineDiscount))));
        return inTransaction(() -> orders.createManual(request, ACTOR));
    }

    private DraftUpdate update(UUID lineId, String quantity, String lineDiscount, String orderDiscount,
                               String rate, LocalDate expected, String notes) {
        return new DraftUpdate(supplierId, expected, "PEN", "Contado", "Planta QA", notes,
                decimal(orderDiscount), decimal(rate), List.of(new OrderLineInput(
                lineId, itemId, decimal(quantity), "KG", decimal("10"), decimal(lineDiscount))));
    }

    private Map<String, Object> issue(UUID id) {
        return inTransaction(() -> orders.action(id, new ActionRequest("ISSUE"), ACTOR, true));
    }

    private Map<String, Object> receive(UUID id, UUID line, String quantity, String lot) {
        return inTransaction(() -> orders.receive(id, new ReceiptRequest("GUIA", "QA-" + lot,
                "Recepción de prueba", List.of(new ReceiptLine(line, decimal(quantity), lot, null))), ACTOR));
    }

    private void assertMovement(UUID order, String lot, String quantity, String balance) {
        Map<String, Object> movement = inventory.movements(1000).stream()
                .filter(m -> itemId.equals(m.get("itemId")) && lot.equals(m.get("lotCode")))
                .findFirst().orElseThrow();
        assertEquals("PURCHASE_RECEIPT", movement.get("movementType"));
        assertEquals("PURCHASE_ORDER", movement.get("referenceType"));
        assertEquals(order, movement.get("referenceId"));
        assertAmount(quantity, movement.get("quantity"));
        assertAmount(balance, movement.get("balanceAfter"));
        assertAmount("10", jdbc.queryForObject("select unit_cost from inventory_lots where inventory_item_id=? and lot_code=?",
                BigDecimal.class, itemId, lot));
    }

    private Map<String, Object> stock() {
        return inventory.items().stream().filter(i -> itemId.equals(i.get("id"))).findFirst().orElseThrow();
    }

    private <T> T inTransaction(Supplier<T> work) {
        return operation.execute(status -> work.get());
    }

    private int count(String sql, Object... args) {
        Integer result = jdbc.queryForObject(sql, Integer.class, args);
        return result == null ? 0 : result;
    }

    private static UUID id(Map<String, Object> order) { return (UUID) header(order).get("id"); }
    private static UUID lineId(Map<String, Object> order) { return (UUID) lines(order).getFirst().get("id"); }
    @SuppressWarnings("unchecked") private static Map<String, Object> header(Map<String, Object> order) { return (Map<String, Object>) order.get("header"); }
    @SuppressWarnings("unchecked") private static List<Map<String, Object>> lines(Map<String, Object> order) { return (List<Map<String, Object>>) order.get("items"); }
    @SuppressWarnings("unchecked") private static List<Map<String, Object>> receipts(Map<String, Object> order) { return (List<Map<String, Object>>) order.get("receipts"); }
    private static BigDecimal decimal(String value) { return new BigDecimal(value); }
    private static LocalDate asDate(Object value) { return value instanceof java.sql.Date date ? date.toLocalDate() : LocalDate.parse(value.toString()); }
    private static void assertAmount(String expected, Object actual) {
        assertNotNull(actual);
        assertEquals(0, decimal(expected).compareTo(new BigDecimal(actual.toString())),
                () -> "Esperado " + expected + ", recibido " + actual);
    }
}

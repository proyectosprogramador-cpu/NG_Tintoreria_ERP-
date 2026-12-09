package com.ngtintoreria.erp.clientanalytics;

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
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.UUID;

import static com.ngtintoreria.erp.clientanalytics.ClientAnalyticsDtos.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mockingDetails;
import static org.mockito.Mockito.spy;

/** Comprueba las consultas sobre las migraciones reales en un esquema temporal. */
@EnabledIfEnvironmentVariable(named = "TRACEABILITY_TEST_DB_URL", matches = ".+")
class ClientAnalyticsPostgresTest {
    private static final String SCHEMA = "client_stats_test_" + UUID.randomUUID().toString().replace("-", "");
    private static final LocalDate DAY = LocalDate.of(2026, 6, 1);
    private static final String FINANCIAL_SENTINEL = "998877.66";
    private static JdbcTemplate jdbc;
    private static DataSourceTransactionManager transactions;
    private TransactionStatus transaction;
    private ClientAnalyticsService service;
    private UUID client, sameNameClient, cancelledClient, emptyClient, fabric, secondFabric, color, process, secondProcess, finish;
    private FixtureOrder first, second, cancelled, withoutItems, previousDay, nextDay;
    private int documentNumber;

    @BeforeAll static void database() {
        String url = System.getenv("TRACEABILITY_TEST_DB_URL");
        String user = System.getenv().getOrDefault("TRACEABILITY_TEST_DB_USER", "postgres");
        String password = System.getenv().getOrDefault("TRACEABILITY_TEST_DB_PASSWORD", "");
        Flyway.configure().dataSource(url, user, password).schemas(SCHEMA).defaultSchema(SCHEMA)
                .locations("classpath:db/migration").load().migrate();
        DriverManagerDataSource dataSource = new DriverManagerDataSource(
                url + (url.contains("?") ? "&" : "?") + "currentSchema=" + SCHEMA, user, password);
        jdbc = new JdbcTemplate(dataSource);
        transactions = new DataSourceTransactionManager(dataSource);
    }

    @AfterAll static void cleanup() {
        if (jdbc != null) jdbc.execute("drop schema " + SCHEMA + " cascade");
    }

    @BeforeEach void setup() {
        transaction = transactions.getTransaction(new DefaultTransactionDefinition());
        service = new ClientAnalyticsService(jdbc);
        seed();
    }

    @AfterEach void rollback() {
        if (transaction != null) transactions.rollback(transaction);
    }

    @Test void countsHeadersOnceAndSumsOnlyRequestedNonCancelledQuantitiesByNormalizedUnit() {
        Analytics result = summary(null, DAY, DAY, "PROCESS", "ORDERS", null);
        assertThat(result.summary().registeredOrders()).isEqualTo(5);
        assertThat(result.summary().nonCancelledOrders()).isEqualTo(3);
        assertThat(result.summary().cancelledOrders()).isEqualTo(2);
        assertThat(result.summary().clientCount()).isEqualTo(3);
        assertThat(result.summary().quantities()).extracting(UnitTotal::unit).containsExactly("KG", "M", "ROLLO", "SERVICIO");
        assertQuantity(result.summary().quantities(), "KG", "10");
        assertQuantity(result.summary().quantities(), "M", "8");
        assertQuantity(result.summary().quantities(), "ROLLO", "2");
        assertQuantity(result.summary().quantities(), "SERVICIO", "3");
        assertThat(result.statuses()).anySatisfy(s -> {
            assertThat(s.status()).isEqualTo("CANCELLED");
            assertThat(s.orders()).isEqualTo(2);
            assertThat(s.label()).isEqualTo("Cancelado");
        });
        assertThat(result.ranking().categoryCount()).isEqualTo(2);
        RankingRow repeated = rankingRow(result, process);
        assertThat(repeated.orderCount()).isEqualTo(2);
        assertThat(repeated.lineCount()).isEqualTo(5);
        assertQuantity(repeated.quantities(), "KG", "10");
        assertThat(result.clients().rows()).extracting(ClientRow::clientId)
                .containsExactly(client.toString(), sameNameClient.toString(), cancelledClient.toString());
        assertThat(result.clients().rows().getFirst().lastOrderAt()).isEqualTo("2026-06-02T04:59:59.999999Z");
        assertThat(result.clients().rows().getLast().quantities()).isEmpty();
        assertThat(result.orders().total()).isEqualTo(5);
        assertThat(result.orders().rows()).extracting(OrderRow::id).contains(withoutItems.id().toString());
        assertThat(orderRow(result, withoutItems.id()).quantities()).isEmpty();
        assertQuantity(orderRow(result, cancelled.id()).quantities(), "KG", "999");
        assertThat(result.orders().rows()).allSatisfy(row -> assertThat(Instant.parse(row.createdAt())).isNotNull());
        assertThat(result.timeZone()).isEqualTo("America/Lima");
        assertThat(OffsetDateTime.parse(result.generatedAt()).getOffset().getTotalSeconds()).isEqualTo(-5 * 3600);
    }

    @Test void filtersEverySectionByTheSelectedClientAndFullLimaCreationDay() {
        Analytics result = summary(client, DAY, DAY, "PROCESS", "ORDERS", null);
        assertThat(result.selectedClient()).isEqualTo(new ClientOption(client.toString(), "Cliente compartido"));
        assertThat(result.filters()).isEqualTo(new Filters(client.toString(), "2026-06-01", "2026-06-01", "PROCESS", "ORDERS", null));
        assertThat(result.summary().registeredOrders()).isEqualTo(3);
        assertThat(result.summary().nonCancelledOrders()).isEqualTo(2);
        assertThat(result.summary().cancelledOrders()).isOne();
        assertThat(result.summary().clientCount()).isOne();
        assertQuantity(result.summary().quantities(), "KG", "4");
        assertQuantity(result.summary().quantities(), "M", "7");
        assertThat(result.orders().rows()).extracting(OrderRow::id)
                .containsExactly(cancelled.id().toString(), withoutItems.id().toString(), first.id().toString())
                .doesNotContain(previousDay.id().toString(), nextDay.id().toString(), second.id().toString());
        assertThat(result.clients().total()).isOne();
        assertThat(result.clients().rows()).singleElement().satisfies(row -> {
            assertThat(row.clientId()).isEqualTo(client.toString());
            assertThat(row.registeredOrders()).isEqualTo(3);
            assertQuantity(row.quantities(), "KG", "4");
        });
        assertThat(result.trend().grouping()).isEqualTo("DAY");
        assertThat(result.trend().points()).singleElement().satisfies(point -> {
            assertThat(point.period()).isEqualTo("2026-06-01");
            assertThat(point.orders()).isEqualTo(2);
            assertThat(point.cancelledOrders()).isOne();
        });
        assertThat(rankingRow(result, process).orderCount()).isOne();
        assertThat(rankingRow(result, process).lineCount()).isEqualTo(4);
        assertThat(summary(client, DAY, null, "PROCESS", "ORDERS", null).summary().registeredOrders()).isEqualTo(4);
        assertThat(summary(client, null, DAY, "PROCESS", "ORDERS", null).summary().registeredOrders()).isEqualTo(4);
    }

    @Test void keepsSameNameClientsSeparateAndPreservesHistoricalClientOptionsWithoutCurrentActivity() {
        assertThat(service.clients()).extracting(ClientOption::id)
                .contains(client.toString(), sameNameClient.toString(), cancelledClient.toString()).doesNotContain(emptyClient.toString());
        assertThat(service.clients()).filteredOn(c -> c.name().equals("Cliente compartido")).hasSize(2);
        Analytics empty = summary(client, LocalDate.of(2030, 1, 1), LocalDate.of(2030, 1, 31), "PROCESS", "ORDERS", null);
        assertThat(empty.selectedClient().id()).isEqualTo(client.toString());
        assertThat(empty.summary().registeredOrders()).isZero();
        assertThat(empty.summary().quantities()).isEmpty();
        assertThat(empty.statuses()).isEmpty();
        assertThat(empty.trend().points()).isEmpty();
        assertThat(empty.ranking().categoryCount()).isZero();
        assertThat(empty.ranking().rows()).isEmpty();
        assertThat(empty.clients().total()).isZero();
        assertThat(empty.clients().rows()).isEmpty();
        assertThat(empty.orders().total()).isZero();
        assertThat(empty.orders().rows()).isEmpty();
        assertThatThrownBy(() -> summary(emptyClient, null, null, "PROCESS", "ORDERS", null)).isInstanceOf(NoSuchElementException.class);
        assertThatThrownBy(() -> summary(UUID.randomUUID(), null, null, "PROCESS", "ORDERS", null)).isInstanceOf(NoSuchElementException.class);
    }

    @Test void cancelledOnlyClientsKeepTheirRecordsWithoutDemandOrConsideredOrders() {
        Analytics result = summary(cancelledClient, DAY, DAY, "PROCESS", "QUANTITY", "M");
        assertThat(result.summary().registeredOrders()).isOne();
        assertThat(result.summary().nonCancelledOrders()).isZero();
        assertThat(result.summary().cancelledOrders()).isOne();
        assertThat(result.summary().quantities()).isEmpty();
        assertThat(result.ranking().categoryCount()).isZero();
        assertThat(result.ranking().rows()).isEmpty();
        assertThat(result.clients().rows()).singleElement().satisfies(row -> {
            assertThat(row.nonCancelledOrders()).isZero();
            assertThat(row.quantities()).isEmpty();
        });
        assertThat(result.trend().points()).singleElement().satisfies(point -> {
            assertThat(point.orders()).isZero();
            assertThat(point.cancelledOrders()).isOne();
        });
        assertQuantity(result.orders().rows().getFirst().quantities(), "M", "5000");
    }

    @Test void everyDimensionKeepsIdsAndMissingFinishesUseAClearCategory() {
        Analytics fabrics = summary(null, DAY, DAY, "FABRIC", "ORDERS", null);
        assertThat(fabrics.ranking().categoryCount()).isEqualTo(2);
        assertThat(fabrics.ranking().rows()).extracting(RankingRow::key).containsExactlyInAnyOrder(fabric.toString(), secondFabric.toString());
        assertThat(fabrics.ranking().rows()).allSatisfy(row -> assertThat(row.name()).contains("Tela compartida"));
        Analytics colors = summary(null, DAY, DAY, "COLOR", "ORDERS", null);
        assertThat(colors.ranking().rows()).singleElement().satisfies(row -> {
            assertThat(row.key()).isEqualTo(color.toString());
            assertThat(row.orderCount()).isEqualTo(2);
            assertThat(row.lineCount()).isEqualTo(7);
        });
        Analytics finishes = summary(null, DAY, DAY, "FINISH", "ORDERS", null);
        assertThat(finishes.ranking().categoryCount()).isEqualTo(2);
        assertThat(finishes.ranking().rows()).anySatisfy(row -> {
            assertThat(row.name()).isEqualTo("Sin acabado registrado");
            assertThat(row.orderCount()).isEqualTo(2);
            assertThat(row.lineCount()).isEqualTo(6);
        });
        assertThat(rankingRow(finishes, finish).orderCount()).isOne();
    }

    @Test void quantityRanksAllCategoriesBeforeTopTenAndTheRankingUnitChangesNoGlobalStatistics() {
        UUID rankedClient = client("Cliente ranking");
        List<UUID> categories = new ArrayList<>();
        for (int i = 0; i < 22; i++) {
            UUID category = master("process_types", "R-" + String.format("%02d", i), "Proceso " + String.format("%02d", i));
            categories.add(category);
            FixtureOrder order = order(rankedClient, "NEW", "2026-07-01T12:00:00Z");
            line(order, 1, category, fabric, null, "KG", i == 21 ? "1000.875" : Integer.toString(i + 1));
            if (i == 0) line(order, 2, category, fabric, null, "kg", "1");
        }
        for (int i = 0; i < 2; i++) {
            line(order(rankedClient, "NEW", "2026-07-01T13:00:00Z"), 1, categories.getFirst(), fabric, null, "KG", "1");
        }
        line(order(rankedClient, "NEW", "2026-07-01T14:00:00Z"), 1, categories.get(1), fabric, null, "KG", "1");
        UUID meters = master("process_types", "R-M", "Proceso de metros");
        line(order(rankedClient, "NEW", "2026-07-01T15:00:00Z"), 1, meters, fabric, null, "M", "10000");
        UUID cancelledCategory = master("process_types", "R-X", "Proceso cancelado");
        line(order(rankedClient, "CANCELLED", "2026-07-01T16:00:00Z"), 1, cancelledCategory, fabric, null, "KG", "100000");

        Analytics frequency = summary(rankedClient, null, null, "PROCESS", "ORDERS", null);
        assertThat(frequency.ranking().categoryCount()).isEqualTo(23);
        assertThat(frequency.ranking().rows()).hasSize(10);
        assertThat(frequency.ranking().rows().getFirst().key()).isEqualTo(categories.getFirst().toString());
        assertThat(frequency.ranking().rows().getFirst().orderCount()).isEqualTo(3);
        assertThat(frequency.ranking().rows().getFirst().lineCount()).isEqualTo(4);
        assertThat(frequency.ranking().rows()).extracting(RankingRow::key).doesNotContain(categories.getLast().toString(), cancelledCategory.toString());
        Analytics quantity = summary(rankedClient, null, null, "process", "quantity", " kg ");
        assertThat(quantity.filters().unit()).isEqualTo("KG");
        assertThat(quantity.ranking().categoryCount()).isEqualTo(22);
        assertThat(quantity.ranking().rows()).hasSize(10);
        assertThat(quantity.ranking().rows().getFirst().key()).isEqualTo(categories.getLast().toString());
        assertQuantity(quantity.ranking().rows().getFirst().quantities(), "KG", "1000.875");
        assertThat(quantity.ranking().rows()).extracting(row -> row.quantities().getFirst().quantity()).isSortedAccordingTo(java.util.Comparator.reverseOrder());
        assertThat(quantity.ranking().rows()).allSatisfy(row -> assertThat(row.quantities()).extracting(UnitTotal::unit).containsExactly("KG"));
        assertThat(quantity.summary()).isEqualTo(frequency.summary());
        assertThat(quantity.statuses()).isEqualTo(frequency.statuses());
        assertThat(quantity.trend()).isEqualTo(frequency.trend());
        assertThat(quantity.clients()).isEqualTo(frequency.clients());
        assertThat(quantity.orders()).isEqualTo(frequency.orders());
        Analytics metersFrequency = summary(rankedClient, null, null, "PROCESS", "ORDERS", "M");
        assertThat(metersFrequency.ranking().categoryCount()).isOne();
        assertThat(metersFrequency.ranking().rows()).singleElement().satisfies(row -> assertThat(row.key()).isEqualTo(meters.toString()));
        assertThat(metersFrequency.summary()).isEqualTo(frequency.summary());
    }

    @Test void trendFillsGapsAndChoosesItsGroupingUsingActualOrderDates() {
        Analytics wideFilter = summary(null, LocalDate.of(1, 1, 1), LocalDate.of(9999, 12, 31), "PROCESS", "ORDERS", null);
        assertThat(wideFilter.trend().grouping()).isEqualTo("DAY");
        assertThat(wideFilter.trend().points()).hasSize(3);
        UUID trendClient = client("Cliente tendencia diaria");
        order(trendClient, "NEW", "2026-01-01T05:00:00Z");
        order(trendClient, "CANCELLED", "2026-03-03T05:00:00Z");
        Analytics daily = summary(trendClient, null, null, "PROCESS", "ORDERS", null);
        assertThat(daily.trend().grouping()).isEqualTo("DAY");
        assertThat(daily.trend().points()).hasSize(62);
        assertThat(daily.trend().points().get(1).orders()).isZero();
        assertThat(daily.trend().points().get(1).cancelledOrders()).isZero();
        assertThat(daily.trend().points().getLast().cancelledOrders()).isOne();
        order(trendClient, "NEW", "2026-03-04T05:00:00Z");
        Analytics monthly = summary(trendClient, null, null, "PROCESS", "ORDERS", null);
        assertThat(monthly.trend().grouping()).isEqualTo("MONTH");
        assertThat(monthly.trend().points()).extracting(TrendPoint::period).containsExactly("2026-01-01", "2026-02-01", "2026-03-01");
        assertThat(monthly.trend().points().getFirst().label()).contains("ene", "2026");
        assertThat(monthly.trend().points().get(1).orders()).isZero();
        assertThat(monthly.trend().points().getLast().orders()).isOne();
        assertThat(monthly.trend().points().getLast().cancelledOrders()).isOne();

        UUID yearsClient = client("Cliente tendencia anual");
        order(yearsClient, "NEW", "2020-01-01T05:00:00Z");
        order(yearsClient, "NEW", "2024-12-31T05:00:00Z");
        assertThat(summary(yearsClient, null, null, "PROCESS", "ORDERS", null).trend().points()).hasSize(60);
        order(yearsClient, "CANCELLED", "2025-01-01T05:00:00Z");
        Analytics yearly = summary(yearsClient, null, null, "PROCESS", "ORDERS", null);
        assertThat(yearly.trend().grouping()).isEqualTo("YEAR");
        assertThat(yearly.trend().points()).hasSize(6);
        assertThat(yearly.trend().points().get(1).orders()).isZero();
        assertThat(yearly.trend().points().getLast().period()).isEqualTo("2025-01-01");
        assertThat(yearly.trend().points().getLast().cancelledOrders()).isOne();
    }

    @Test void paginationPreservesTotalsAndIncludesEveryOrderWithoutItems() {
        UUID pagedClient = client("Cliente paginado");
        List<String> ids = new ArrayList<>();
        for (int i = 0; i < 61; i++) {
            ids.add(order(pagedClient, "NEW", Instant.parse("2026-09-01T05:00:00Z").plusSeconds(i).toString()).id().toString());
        }
        order(pagedClient, "NEW", "2026-09-01T04:59:59Z");
        LocalDate day = LocalDate.of(2026, 9, 1);
        Analytics firstPage = service.summary(pagedClient, day, day, "PROCESS", "ORDERS", null, 0, 50, fullAccess());
        Analytics secondPage = service.summary(pagedClient, day, day, "PROCESS", "ORDERS", null, 50, 50, fullAccess());
        assertThat(firstPage.summary().registeredOrders()).isEqualTo(61);
        assertThat(firstPage.orders().total()).isEqualTo(61);
        assertThat(firstPage.orders().rows()).extracting(OrderRow::id).containsExactlyElementsOf(ids.reversed().subList(0, 50));
        assertThat(secondPage.orders().total()).isEqualTo(61);
        assertThat(secondPage.orders().offset()).isEqualTo(50);
        assertThat(secondPage.orders().rows()).extracting(OrderRow::id).containsExactlyElementsOf(ids.reversed().subList(50, 61));
        assertThat(secondPage.summary()).isEqualTo(firstPage.summary());
        Analytics beyondLast = service.summary(pagedClient, day, day, "PROCESS", "ORDERS", null, 100, 50, fullAccess());
        assertThat(beyondLast.orders().total()).isEqualTo(61);
        assertThat(beyondLast.orders().rows()).isEmpty();
        assertThat(firstPage.ranking().rows()).isEmpty();
    }

    @Test void clientTopTenIsOrderedByNonCancelledHeadersBeforeLimiting() {
        List<String> tiedClients = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            UUID id = client("Cliente " + String.format("%02d", i));
            tiedClients.add(id.toString());
            order(id, "NEW", "2026-10-01T12:00:00Z");
        }
        UUID leader = client("Cliente líder");
        order(leader, "NEW", "2026-10-01T12:00:00Z");
        order(leader, "NEW", "2026-10-01T13:00:00Z");
        UUID allCancelled = client("Cliente con cancelados");
        for (int i = 0; i < 20; i++) order(allCancelled, "CANCELLED", "2026-10-01T14:00:00Z");
        Analytics result = summary(null, LocalDate.of(2026, 10, 1), LocalDate.of(2026, 10, 1), "PROCESS", "ORDERS", null);
        assertThat(result.clients().total()).isEqualTo(14);
        assertThat(result.clients().rows()).hasSize(10);
        List<String> expected = new ArrayList<>(List.of(leader.toString()));
        expected.addAll(tiedClients.subList(0, 9));
        assertThat(result.clients().rows()).extracting(ClientRow::clientId).containsExactlyElementsOf(expected);
        assertThat(result.summary().registeredOrders()).isEqualTo(34);
        assertThat(result.summary().cancelledOrders()).isEqualTo(20);
    }

    @Test void responseAndReadQueriesContainNoFinancialOrAccountData() throws Exception {
        JdbcTemplate observed = spy(jdbc);
        Analytics result = new ClientAnalyticsService(observed).summary(client, DAY, DAY, "PROCESS", "ORDERS", null, 0, 50, fullAccess());
        String json = new ObjectMapper().writeValueAsString(result);
        assertThat(json).doesNotContain(FINANCIAL_SENTINEL, "987654.321", "billable_quantity", "unit_price", "line_total", "currency", "password", "created_by");
        assertThat(result.canPrint()).isTrue();
        List<String> statements = mockingDetails(observed).getInvocations().stream()
                .filter(invocation -> invocation.getArguments().length > 0 && invocation.getArgument(0) instanceof String)
                .map(invocation -> invocation.getArgument(0, String.class).toLowerCase()).toList();
        assertThat(statements).isNotEmpty();
        assertThat(String.join("\n", statements)).doesNotContain("app_users", "billable_quantity", "unit_price", "line_total", "currency", "production_orders");
        assertThat(statements).noneMatch(sql -> sql.matches("(?s).*\\b(insert|update|delete|truncate|drop|alter)\\b.*"));
    }

    private void seed() {
        client = client("Cliente compartido");
        sameNameClient = client("Cliente compartido");
        cancelledClient = client("Cliente cancelado");
        emptyClient = client("Sin historial");
        fabric = master("fabrics", "TEL-01", "Tela compartida");
        secondFabric = master("fabrics", "TEL-02", "Tela compartida");
        color = master("dye_colors", "COL-01", "Azul");
        process = master("process_types", "PRO-01", "Lavado");
        secondProcess = master("process_types", "PRO-02", "Teñido");
        finish = master("finish_types", "ACA-01", "Suavizado");
        first = order(client, "NEW", "2026-06-01T05:00:00Z");
        line(first, 1, process, fabric, null, "KG", "1.250");
        line(first, 2, process, fabric, null, " kg ", "2.750");
        line(first, 3, secondProcess, secondFabric, null, " m ", "7");
        line(first, 4, process, fabric, finish, "rollo", "2");
        line(first, 5, process, fabric, null, "SERVICIO", "3");
        second = order(sameNameClient, "CONFIRMED", "2026-06-01T17:00:00Z");
        line(second, 1, process, fabric, null, "kg", "6");
        line(second, 2, secondProcess, secondFabric, null, "M", "1");
        withoutItems = order(client, "NEW", "2026-06-01T23:00:00Z");
        cancelled = order(client, "CANCELLED", "2026-06-02T04:59:59.999999Z");
        line(cancelled, 1, process, fabric, null, "KG", "999");
        line(order(cancelledClient, "CANCELLED", "2026-06-01T18:00:00Z"), 1, process, fabric, null, "M", "5000");
        previousDay = order(client, "NEW", "2026-06-01T04:59:59.999999Z");
        line(previousDay, 1, process, fabric, null, "KG", "20");
        nextDay = order(client, "NEW", "2026-06-02T05:00:00Z");
        line(nextDay, 1, process, fabric, null, "KG", "30");
    }

    private Analytics summary(UUID selected, LocalDate from, LocalDate to, String dimension, String metric, String unit) {
        return service.summary(selected, from, to, dimension, metric, unit, 0, 50, fullAccess());
    }

    private UUID client(String name) {
        return row("clients", "document_number", UUID.randomUUID().toString().substring(0, 20), "name", name,
                "created_at", time("2026-01-01T00:00:00Z"), "updated_at", time("2026-01-01T00:00:00Z"));
    }

    private UUID master(String table, String code, String name) {
        return row(table, "code", code, "name", name, "created_at", time("2026-01-01T00:00:00Z"), "updated_at", time("2026-01-01T00:00:00Z"));
    }

    private FixtureOrder order(UUID owner, String status, String createdAt) {
        int number = ++documentNumber;
        UUID quote = row("quotations", "quote_number", "COT-TEST-" + number, "client_id", owner, "status", "APPROVED",
                "total", new BigDecimal(FINANCIAL_SENTINEL), "created_by", "analytics@example.test",
                "created_at", time(createdAt), "updated_at", time(createdAt));
        UUID id = row("sales_orders", "order_number", "PED-TEST-" + number, "quotation_id", quote, "client_id", owner,
                "status", status, "requested_date", LocalDate.of(2035, 1, 1), "total", new BigDecimal(FINANCIAL_SENTINEL),
                "created_by", "analytics@example.test", "created_at", time(createdAt), "updated_at", time(createdAt));
        return new FixtureOrder(id, quote);
    }

    private void line(FixtureOrder order, int number, UUID processId, UUID fabricId, UUID finishId, String unit, String requested) {
        BigDecimal quantity = new BigDecimal(requested);
        UUID source = row("quotation_items", "quotation_id", order.quotationId(), "line_no", number, "fabric_id", fabricId,
                "color_id", color, "process_id", processId, "finish_id", finishId, "quantity", quantity,
                "billable_quantity", new BigDecimal("987654.321"), "unit", unit, "unit_price", new BigDecimal("123.45"),
                "line_subtotal", new BigDecimal(FINANCIAL_SENTINEL), "line_total", new BigDecimal(FINANCIAL_SENTINEL));
        row("sales_order_items", "sales_order_id", order.id(), "quotation_item_id", source, "line_no", number,
                "fabric_id", fabricId, "color_id", color, "process_id", processId, "finish_id", finishId, "quantity", quantity,
                "billable_quantity", new BigDecimal("987654.321"), "unit", unit, "unit_price", new BigDecimal("123.45"),
                "line_total", new BigDecimal(FINANCIAL_SENTINEL));
    }

    private static UUID row(String table, Object... fields) {
        Map<String, Object> values = new LinkedHashMap<>();
        for (int i = 0; i < fields.length; i += 2) values.put((String) fields[i], fields[i + 1]);
        return jdbc.queryForObject("insert into " + table + " (" + String.join(",", values.keySet()) + ") values ("
                + String.join(",", java.util.Collections.nCopies(values.size(), "?")) + ") returning id", UUID.class, values.values().toArray());
    }

    private static void assertQuantity(List<UnitTotal> totals, String unit, String expected) {
        assertThat(totals).filteredOn(total -> total.unit().equals(unit)).singleElement()
                .satisfies(total -> assertThat(total.quantity()).isEqualByComparingTo(expected));
    }
    private static RankingRow rankingRow(Analytics result, UUID id) {
        return result.ranking().rows().stream().filter(row -> row.key().equals(id.toString())).findFirst().orElseThrow();
    }
    private static OrderRow orderRow(Analytics result, UUID id) {
        return result.orders().rows().stream().filter(row -> row.id().equals(id.toString())).findFirst().orElseThrow();
    }
    private static Timestamp time(String iso) { return Timestamp.from(Instant.parse(iso)); }
    private static Authentication fullAccess() {
        return UsernamePasswordAuthenticationToken.authenticated("viewer", "", Arrays.stream(new String[]{"ROLE_ADMIN", "REPORTS_EXPORT"})
                .map(SimpleGrantedAuthority::new).toList());
    }
    private record FixtureOrder(UUID id, UUID quotationId) {}
}

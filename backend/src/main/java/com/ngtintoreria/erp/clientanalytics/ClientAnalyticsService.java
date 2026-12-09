package com.ngtintoreria.erp.clientanalytics;

import com.ngtintoreria.erp.security.ReportAccessPolicy;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.UUID;

import static com.ngtintoreria.erp.clientanalytics.ClientAnalyticsDtos.*;

/** Estadísticas de demanda a partir de los pedidos y sus partidas. */
@Service
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class ClientAnalyticsService {
    static final ZoneId TIME_ZONE = ZoneId.of("America/Lima");
    private static final Locale SPANISH = Locale.forLanguageTag("es-PE");
    private static final int TOP_LIMIT = 10;
    private static final Set<String> UNITS = Set.of("KG", "M", "ROLLO", "SERVICIO");
    private static final String NORMALIZED_UNIT = "upper(btrim(i.unit))";
    private final JdbcTemplate jdbc;

    public ClientAnalyticsService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<ClientOption> clients() {
        return jdbc.query("""
                select c.id,c.name from clients c
                 where exists (select 1 from sales_orders o where o.client_id=c.id)
                 order by lower(c.name),c.id
                """, (rs, row) -> new ClientOption(rs.getString("id"), rs.getString("name")));
    }

    public Analytics summary(UUID clientId, LocalDate from, LocalDate to, String dimension, String metric,
                             String unit, int offset, int limit, Authentication authentication) {
        validateDatesAndPage(from, to, offset, limit);
        Dimension selectedDimension = dimension(dimension);
        Metric selectedMetric = metric(metric);
        String selectedUnit = unit == null || unit.isBlank() ? null : unit.strip().toUpperCase(Locale.ROOT);
        if (selectedUnit != null && !UNITS.contains(selectedUnit)) {
            throw new IllegalArgumentException("La unidad debe ser KG, M, ROLLO o SERVICIO");
        }
        if (selectedMetric == Metric.QUANTITY && selectedUnit == null) {
            throw new IllegalArgumentException("Seleccione una unidad para ordenar por cantidad solicitada");
        }
        ClientOption selectedClient = clientId == null ? null : selectedClient(clientId);
        Scope scope = scope(clientId, from, to);
        HeaderCounts headers = jdbc.queryForObject("""
                select count(*) registered_orders,
                       count(*) filter (where o.status<>'CANCELLED') non_cancelled_orders,
                       count(*) filter (where o.status='CANCELLED') cancelled_orders,
                       count(distinct o.client_id) client_count,
                       min(o.created_at) first_order_at,max(o.created_at) last_order_at
                  from sales_orders o
                """ + scope.where(), (rs, row) -> new HeaderCounts(rs.getLong("registered_orders"),
                rs.getLong("non_cancelled_orders"), rs.getLong("cancelled_orders"), rs.getLong("client_count"),
                localDate(rs.getTimestamp("first_order_at")), localDate(rs.getTimestamp("last_order_at"))), scope.args());
        List<UnitTotal> quantities = jdbc.query("select " + NORMALIZED_UNIT + " unit,sum(i.quantity) quantity "
                + "from sales_orders o join sales_order_items i on i.sales_order_id=o.id" + scope.where()
                + " and o.status<>'CANCELLED' group by " + NORMALIZED_UNIT + " order by unit",
                (rs, row) -> unitTotal(rs), scope.args());
        Summary summary = new Summary(headers.registered(), headers.nonCancelled(), headers.cancelled(), headers.clients(), quantities);
        List<StatusCount> statuses = jdbc.query("select o.status,count(*) orders from sales_orders o" + scope.where()
                + " group by o.status order by orders desc,o.status", (rs, row) -> new StatusCount(rs.getString("status"),
                statusLabel(rs.getString("status")), rs.getLong("orders")), scope.args());
        return new Analytics(new Filters(clientId == null ? null : clientId.toString(), dateString(from), dateString(to),
                selectedDimension.name(), selectedMetric.name(), selectedUnit), selectedClient, summary, statuses,
                trend(scope, headers), ranking(scope, selectedDimension, selectedMetric, selectedUnit),
                clientRanking(scope, headers.clients()), orders(scope, headers.registered(), offset, limit),
                OffsetDateTime.now(TIME_ZONE).toString(), TIME_ZONE.getId(), canPrint(authentication));
    }

    private ClientOption selectedClient(UUID id) {
        List<ClientOption> options = jdbc.query("""
                select c.id,c.name from clients c where c.id=?
                 and exists (select 1 from sales_orders o where o.client_id=c.id)
                """, (rs, row) -> new ClientOption(rs.getString("id"), rs.getString("name")), id);
        if (options.isEmpty()) throw new NoSuchElementException("Cliente sin pedidos registrados");
        return options.getFirst();
    }

    private Trend trend(Scope scope, HeaderCounts headers) {
        if (headers.firstDate() == null) return new Trend("DAY", List.of());
        Grouping grouping = ChronoUnit.DAYS.between(headers.firstDate(), headers.lastDate()) + 1 <= 62 ? Grouping.DAY
                : ChronoUnit.MONTHS.between(YearMonth.from(headers.firstDate()), YearMonth.from(headers.lastDate())) + 1 <= 60
                ? Grouping.MONTH : Grouping.YEAR;
        String periodExpression = "date_trunc('" + grouping.name().toLowerCase(Locale.ROOT)
                + "',o.created_at at time zone 'America/Lima')::date";
        Map<LocalDate, TrendPoint> found = new LinkedHashMap<>();
        jdbc.query("select " + periodExpression + " period,"
                + "count(*) filter (where o.status<>'CANCELLED') orders,"
                + "count(*) filter (where o.status='CANCELLED') cancelled_orders from sales_orders o"
                + scope.where() + " group by 1 order by 1", rs -> {
            LocalDate period = rs.getObject("period", LocalDate.class);
            found.put(period, new TrendPoint(period.toString(), grouping.label(period),
                    rs.getLong("orders"), rs.getLong("cancelled_orders")));
        }, scope.args());
        List<TrendPoint> points = new ArrayList<>();
        LocalDate last = grouping.start(headers.lastDate());
        for (LocalDate period = grouping.start(headers.firstDate()); !period.isAfter(last); period = grouping.next(period)) {
            points.add(found.getOrDefault(period, new TrendPoint(period.toString(), grouping.label(period), 0, 0)));
        }
        return new Trend(grouping.name(), List.copyOf(points));
    }

    private Ranking ranking(Scope scope, Dimension dimension, Metric metric, String unit) {
        String sort = (metric == Metric.QUANTITY ? "t.rank_quantity desc," : "")
                + "t.order_count desc,lower(t.category_name),t.category_key";
        List<Object> args = new ArrayList<>(scope.parameters());
        if (unit != null) args.add(unit);
        // La métrica se ordena sobre todas las categorías antes del límite.
        String sql = """
                with demand as (
                    select i.sales_order_id,i.quantity,upper(btrim(i.unit)) unit,
                           coalesce(category.id::text,'NO_FINISH') category_key,
                           case when category.id is null then 'Sin acabado registrado'
                                else category.code || ' · ' || category.name end category_name
                      from sales_orders o join sales_order_items i on i.sales_order_id=o.id
                      left join %s category on category.id=i.%s
                    %s and o.status<>'CANCELLED' %s
                ), categories as (
                    select category_key,category_name,count(distinct sales_order_id) order_count,
                           count(*) line_count,%s rank_quantity
                      from demand group by category_key,category_name
                ), top_categories as (
                    select t.*,count(*) over() category_count from categories t
                     order by %s limit 10
                ), volumes as (
                    select d.category_key,d.unit,sum(d.quantity) quantity
                      from demand d join top_categories t on t.category_key=d.category_key
                     group by d.category_key,d.unit
                )
                select t.category_key,t.category_name,t.order_count,t.line_count,t.category_count,v.unit,v.quantity
                  from top_categories t join volumes v on v.category_key=t.category_key
                 order by %s,v.unit
                """.formatted(dimension.table, dimension.column, scope.where(),
                unit == null ? "" : "and upper(btrim(i.unit))=?", metric == Metric.QUANTITY ? "sum(quantity)" : "0::numeric", sort, sort);
        Map<String, RankingRow> rows = new LinkedHashMap<>();
        long[] categoryCount = {0};
        jdbc.query(sql, rs -> {
            String key = rs.getString("category_key");
            RankingRow row = rows.get(key);
            if (row == null) {
                row = new RankingRow(key, rs.getString("category_name"), rs.getLong("order_count"),
                        rs.getLong("line_count"), new ArrayList<>());
                rows.put(key, row);
            }
            row.quantities().add(unitTotal(rs));
            categoryCount[0] = rs.getLong("category_count");
        }, args.toArray());
        return new Ranking(dimension.name(), metric.name(), unit, categoryCount[0], TOP_LIMIT,
                rows.values().stream().map(row -> new RankingRow(row.key(), row.name(), row.orderCount(), row.lineCount(),
                        List.copyOf(row.quantities()))).toList());
    }

    private ClientRanking clientRanking(Scope scope, long total) {
        String sql = """
                with matching_orders as (
                    select o.id,o.client_id,o.status,o.created_at from sales_orders o %s
                ), counts as (
                    select client_id,count(*) registered_orders,
                           count(*) filter (where status<>'CANCELLED') non_cancelled_orders,
                           count(*) filter (where status='CANCELLED') cancelled_orders,max(created_at) last_order_at
                      from matching_orders group by client_id
                ), top_clients as (
                    select counts.*,c.name client_name from counts join clients c on c.id=counts.client_id
                     order by non_cancelled_orders desc,registered_orders desc,lower(c.name),c.id limit 10
                ), volumes as (
                    select o.client_id,upper(btrim(i.unit)) unit,sum(i.quantity) quantity
                      from matching_orders o join top_clients t on t.client_id=o.client_id
                      join sales_order_items i on i.sales_order_id=o.id
                     where o.status<>'CANCELLED' group by o.client_id,upper(btrim(i.unit))
                )
                select t.*,v.unit,v.quantity from top_clients t left join volumes v on v.client_id=t.client_id
                 order by t.non_cancelled_orders desc,t.registered_orders desc,lower(t.client_name),t.client_id,v.unit
                """.formatted(scope.where());
        Map<String, ClientRow> rows = new LinkedHashMap<>();
        jdbc.query(sql, rs -> {
            String id = rs.getString("client_id");
            ClientRow row = rows.get(id);
            if (row == null) {
                row = new ClientRow(id, rs.getString("client_name"), rs.getLong("registered_orders"),
                        rs.getLong("non_cancelled_orders"), rs.getLong("cancelled_orders"),
                        instant(rs.getTimestamp("last_order_at")), new ArrayList<>());
                rows.put(id, row);
            }
            if (rs.getString("unit") != null) row.quantities().add(unitTotal(rs));
        }, scope.args());
        return new ClientRanking(total, TOP_LIMIT, rows.values().stream().map(row -> new ClientRow(row.clientId(),
                row.clientName(), row.registeredOrders(), row.nonCancelledOrders(), row.cancelledOrders(), row.lastOrderAt(),
                List.copyOf(row.quantities()))).toList());
    }

    private OrderPage orders(Scope scope, long total, int offset, int limit) {
        String sql = """
                with page as (
                    select o.id,o.order_number,q.quote_number,o.client_id,c.name client_name,o.status,o.created_at
                      from sales_orders o join clients c on c.id=o.client_id join quotations q on q.id=o.quotation_id
                    %s order by o.created_at desc,o.id desc limit ? offset ?
                ), volumes as (
                    select i.sales_order_id,upper(btrim(i.unit)) unit,sum(i.quantity) quantity
                      from sales_order_items i join page p on p.id=i.sales_order_id
                     group by i.sales_order_id,upper(btrim(i.unit))
                )
                select p.*,v.unit,v.quantity from page p left join volumes v on v.sales_order_id=p.id
                 order by p.created_at desc,p.id desc,v.unit
                """.formatted(scope.where());
        List<Object> args = new ArrayList<>(scope.parameters());
        args.add(limit);
        args.add(offset);
        Map<String, OrderRow> rows = new LinkedHashMap<>();
        jdbc.query(sql, rs -> {
            String id = rs.getString("id");
            OrderRow row = rows.get(id);
            if (row == null) {
                row = new OrderRow(id, rs.getString("order_number"), rs.getString("quote_number"), rs.getString("client_id"),
                        rs.getString("client_name"), rs.getString("status"), instant(rs.getTimestamp("created_at")), new ArrayList<>());
                rows.put(id, row);
            }
            // El detalle conserva la cantidad original, también en pedidos cancelados.
            if (rs.getString("unit") != null) row.quantities().add(unitTotal(rs));
        }, args.toArray());
        return new OrderPage(total, offset, limit, rows.values().stream().map(row -> new OrderRow(row.id(), row.orderNumber(),
                row.quoteNumber(), row.clientId(), row.clientName(), row.status(), row.createdAt(), List.copyOf(row.quantities()))).toList());
    }

    private static Scope scope(UUID clientId, LocalDate from, LocalDate to) {
        StringBuilder where = new StringBuilder(" where 1=1");
        List<Object> args = new ArrayList<>();
        if (clientId != null) {
            where.append(" and o.client_id=?");
            args.add(clientId);
        }
        if (from != null) {
            where.append(" and o.created_at>=?");
            args.add(Timestamp.from(from.atStartOfDay(TIME_ZONE).toInstant()));
        }
        if (to != null) {
            where.append(" and o.created_at<?");
            args.add(Timestamp.from(to.plusDays(1).atStartOfDay(TIME_ZONE).toInstant()));
        }
        return new Scope(where.toString(), List.copyOf(args));
    }

    private static void validateDatesAndPage(LocalDate from, LocalDate to, int offset, int limit) {
        if (offset < 0) throw new IllegalArgumentException("El desplazamiento no puede ser negativo");
        if (limit < 1 || limit > 100) throw new IllegalArgumentException("El límite debe estar entre 1 y 100");
        if (from != null && to != null && from.isAfter(to)) {
            throw new IllegalArgumentException("La fecha inicial no puede ser posterior a la fecha final");
        }
        if (from != null && (from.getYear() < 1 || from.getYear() > 9999)
                || to != null && (to.getYear() < 1 || to.getYear() > 9999)) {
            throw new IllegalArgumentException("Las fechas deben estar entre los años 0001 y 9999");
        }
    }

    static boolean canPrint(Authentication authentication) {
        return authentication != null && authentication.getAuthorities() != null
                && authentication.getAuthorities().stream().anyMatch(a -> "REPORTS_EXPORT".equals(a.getAuthority()))
                && ReportAccessPolicy.canReadFinancial(authentication);
    }

    private static Dimension dimension(String value) {
        try { return Dimension.valueOf(value == null ? "PROCESS" : value.strip().toUpperCase(Locale.ROOT)); }
        catch (IllegalArgumentException ex) { throw new IllegalArgumentException("La dimensión debe ser FABRIC, PROCESS, COLOR o FINISH"); }
    }

    private static Metric metric(String value) {
        try { return Metric.valueOf(value == null ? "ORDERS" : value.strip().toUpperCase(Locale.ROOT)); }
        catch (IllegalArgumentException ex) { throw new IllegalArgumentException("La métrica debe ser ORDERS o QUANTITY"); }
    }

    private static String statusLabel(String status) {
        return switch (status) {
            case "NEW" -> "Nuevo";
            case "CONFIRMED" -> "Confirmado";
            case "ON_HOLD" -> "En espera";
            case "READY_FOR_RECEPTION" -> "Listo para recepción";
            case "PARTIALLY_RECEIVED" -> "Recibido parcialmente";
            case "RECEIVED" -> "Recibido";
            case "PARTIALLY_DISPATCHED" -> "Despachado parcialmente";
            case "DISPATCHED" -> "Despachado";
            case "DELIVERED" -> "Entregado";
            case "CANCELLED" -> "Cancelado";
            default -> status;
        };
    }

    private static UnitTotal unitTotal(ResultSet rs) throws SQLException {
        return new UnitTotal(rs.getString("unit"), rs.getBigDecimal("quantity"));
    }
    private static String instant(Timestamp value) { return value == null ? null : value.toInstant().toString(); }
    private static LocalDate localDate(Timestamp value) { return value == null ? null : value.toInstant().atZone(TIME_ZONE).toLocalDate(); }
    private static String dateString(LocalDate value) { return value == null ? null : value.toString(); }

    private record Scope(String where, List<Object> parameters) {
        Object[] args() { return parameters.toArray(); }
    }
    private record HeaderCounts(long registered, long nonCancelled, long cancelled, long clients, LocalDate firstDate, LocalDate lastDate) {}
    private enum Metric { ORDERS, QUANTITY }
    private enum Dimension {
        FABRIC("fabrics", "fabric_id"), PROCESS("process_types", "process_id"), COLOR("dye_colors", "color_id"), FINISH("finish_types", "finish_id");
        final String table;
        final String column;
        Dimension(String table, String column) { this.table = table; this.column = column; }
    }
    private enum Grouping {
        DAY, MONTH, YEAR;
        LocalDate start(LocalDate date) {
            return switch (this) { case DAY -> date; case MONTH -> date.withDayOfMonth(1); case YEAR -> date.withDayOfYear(1); };
        }
        LocalDate next(LocalDate date) {
            return switch (this) { case DAY -> date.plusDays(1); case MONTH -> date.plusMonths(1); case YEAR -> date.plusYears(1); };
        }
        String label(LocalDate date) {
            String pattern = switch (this) { case DAY -> "d MMM uuuu"; case MONTH -> "MMM uuuu"; case YEAR -> "uuuu"; };
            return date.format(DateTimeFormatter.ofPattern(pattern, SPANISH));
        }
    }
}

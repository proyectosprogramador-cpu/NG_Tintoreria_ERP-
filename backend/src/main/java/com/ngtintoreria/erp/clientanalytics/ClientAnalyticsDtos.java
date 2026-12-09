package com.ngtintoreria.erp.clientanalytics;

import java.math.BigDecimal;
import java.util.List;

public final class ClientAnalyticsDtos {
    private ClientAnalyticsDtos() {}

    public record ClientOption(String id, String name) {}
    public record UnitTotal(String unit, BigDecimal quantity) {}
    public record Filters(String clientId, String from, String to, String dimension, String metric, String unit) {}
    public record Summary(long registeredOrders, long nonCancelledOrders, long cancelledOrders,
                          long clientCount, List<UnitTotal> quantities) {}
    public record StatusCount(String status, String label, long orders) {}
    public record TrendPoint(String period, String label, long orders, long cancelledOrders) {}
    public record Trend(String grouping, List<TrendPoint> points) {}
    public record RankingRow(String key, String name, long orderCount, long lineCount, List<UnitTotal> quantities) {}
    public record Ranking(String dimension, String metric, String unit, long categoryCount, int limit,
                          List<RankingRow> rows) {}
    public record ClientRow(String clientId, String clientName, long registeredOrders, long nonCancelledOrders,
                            long cancelledOrders, String lastOrderAt, List<UnitTotal> quantities) {}
    public record ClientRanking(long total, int limit, List<ClientRow> rows) {}
    public record OrderRow(String id, String orderNumber, String quoteNumber, String clientId, String clientName,
                           String status, String createdAt, List<UnitTotal> quantities) {}
    public record OrderPage(long total, int offset, int limit, List<OrderRow> rows) {}
    public record Analytics(Filters filters, ClientOption selectedClient, Summary summary, List<StatusCount> statuses,
                            Trend trend, Ranking ranking, ClientRanking clients, OrderPage orders,
                            String generatedAt, String timeZone, boolean canPrint) {}
}

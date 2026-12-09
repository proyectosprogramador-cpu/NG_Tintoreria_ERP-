package com.ngtintoreria.erp.traceability;

import java.math.BigDecimal;
import java.util.List;

/** Vista de consulta sin datos financieros. */
public final class TraceabilityDtos {
    private TraceabilityDtos() {}

    public record ClientOption(String id, String name) {}
    public record OrderSummary(String id, String orderNumber, String clientId, String clientName,
                               String quoteNumber, String status, String createdAt,
                               String createdBy, String requestedDate) {}
    public record OrderPage(List<OrderSummary> orders, long total, int offset, int limit) {}
    public record OrderItem(int lineNo, String fabric, String color, String process,
                            BigDecimal quantity, String unit) {}
    public record Fact(String label, String value) {}
    public record TraceTable(String title, List<String> columns, List<List<String>> rows) {}
    public record TraceRecord(String id, String reference, String status, String createdAt,
                              String actor, List<Fact> facts, List<TraceTable> tables) {}
    public record Stage(String key, String title, String visibility, List<TraceRecord> records,
                        String emptyMessage) {}
    public record TraceEvent(String id, String stage, String reference, String occurredAt,
                             String actor, String action, String detail) {}
    public record OrderTrace(OrderSummary order, List<OrderItem> items, List<Stage> stages,
                             List<TraceEvent> timeline, String generatedAt, String timeZone,
                             boolean canPrint) {}
}

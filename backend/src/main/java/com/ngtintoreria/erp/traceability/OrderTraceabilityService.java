package com.ngtintoreria.erp.traceability;

import com.ngtintoreria.erp.security.ReportAccessPolicy;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.ngtintoreria.erp.traceability.TraceabilityDtos.*;
import static com.ngtintoreria.erp.traceability.TraceLabels.*;

/** Consulta el recorrido del pedido sin modificar sus registros ni incluir importes. */
@Service
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class OrderTraceabilityService {
    static final ZoneId TIME_ZONE = ZoneId.of("America/Lima");
    private static final Duration MILESTONE_EVENT_WINDOW = Duration.ofSeconds(2);
    private static final Pattern DOCUMENT_NUMBER = Pattern.compile("(?i)(?:(PED|COT)[-\\s]*)?(\\d+)");
    private static final String SUMMARY_FROM = """
            from sales_orders o join clients c on c.id=o.client_id
            join quotations q on q.id=o.quotation_id
            """;
    private static final String SUMMARY_COLUMNS = """
            select o.id,o.order_number,o.client_id,c.name client_name,q.quote_number,
                   o.status,o.created_at,o.created_by,o.requested_date
            """;
    private final JdbcTemplate jdbc;

    public OrderTraceabilityService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<ClientOption> clients() {
        return jdbc.query("""
                select c.id,c.name from clients c
                 where exists (select 1 from sales_orders o where o.client_id=c.id)
                 order by lower(c.name),c.id
                """, (rs, row) -> new ClientOption(rs.getString("id"), rs.getString("name")));
    }

    public OrderPage orders(String q, UUID clientId, LocalDate from, LocalDate to, int offset, int limit) {
        if (offset < 0) throw new IllegalArgumentException("El desplazamiento no puede ser negativo");
        if (limit < 1 || limit > 100) throw new IllegalArgumentException("El límite debe estar entre 1 y 100");
        if (from != null && to != null && from.isAfter(to)) {
            throw new IllegalArgumentException("La fecha inicial no puede ser posterior a la fecha final");
        }
        String query = q == null ? "" : q.strip();
        if (query.length() > 100) throw new IllegalArgumentException("La búsqueda admite hasta 100 caracteres");
        StringBuilder where = new StringBuilder(" where 1=1");
        List<Object> args = new ArrayList<>();
        if (!query.isEmpty()) {
            String pattern = "%" + query.replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
            where.append(" and (o.order_number ilike ? escape '!' or q.quote_number ilike ? escape '!'");
            args.add(pattern);
            args.add(pattern);
            Matcher number = DOCUMENT_NUMBER.matcher(query);
            if (number.matches()) {
                String digits = number.group(2).replaceFirst("^0+(?!$)", "");
                String prefix = number.group(1);
                if (prefix == null || "PED".equalsIgnoreCase(prefix)) {
                    where.append(" or coalesce(nullif(ltrim(split_part(o.order_number,'-',2),'0'),''),'0')=?");
                    args.add(digits);
                }
                if (prefix == null || "COT".equalsIgnoreCase(prefix)) {
                    where.append(" or coalesce(nullif(ltrim(split_part(q.quote_number,'-',2),'0'),''),'0')=?");
                    args.add(digits);
                }
            }
            where.append(")");
        }
        if (clientId != null) {
            where.append(" and o.client_id=?");
            args.add(clientId);
        }
        // El límite exclusivo del día siguiente incluye el día final completo en Lima.
        if (from != null) {
            where.append(" and o.created_at>=?");
            args.add(Timestamp.from(from.atStartOfDay(TIME_ZONE).toInstant()));
        }
        if (to != null) {
            where.append(" and o.created_at<?");
            args.add(Timestamp.from(to.plusDays(1).atStartOfDay(TIME_ZONE).toInstant()));
        }
        Long total = jdbc.queryForObject("select count(*) " + SUMMARY_FROM + where, Long.class, args.toArray());
        args.add(limit);
        args.add(offset);
        List<Map<String, Object>> rows = query(SUMMARY_COLUMNS + SUMMARY_FROM + where
                + " order by o.created_at desc,o.id desc limit ? offset ?", args.toArray());
        TraceContext context = new TraceContext(null);
        List<OrderSummary> summaries = rows.stream().map(row -> summary(row, context)).toList();
        context.resolveActors();
        return new OrderPage(summaries.stream().map(context::resolvedSummary).toList(),
                total == null ? 0 : total, offset, limit);
    }

    public OrderTrace detail(UUID id, Authentication authentication) {
        TraceContext context = new TraceContext(authentication);
        List<Map<String, Object>> headers = query(SUMMARY_COLUMNS + SUMMARY_FROM + " where o.id=?", id);
        if (headers.isEmpty()) throw new NoSuchElementException("Pedido no encontrado");
        OrderSummary order = summary(headers.getFirst(), context);
        List<OrderItem> items = query("""
                select i.line_no,f.name fabric,dc.name color,pt.name process,i.quantity,i.unit
                  from sales_order_items i join fabrics f on f.id=i.fabric_id
                  join dye_colors dc on dc.id=i.color_id join process_types pt on pt.id=i.process_id
                 where i.sales_order_id=? order by i.line_no,i.id
                """, id).stream().map(row -> new OrderItem(((Number) row.get("line_no")).intValue(),
                s(row, "fabric"), s(row, "color"), s(row, "process"), (BigDecimal) row.get("quantity"), s(row, "unit"))).toList();

        List<Stage> stages = List.of(
                context.stage("quotation", "Cotización", "QUOTES_READ", "Sin cotización registrada", () -> quotation(id, context)),
                context.stage("order", "Pedido", "ORDERS_READ", "Sin pedido registrado", () -> order(id, context)),
                context.stage("reception", "Recepción de tela", "RECEPTIONS_READ", "Sin recepciones registradas", () -> reception(id, context)),
                context.stage("laboratory", "Laboratorio y recetas", "LAB_REQUESTS_READ", "Sin solicitudes de laboratorio registradas", () -> laboratory(id, context)),
                context.stage("production", "Producción", "PRODUCTION_ORDERS_READ", "Sin órdenes de producción registradas", () -> production(id, context)),
                context.stage("quality", "Control de calidad", "QUALITY_READ", "Sin inspecciones de calidad registradas", () -> quality(id, context)),
                context.stage("dispatch", "Despachos y entregas", "DISPATCH_READ", "Sin despachos registrados", () -> dispatch(id, context)),
                context.stage("returns", "Devoluciones y reprocesos", "RETURNS_READ", "Sin devoluciones registradas", () -> returns(id, context))
        );
        context.resolveActors();
        List<TraceEvent> timeline = context.events.stream().map(context::resolvedEvent)
                .sorted(Comparator.comparing((TraceEvent e) -> e.occurredAt() == null ? null : Instant.parse(e.occurredAt()),
                                Comparator.nullsLast(Comparator.naturalOrder()))
                        .thenComparing(TraceEvent::id)).toList();
        boolean canPrint = context.permissions.contains("REPORTS_EXPORT") && ReportAccessPolicy.canReadFinancial(authentication);
        return new OrderTrace(context.resolvedSummary(order), items,
                stages.stream().map(context::resolvedStage).toList(), timeline,
                OffsetDateTime.now(TIME_ZONE).toString(), TIME_ZONE.getId(), canPrint);
    }

    private List<TraceRecord> quotation(UUID id, TraceContext c) {
        List<Map<String, Object>> rows = query("""
                select q.id,q.quote_number,q.status,q.valid_until,q.requested_date,q.notes,q.version_no,
                       q.created_by,q.created_at,q.sent_at,q.approved_at
                  from quotations q join sales_orders o on o.quotation_id=q.id where o.id=?
                """, id);
        Map<String, List<Map<String, Object>>> items = grouped(query("""
                select i.quotation_id parent_id,i.line_no,f.name fabric,dc.name color,pt.name process,
                       ft.name finish,i.description,i.quantity,i.unit
                  from quotation_items i join sales_orders o on o.quotation_id=i.quotation_id
                  join fabrics f on f.id=i.fabric_id join dye_colors dc on dc.id=i.color_id
                  join process_types pt on pt.id=i.process_id left join finish_types ft on ft.id=i.finish_id
                 where o.id=? order by i.line_no,i.id
                """, id));
        Map<String, List<Map<String, Object>>> deliveries = grouped(query("""
                select d.id,d.quotation_id parent_id,d.channel,d.destination,d.detail,d.sent_by,d.created_at
                  from quotation_deliveries d join sales_orders o on o.quotation_id=d.quotation_id
                 where o.id=? order by d.created_at,d.id
                """, id));
        Map<String, List<Map<String, Object>>> events = grouped(query("""
                select e.id,e.quotation_id parent_id,q.quote_number reference,e.from_status,e.to_status,
                       e.comment,e.actor,e.created_at
                  from quotation_events e join quotations q on q.id=e.quotation_id
                  join sales_orders o on o.quotation_id=q.id where o.id=? order by e.created_at,e.id
                """, id));
        List<TraceRecord> records = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            String key = s(row, "id"), reference = s(row, "quote_number");
            c.domainEvents("quotation", at(events, key));
            c.creation("quotation", row, reference, at(events, key), "Cotización creada");
            c.milestone("quotation", row, reference, "sent_at", null, "Cotización enviada", at(events, key), "SENT");
            c.milestone("quotation", row, reference, "approved_at", null, "Cotización aprobada", at(events, key), "APPROVED");
            for (Map<String, Object> delivery : at(deliveries, key)) {
                c.event(s(delivery, "id"), "quotation", reference, s(delivery, "created_at"),
                        s(delivery, "sent_by"), "Envío de cotización: " + label(s(delivery, "channel")), s(delivery, "detail"));
            }
            records.add(c.record(row, reference, facts("Versión", s(row, "version_no"),
                    "Vigencia hasta", s(row, "valid_until"), "Fecha solicitada", s(row, "requested_date"),
                    "Notas", s(row, "notes")), tables(
                    c.table("Partidas cotizadas", at(items, key), "Partida", "line_no", "Tela", "fabric", "Color", "color",
                            "Proceso", "process", "Acabado", "finish", "Descripción", "description", "Cantidad", "quantity", "Unidad", "unit"),
                    c.table("Envíos", at(deliveries, key), "Fecha", "created_at", "Canal", "#channel", "Destino", "destination",
                            "Responsable", "@sent_by", "Detalle", "detail"))));
        }
        return records;
    }

    private List<TraceRecord> order(UUID id, TraceContext c) {
        Map<String, Object> row = query("""
                select id,order_number,status,priority,requested_date,commercial_notes,created_by,created_at,confirmed_at
                  from sales_orders where id=?
                """, id).getFirst();
        // Los eventos copiados conservan el permiso del módulo que los originó.
        List<Map<String, Object>> events = query("""
                select id,from_status,to_status,comment,actor,created_at from sales_order_events
                 where sales_order_id=?
                   and (? or to_status not in ('PARTIALLY_RECEIVED','RECEIVED'))
                   and (? or to_status not in ('PARTIALLY_DISPATCHED','DISPATCHED','DELIVERED'))
                 order by created_at,id
                """, id, c.has("RECEPTIONS_READ"), c.has("DISPATCH_READ"));
        String reference = s(row, "order_number");
        events.forEach(e -> e.put("reference", reference));
        c.domainEvents("order", events);
        c.creation("order", row, reference, events, "Pedido creado");
        c.milestone("order", row, reference, "confirmed_at", null, "Pedido confirmado", events, "CONFIRMED");
        return List.of(c.record(row, reference, facts("Prioridad", label(s(row, "priority")),
                "Fecha solicitada", s(row, "requested_date"), "Notas comerciales", s(row, "commercial_notes")), List.of()));
    }

    private List<TraceRecord> reception(UUID id, TraceContext c) {
        List<Map<String, Object>> rows = query("""
                select id,reception_number,status,received_date,client_guide_number,vehicle_plate,delivered_by,
                       received_by,warehouse_location,notes,roll_count,total_declared_kg,total_gross_kg,total_tare_kg,
                       total_net_kg,total_meters,created_by,created_at,released_at
                  from fabric_receptions where sales_order_id=? order by created_at,id
                """, id);
        Map<String, List<Map<String, Object>>> rolls = grouped(query("""
                select r.reception_id parent_id,r.id,r.line_no,i.line_no order_line,r.roll_code,r.client_roll_code,
                       f.name fabric,r.ownership,r.declared_kg,r.gross_kg,r.tare_kg,r.net_kg,r.meters,r.width_cm,r.gsm,
                       r.inspection_status,r.defect_description,r.observations
                  from reception_rolls r join fabric_receptions h on h.id=r.reception_id
                  join sales_order_items i on i.id=r.sales_order_item_id join fabrics f on f.id=r.fabric_id
                 where h.sales_order_id=? order by r.line_no,r.id
                """, id));
        Map<String, List<Map<String, Object>>> attachments = grouped(query("""
                select a.id,a.reception_id parent_id,a.original_name,a.uploaded_by,a.created_at
                  from reception_attachments a join fabric_receptions h on h.id=a.reception_id
                 where h.sales_order_id=? order by a.created_at,a.id
                """, id));
        Map<String, List<Map<String, Object>>> events = grouped(query("""
                select e.id,e.reception_id parent_id,r.reception_number reference,e.from_status,e.to_status,
                       e.comment,e.actor,e.created_at from reception_events e
                  join fabric_receptions r on r.id=e.reception_id where r.sales_order_id=? order by e.created_at,e.id
                """, id));
        List<TraceRecord> records = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            String key = s(row, "id"), reference = s(row, "reception_number");
            c.domainEvents("reception", at(events, key));
            c.creation("reception", row, reference, at(events, key), "Recepción registrada");
            c.milestone("reception", row, reference, "released_at", null, "Recepción liberada", at(events, key), "RELEASED");
            for (Map<String, Object> attachment : at(attachments, key)) {
                c.event(s(attachment, "id"), "reception", reference, s(attachment, "created_at"),
                        s(attachment, "uploaded_by"), "Archivo adjuntado", s(attachment, "original_name"));
            }
            records.add(c.record(row, reference, facts("Fecha de recepción", s(row, "received_date"),
                    "Guía del cliente", s(row, "client_guide_number"), "Placa", s(row, "vehicle_plate"),
                    "Entregado por", s(row, "delivered_by"), "Recibido por", c.actor(s(row, "received_by")),
                    "Ubicación", s(row, "warehouse_location"), "Rollos", s(row, "roll_count"),
                    "Peso neto (kg)", s(row, "total_net_kg"), "Metros", s(row, "total_meters"), "Notas", s(row, "notes")),
                    tables(c.table("Rollos recibidos", at(rolls, key), "Partida del pedido", "order_line", "Rollo", "roll_code",
                            "Rollo del cliente", "client_roll_code", "Tela", "fabric", "Propiedad", "#ownership",
                            "Declarado (kg)", "declared_kg", "Bruto (kg)", "gross_kg", "Tara (kg)", "tare_kg", "Neto (kg)", "net_kg",
                            "Metros", "meters", "Ancho (cm)", "width_cm", "Gramaje", "gsm", "Inspección", "#inspection_status",
                            "Defectos", "defect_description", "Observaciones", "observations"),
                            c.table("Archivos de recepción", at(attachments, key), "Archivo", "original_name", "Fecha", "created_at",
                                    "Adjuntado por", "@uploaded_by"))));
        }
        return records;
    }

    private List<TraceRecord> laboratory(UUID id, TraceContext c) {
        Map<String, String> receptionReferences = c.has("RECEPTIONS_READ") ? references("""
                select id,reception_number reference from fabric_receptions where sales_order_id=?
                """, id) : Map.of();
        List<Map<String, Object>> rows = query("""
                select l.id,l.lab_number,l.status,l.source_reception_id,i.line_no order_line,
                       f.name fabric,dc.name color,pt.name process,l.reference_method,l.color_standard,
                       l.illuminant,l.substrate,l.actual_weight_kg,l.observations,l.selected_alternative,
                       l.released_recipe_id,l.created_by,l.created_at,l.sent_at,l.approved_at,l.rejected_at
                  from lab_requests l join sales_order_items i on i.id=l.sales_order_item_id
                  join fabrics f on f.id=l.fabric_id join dye_colors dc on dc.id=l.color_id
                  join process_types pt on pt.id=l.process_id
                 where l.sales_order_id=? order by l.created_at,l.id
                """, id);
        Map<String, List<Map<String, Object>>> alternatives = grouped(query("""
                select a.lab_request_id parent_id,a.alternative_code,a.l_value,a.a_value,a.b_value,a.delta_e,
                       a.visual_result,a.notes,a.updated_at from lab_alternatives a
                  join lab_requests l on l.id=a.lab_request_id where l.sales_order_id=? order by a.alternative_code,a.id
                """, id));
        Map<String, List<Map<String, Object>>> recipes = grouped(query("""
                select r.id,r.lab_request_id parent_id,r.alternative_code,r.version_no,r.status,r.actual_weight_kg,
                       r.bath_ratio,r.bath_volume_l,r.temperature_c,r.time_minutes,r.ph,r.curve_text,r.change_reason,
                       r.created_by,r.created_at,r.released_by,r.released_at,r.formula_id,r.formula_version_id
                  from lab_recipe_versions r join lab_requests l on l.id=r.lab_request_id
                 where l.sales_order_id=? order by r.alternative_code,r.version_no,r.id
                """, id));
        Map<String, List<Map<String, Object>>> components = grouped(query("""
                select r.lab_request_id parent_id,r.alternative_code,r.version_no,x.line_no,x.material_code,
                       x.material_name,x.dosage,x.dosage_unit,x.calculated_quantity_kg,x.notes
                  from lab_recipe_components x join lab_recipe_versions r on r.id=x.recipe_version_id
                  join lab_requests l on l.id=r.lab_request_id
                 where l.sales_order_id=? order by r.alternative_code,r.version_no,x.line_no,x.id
                """, id));
        Map<String, List<Map<String, Object>>> events = grouped(query("""
                select e.id,e.lab_request_id parent_id,l.lab_number reference,e.event_type,e.from_status,e.to_status,
                       e.comment,e.actor,e.created_at from lab_events e join lab_requests l on l.id=e.lab_request_id
                 where l.sales_order_id=? order by e.created_at,e.id
                """, id));
        List<TraceRecord> records = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            String key = s(row, "id"), reference = s(row, "lab_number");
            c.domainEvents("laboratory", at(events, key));
            c.creation("laboratory", row, reference, at(events, key), "Solicitud de laboratorio creada");
            c.milestone("laboratory", row, reference, "sent_at", null, "Muestra enviada", at(events, key), "SENT");
            c.milestone("laboratory", row, reference, "approved_at", null, "Aprobación del laboratorio registrada", at(events, key), "APPROVED");
            c.milestone("laboratory", row, reference, "rejected_at", null, "Rechazo del laboratorio registrado", at(events, key), "REJECTED");
            // Cada versión conserva sus hitos, incluso si el historial importado está incompleto.
            for (Map<String, Object> recipe : at(recipes, key)) {
                if (!recordedAt(at(events, key), "RECIPE_VERSION", s(recipe, "created_at"))) {
                    c.event(s(recipe, "id") + ":created", "laboratory", reference, s(recipe, "created_at"),
                            s(recipe, "created_by"), "Versión de receta registrada",
                            "Alternativa " + s(recipe, "alternative_code") + " · Versión " + s(recipe, "version_no"));
                }
                if (s(recipe, "released_at") != null && !recordedAt(at(events, key), "RECIPE_RELEASED", s(recipe, "released_at"))) {
                    c.event(s(recipe, "id") + ":released", "laboratory", reference,
                            s(recipe, "released_at"), s(recipe, "released_by"), "Receta liberada",
                            "Alternativa " + s(recipe, "alternative_code") + " · Versión " + s(recipe, "version_no"));
                }
            }
            List<Fact> facts = facts("Partida del pedido", s(row, "order_line"), "Tela", s(row, "fabric"),
                    "Color", s(row, "color"), "Proceso", s(row, "process"), "Método de referencia", s(row, "reference_method"),
                    "Estándar de color", s(row, "color_standard"), "Iluminante", s(row, "illuminant"),
                    "Sustrato", s(row, "substrate"), "Peso real (kg)", s(row, "actual_weight_kg"),
                    "Alternativa seleccionada", s(row, "selected_alternative"),
                    "Observaciones", s(row, "observations"));
            if (c.has("RECEPTIONS_READ")) facts.add(new Fact("Recepción de origen", receptionReferences.get(s(row, "source_reception_id"))));
            at(recipes, key).stream().filter(r -> s(r, "id").equals(s(row, "released_recipe_id"))).findFirst()
                    .ifPresent(r -> facts.add(new Fact("Receta liberada", recipeReference(reference, r))));
            records.add(c.record(row, reference, facts, tables(
                    c.table("Alternativas de color", at(alternatives, key), "Alternativa", "alternative_code", "L*", "l_value",
                            "a*", "a_value", "b*", "b_value", "Delta E", "delta_e", "Resultado visual", "#visual_result", "Notas", "notes"),
                    c.table("Todas las versiones de receta", at(recipes, key), "Alternativa", "alternative_code", "Versión", "version_no",
                            "Estado", "#status", "Peso (kg)", "actual_weight_kg", "Relación de baño", "bath_ratio", "Baño (L)", "bath_volume_l",
                            "Temperatura (°C)", "temperature_c", "Tiempo (min)", "time_minutes", "pH", "ph", "Curva", "curve_text",
                            "Motivo del cambio", "change_reason", "Creación", "created_at", "Creada por", "@created_by",
                            "Liberación", "released_at", "Liberada por", "@released_by"),
                    c.table("Componentes por versión", at(components, key), "Alternativa", "alternative_code", "Versión", "version_no",
                            "Línea", "line_no", "Código", "material_code", "Material", "material_name", "Dosificación", "dosage",
                            "Unidad", "#dosage_unit", "Cantidad calculada (kg)", "calculated_quantity_kg", "Notas", "notes"))));
        }
        return records;
    }

    private List<TraceRecord> production(UUID id, TraceContext c) {
        Map<String, String> labReferences = new HashMap<>(), recipeReferences = new HashMap<>();
        if (c.has("LAB_REQUESTS_READ")) {
            for (Map<String, Object> recipe : query("""
                    select l.id,l.lab_number,r.id recipe_id,r.alternative_code,r.version_no
                      from lab_requests l left join lab_recipe_versions r on r.lab_request_id=l.id where l.sales_order_id=?
                    """, id)) {
                labReferences.put(s(recipe, "id"), s(recipe, "lab_number"));
                if (s(recipe, "recipe_id") != null) recipeReferences.put(s(recipe, "recipe_id"), recipeReference(s(recipe, "lab_number"), recipe));
            }
        }
        Map<String, String> returnReferences = c.has("RETURNS_READ") ? references("""
                select id,return_number reference from customer_returns where sales_order_id=?
                """, id) : Map.of();
        List<Map<String, Object>> rows = query("""
                select p.id,p.production_number,p.batch_number,p.status,p.material_status,p.priority,p.shift_code,
                       p.operator_name,p.batch_weight_kg,p.bath_volume_l,p.scheduled_start,p.scheduled_end,p.actual_start,
                       p.actual_end,p.estimated_minutes,p.setup_minutes,p.cleaning_minutes,p.notes,p.pause_reason,
                       p.actual_output_weight_kg,p.reprocess_weight_kg,p.waste_weight_kg,p.water_consumption_l,p.energy_kwh,
                       p.execution_notes,p.created_by,p.created_at,p.source_return_id,p.lab_request_id,p.lab_recipe_version_id,
                       i.line_no order_line,f.name fabric,dc.name color,pt.name process,m.code machine_code,m.name machine_name
                  from production_orders p join sales_order_items i on i.id=p.sales_order_item_id
                  join fabrics f on f.id=i.fabric_id join dye_colors dc on dc.id=i.color_id
                  join process_types pt on pt.id=i.process_id join machines m on m.id=p.machine_id
                 where p.sales_order_id=? order by p.created_at,p.id
                """, id);
        String rollReference = c.has("RECEPTIONS_READ") ? "rr.roll_code" : "null::text";
        String rollJoin = c.has("RECEPTIONS_READ") ? " join reception_rolls rr on rr.id=r.reception_roll_id " : " ";
        Map<String, List<Map<String, Object>>> rolls = grouped(query("""
                select r.production_order_id parent_id,r.sequence_no,r.reception_roll_id,r.net_kg,r.meters,
                """ + rollReference + " source_roll from production_order_rolls r "
                + "join production_orders p on p.id=r.production_order_id" + rollJoin
                + "where p.sales_order_id=? order by r.sequence_no,r.id", id));
        Map<String, List<Map<String, Object>>> operations = grouped(query("""
                select x.id,x.production_order_id parent_id,x.sequence_no,x.operation_code,x.operation_name,
                       x.planned_minutes,x.status,x.operator_name,x.actual_start,x.actual_end,x.notes
                  from production_operations x join production_orders p on p.id=x.production_order_id
                 where p.sales_order_id=? order by x.sequence_no,x.id
                """, id));
        Map<String, List<Map<String, Object>>> materials = grouped(query("""
                select x.id,x.production_order_id parent_id,x.line_no,x.material_code,x.material_name,x.dosage,x.dosage_unit,
                       x.planned_quantity_kg,x.actual_quantity_kg,x.consumption_variance_kg,x.stock_status,x.warehouse_comment,
                       x.checked_by,x.checked_at,x.consumption_confirmed,x.consumption_confirmed_by,x.consumption_confirmed_at
                  from production_material_requirements x join production_orders p on p.id=x.production_order_id
                 where p.sales_order_id=? order by x.line_no,x.id
                """, id));
        Map<String, List<Map<String, Object>>> consumptions = grouped(query("""
                select x.id,x.production_order_id parent_id,x.movement_kind,x.quantity_kg,x.comment,x.actor,x.created_at,
                       r.material_code,r.material_name from production_material_consumptions x
                  join production_orders p on p.id=x.production_order_id
                  join production_material_requirements r on r.id=x.production_material_requirement_id
                 where p.sales_order_id=? order by x.created_at,x.id
                """, id));
        Map<String, List<Map<String, Object>>> incidents = grouped(query("""
                select x.id,x.production_order_id parent_id,x.incident_type,x.severity,x.downtime_minutes,
                       x.description,x.corrective_action,x.actor,x.created_at
                  from production_incidents x join production_orders p on p.id=x.production_order_id
                 where p.sales_order_id=? order by x.created_at,x.id
                """, id));
        Map<String, List<Map<String, Object>>> cancellations = grouped(query("""
                select x.id,x.production_order_id parent_id,x.status,x.reason,x.requested_by,x.requested_at,
                       x.decided_by,x.decided_at,x.decision_comment
                  from production_cancellation_requests x join production_orders p on p.id=x.production_order_id
                 where p.sales_order_id=? order by x.requested_at,x.id
                """, id));
        Map<String, List<Map<String, Object>>> events = grouped(query("""
                select e.id,e.production_order_id parent_id,p.production_number reference,e.event_type,e.from_status,
                       e.to_status,e.comment,e.actor,e.created_at
                  from production_events e join production_orders p on p.id=e.production_order_id
                 where p.sales_order_id=? and (? or e.event_type<>'QUALITY_DECISION')
                   and (? or e.event_type<>'DISPATCH_STATUS') and (? or e.event_type<>'RETURN_REPROCESS')
                 order by e.created_at,e.id
                """, id, c.has("QUALITY_READ"), c.has("DISPATCH_READ"), c.has("RETURNS_READ")));
        List<TraceRecord> records = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            String key = s(row, "id"), reference = s(row, "production_number");
            List<Map<String, Object>> history = at(events, key);
            c.domainEvents("production", history);
            c.creation("production", row, reference, history, "Orden de producción creada");
            c.milestone("production", row, reference, "actual_start", null, "Inicio real de producción", history, "IN_PROCESS");
            c.milestone("production", row, reference, "actual_end", null, "Fin real de producción", history, "IN_QUALITY");
            for (Map<String, Object> consumption : at(consumptions, key)) {
                c.event(s(consumption, "id"), "production", reference, s(consumption, "created_at"), s(consumption, "actor"),
                        label(s(consumption, "movement_kind")), s(consumption, "material_name") + " · " + s(consumption, "quantity_kg") + " kg");
            }
            for (Map<String, Object> incident : at(incidents, key)) {
                if (!recordedAt(history, "INCIDENT", s(incident, "created_at"))) {
                    c.event(s(incident, "id"), "production", reference, s(incident, "created_at"), s(incident, "actor"),
                            "Incidencia registrada: " + label(s(incident, "incident_type")), s(incident, "description"));
                }
            }
            List<Fact> facts = facts("Partida del pedido", s(row, "order_line"), "Lote", s(row, "batch_number"),
                    "Tela", s(row, "fabric"), "Color", s(row, "color"), "Proceso", s(row, "process"),
                    "Máquina", s(row, "machine_code") + " · " + s(row, "machine_name"), "Turno", label(s(row, "shift_code")),
                    "Operador asignado", c.actor(s(row, "operator_name")), "Prioridad", label(s(row, "priority")),
                    "Peso del lote (kg)", s(row, "batch_weight_kg"), "Baño (L)", s(row, "bath_volume_l"),
                    "Inicio programado", s(row, "scheduled_start"), "Fin programado", s(row, "scheduled_end"),
                    "Inicio real", s(row, "actual_start"), "Fin real", s(row, "actual_end"),
                    "Estado de materiales", label(s(row, "material_status")), "Salida real (kg)", s(row, "actual_output_weight_kg"),
                    "Reproceso (kg)", s(row, "reprocess_weight_kg"), "Merma (kg)", s(row, "waste_weight_kg"),
                    "Agua (L)", s(row, "water_consumption_l"), "Energía (kWh)", s(row, "energy_kwh"),
                    "Motivo de pausa", s(row, "pause_reason"), "Notas", s(row, "notes"), "Notas de ejecución", s(row, "execution_notes"));
            if (c.has("LAB_REQUESTS_READ")) {
                facts.add(new Fact("Solicitud de laboratorio", labReferences.get(s(row, "lab_request_id"))));
                facts.add(new Fact("Receta utilizada", recipeReferences.get(s(row, "lab_recipe_version_id"))));
            }
            if (c.has("RETURNS_READ") && s(row, "source_return_id") != null) facts.add(new Fact("Devolución de origen", returnReferences.get(s(row, "source_return_id"))));
            records.add(c.record(row, reference, facts, tables(
                    c.has("RECEPTIONS_READ") ? c.table("Rollos de la OP", at(rolls, key), "Secuencia", "sequence_no",
                            "Rollo de recepción", "source_roll", "Neto (kg)", "net_kg", "Metros", "meters")
                            : c.table("Rollos de la OP", at(rolls, key), "Secuencia", "sequence_no", "Neto (kg)", "net_kg", "Metros", "meters"),
                    c.table("Ruta y operaciones", at(operations, key), "Secuencia", "sequence_no", "Operación", "operation_name",
                            "Estado", "#status", "Operador registrado", "@operator_name", "Previsto (min)", "planned_minutes",
                            "Inicio real", "actual_start", "Fin real", "actual_end", "Notas", "notes"),
                    c.table("Materiales y consumo real", at(materials, key), "Línea", "line_no", "Código", "material_code", "Material", "material_name",
                            "Dosificación", "dosage", "Unidad", "#dosage_unit", "Previsto (kg)", "planned_quantity_kg", "Real (kg)", "actual_quantity_kg",
                            "Variación (kg)", "consumption_variance_kg", "Estado", "#stock_status", "Verificado por", "@checked_by",
                            "Verificación", "checked_at", "Consumo confirmado", "consumption_confirmed", "Confirmado por", "@consumption_confirmed_by",
                            "Confirmación", "consumption_confirmed_at", "Comentario", "warehouse_comment"),
                    c.table("Movimientos de consumo", at(consumptions, key), "Fecha", "created_at", "Movimiento", "#movement_kind",
                            "Material", "material_name", "Cantidad (kg)", "quantity_kg", "Responsable", "@actor", "Comentario", "comment"),
                    c.table("Incidencias", at(incidents, key), "Fecha", "created_at", "Tipo", "#incident_type", "Severidad", "#severity",
                            "Parada (min)", "downtime_minutes", "Descripción", "description", "Acción correctiva", "corrective_action", "Responsable", "@actor"),
                    c.table("Solicitudes de cancelación", at(cancellations, key), "Estado", "#status", "Motivo", "reason", "Solicitada por", "@requested_by",
                            "Solicitud", "requested_at", "Decidida por", "@decided_by", "Decisión", "decided_at", "Comentario", "decision_comment"))));
        }
        return records;
    }

    private List<TraceRecord> quality(UUID id, TraceContext c) {
        String productionReference = c.has("PRODUCTION_ORDERS_READ") ? "p.production_number,p.batch_number,"
                : "null::text production_number,null::text batch_number,";
        List<Map<String, Object>> rows = query("select " + productionReference + """
                       q.id,q.inspection_number,q.production_order_id,
                       q.attempt_no,q.status,q.result,q.inspected_by,q.inspected_at,q.decision_by,q.decision_at,
                       q.general_notes,q.defect_summary,q.reprocess_instructions,q.created_by,q.created_at
                  from quality_inspections q join production_orders p on p.id=q.production_order_id
                 where p.sales_order_id=? order by q.created_at,q.attempt_no,q.id
                """, id);
        Map<String, List<Map<String, Object>>> checks = grouped(query("""
                select x.quality_inspection_id parent_id,x.line_no,x.check_type,x.parameter_name,x.target_value,
                       x.actual_value,x.unit,x.result,x.notes from quality_checks x
                  join quality_inspections q on q.id=x.quality_inspection_id
                  join production_orders p on p.id=q.production_order_id
                 where p.sales_order_id=? order by x.line_no,x.id
                """, id));
        Map<String, List<Map<String, Object>>> evidences = grouped(query("""
                select x.id,x.quality_inspection_id parent_id,x.original_name,x.note,x.uploaded_by,x.created_at
                  from quality_evidences x join quality_inspections q on q.id=x.quality_inspection_id
                  join production_orders p on p.id=q.production_order_id
                 where p.sales_order_id=? order by x.created_at,x.id
                """, id));
        Map<String, List<Map<String, Object>>> events = grouped(query("""
                select e.id,e.quality_inspection_id parent_id,q.inspection_number reference,e.event_type,e.from_status,
                       e.to_status,e.from_result,e.to_result,e.comment,e.actor,e.created_at
                  from quality_events e join quality_inspections q on q.id=e.quality_inspection_id
                  join production_orders p on p.id=q.production_order_id
                 where p.sales_order_id=? order by e.created_at,e.id
                """, id));
        List<TraceRecord> records = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            String key = s(row, "id"), reference = s(row, "inspection_number");
            List<Map<String, Object>> history = at(events, key);
            c.domainEvents("quality", history);
            c.creation("quality", row, reference, history, "Inspección de calidad creada");
            c.milestone("quality", row, reference, "inspected_at", "inspected_by", "Inspección enviada para decisión", history, "SUBMITTED");
            c.milestone("quality", row, reference, "decision_at", "decision_by",
                    "Decisión de calidad: " + label(s(row, "result")), history, "DECISION");
            List<Fact> facts = facts("Intento", s(row, "attempt_no"), "Resultado", label(s(row, "result")),
                    "Inspección enviada por", c.actor(s(row, "inspected_by")), "Fecha de inspección enviada", s(row, "inspected_at"),
                    "Decisión registrada por", c.actor(s(row, "decision_by")), "Fecha de decisión", s(row, "decision_at"),
                    "Notas generales", s(row, "general_notes"), "Defectos", s(row, "defect_summary"),
                    "Instrucciones de reproceso", s(row, "reprocess_instructions"));
            if (c.has("PRODUCTION_ORDERS_READ")) {
                facts.addFirst(new Fact("Lote", s(row, "batch_number")));
                facts.addFirst(new Fact("Orden de producción", s(row, "production_number")));
            }
            records.add(c.record(row, reference, facts, tables(
                    c.table("Pruebas de calidad", at(checks, key), "Línea", "line_no", "Tipo", "#check_type", "Parámetro", "parameter_name",
                            "Objetivo", "target_value", "Resultado medido", "actual_value", "Unidad", "unit", "Evaluación", "#result", "Notas", "notes"),
                    c.table("Evidencias", at(evidences, key), "Archivo", "original_name", "Descripción", "note", "Fecha", "created_at", "Adjuntada por", "@uploaded_by"))));
        }
        return records;
    }

    private List<TraceRecord> dispatch(UUID id, TraceContext c) {
        String productionReference = c.has("PRODUCTION_ORDERS_READ") ? "p.production_number,p.batch_number,"
                : "null::text production_number,null::text batch_number,";
        List<Map<String, Object>> rows = query("select " + productionReference + """
                       d.id,d.dispatch_number,d.production_order_id,d.status,d.dispatch_date,
                       d.transport_mode,d.destination_address,d.carrier_name,d.driver_name,d.vehicle_plate,d.guide_number,
                       d.customer_reference,d.total_rolls,d.total_weight_kg,d.total_meters,d.actual_dispatch_at,d.recipient_name,
                       d.recipient_role,d.delivered_at,d.delivery_notes,d.notes,d.created_by,d.created_at
                  from dispatches d join production_orders p on p.id=d.production_order_id
                 where d.sales_order_id=? order by d.created_at,d.id
                """, id);
        Map<String, List<Map<String, Object>>> rolls = grouped(query("""
                select x.dispatch_id parent_id,x.line_no,x.roll_code,x.weight_kg,x.meters,x.pieces,x.notes
                  from dispatch_rolls x join dispatches d on d.id=x.dispatch_id
                 where d.sales_order_id=? order by x.line_no,x.id
                """, id));
        Map<String, List<Map<String, Object>>> events = grouped(query("""
                select e.id,e.dispatch_id parent_id,d.dispatch_number reference,e.event_type,e.from_status,e.to_status,
                       e.comment,e.actor,e.created_at from dispatch_events e join dispatches d on d.id=e.dispatch_id
                 where d.sales_order_id=? order by e.created_at,e.id
                """, id));
        List<TraceRecord> records = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            String key = s(row, "id"), reference = s(row, "dispatch_number");
            List<Map<String, Object>> history = at(events, key);
            c.domainEvents("dispatch", history);
            c.creation("dispatch", row, reference, history, "Despacho creado");
            // El creador y el destinatario no acreditan quién confirmó la salida o la entrega.
            c.milestone("dispatch", row, reference, "actual_dispatch_at", null, "Salida física registrada", history, "DISPATCHED");
            c.milestone("dispatch", row, reference, "delivered_at", null, "Entrega registrada", history, "DELIVERED");
            List<Fact> facts = facts("Fecha de despacho", s(row, "dispatch_date"), "Guía", s(row, "guide_number"),
                    "Referencia del cliente", s(row, "customer_reference"), "Transporte", label(s(row, "transport_mode")),
                    "Transportista", s(row, "carrier_name"), "Conductor", s(row, "driver_name"), "Placa", s(row, "vehicle_plate"),
                    "Destino", s(row, "destination_address"), "Rollos", s(row, "total_rolls"), "Peso (kg)", s(row, "total_weight_kg"),
                    "Metros", s(row, "total_meters"), "Salida física", s(row, "actual_dispatch_at"),
                    "Destinatario", s(row, "recipient_name"), "Cargo del destinatario", s(row, "recipient_role"),
                    "Entrega", s(row, "delivered_at"), "Notas de entrega", s(row, "delivery_notes"), "Notas", s(row, "notes"));
            if (c.has("PRODUCTION_ORDERS_READ")) {
                facts.addFirst(new Fact("Lote", s(row, "batch_number")));
                facts.addFirst(new Fact("Orden de producción", s(row, "production_number")));
            }
            records.add(c.record(row, reference, facts,
                    tables(c.table("Rollos despachados", at(rolls, key), "Línea", "line_no", "Rollo", "roll_code", "Peso (kg)", "weight_kg",
                            "Metros", "meters", "Piezas", "pieces", "Notas", "notes"))));
        }
        return records;
    }

    private List<TraceRecord> returns(UUID id, TraceContext c) {
        Map<String, String> dispatchReferences = c.has("DISPATCH_READ") ? references("""
                select id,dispatch_number reference from dispatches where sales_order_id=?
                """, id) : Map.of();
        Map<String, String> productionReferences = c.has("PRODUCTION_ORDERS_READ") ? references("""
                select id,production_number reference from production_orders where sales_order_id=?
                """, id) : Map.of();
        List<Map<String, Object>> rows = query("""
                select r.id,r.return_number,r.dispatch_id,r.source_production_order_id,r.status,r.reason_code,r.decision,
                       r.return_date,r.claim_reference,r.description,r.inspection_notes,r.decision_notes,r.total_rolls,
                       r.total_weight_kg,r.total_meters,r.received_by,r.received_at,r.decision_by,r.decision_at,
                       r.reprocess_production_order_id,r.closed_by,r.closed_at,r.created_by,r.created_at
                  from customer_returns r where r.sales_order_id=? order by r.created_at,r.id
                """, id);
        Map<String, List<Map<String, Object>>> lines = grouped(query("""
                select x.customer_return_id parent_id,x.line_no,x.dispatch_roll_id,x.roll_code,x.dispatched_weight_kg,
                       x.returned_weight_kg,x.returned_meters,x.pieces,x.condition_code,x.notes
                  from customer_return_lines x join customer_returns r on r.id=x.customer_return_id
                 where r.sales_order_id=? order by x.line_no,x.id
                """, id));
        Map<String, List<Map<String, Object>>> events = grouped(query("""
                select e.id,e.customer_return_id parent_id,r.return_number reference,e.event_type,e.from_status,e.to_status,
                       e.comment,e.actor,e.created_at from customer_return_events e
                  join customer_returns r on r.id=e.customer_return_id where r.sales_order_id=? order by e.created_at,e.id
                """, id));
        Map<String, List<Map<String, Object>>> reprocess = c.has("PRODUCTION_ORDERS_READ") ? grouped(query("""
                select r.id parent_id,p.id,p.production_number,p.batch_number,p.status,p.batch_weight_kg,p.created_by,p.created_at
                  from customer_returns r join production_orders p
                    on p.source_return_id=r.id or p.id=r.reprocess_production_order_id
                 where r.sales_order_id=? order by p.created_at,p.id
                """, id)) : Map.of();
        List<TraceRecord> records = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            String key = s(row, "id"), reference = s(row, "return_number");
            List<Map<String, Object>> history = at(events, key);
            c.domainEvents("returns", history);
            c.creation("returns", row, reference, history, "Devolución creada");
            c.milestone("returns", row, reference, "received_at", "received_by", "Devolución recibida", history, "RECEIVED");
            c.milestone("returns", row, reference, "decision_at", "decision_by",
                    "Resolución de devolución: " + label(s(row, "decision")), history, "DECIDED");
            c.milestone("returns", row, reference, "closed_at", "closed_by", "Devolución cerrada", history, "CLOSED");
            List<Fact> facts = facts("Fecha de devolución", s(row, "return_date"),
                    "Motivo", label(s(row, "reason_code")), "Resolución", label(s(row, "decision")),
                    "Referencia del reclamo", s(row, "claim_reference"), "Descripción", s(row, "description"),
                    "Notas de inspección", s(row, "inspection_notes"), "Notas de decisión", s(row, "decision_notes"),
                    "Rollos", s(row, "total_rolls"), "Peso devuelto (kg)", s(row, "total_weight_kg"), "Metros devueltos", s(row, "total_meters"),
                    "Recibida por", c.actor(s(row, "received_by")), "Recepción", s(row, "received_at"),
                    "Decisión registrada por", c.actor(s(row, "decision_by")), "Decisión", s(row, "decision_at"),
                    "Cerrada por", c.actor(s(row, "closed_by")), "Cierre", s(row, "closed_at"));
            if (c.has("DISPATCH_READ")) facts.addFirst(new Fact("Despacho de origen", dispatchReferences.get(s(row, "dispatch_id"))));
            if (c.has("PRODUCTION_ORDERS_READ")) {
                facts.addFirst(new Fact("OP de origen", productionReferences.get(s(row, "source_production_order_id"))));
                if (s(row, "reprocess_production_order_id") != null) {
                    facts.add(new Fact("OP de reproceso actual", productionReferences.get(s(row, "reprocess_production_order_id"))));
                }
            }
            records.add(c.record(row, reference, facts, tables(
                    c.table("Rollos devueltos", at(lines, key), "Línea", "line_no", "Rollo", "roll_code", "Despachado (kg)", "dispatched_weight_kg",
                            "Devuelto (kg)", "returned_weight_kg", "Metros devueltos", "returned_meters", "Piezas", "pieces", "Condición", "#condition_code", "Notas", "notes"),
                    c.table("Todas las OP de reproceso vinculadas", at(reprocess, key), "OP", "production_number", "Lote", "batch_number",
                            "Estado", "#status", "Peso (kg)", "batch_weight_kg", "Creación", "created_at", "Creada por", "@created_by"))));
        }
        return records;
    }

    private OrderSummary summary(Map<String, Object> row, TraceContext c) {
        return new OrderSummary(s(row, "id"), s(row, "order_number"), s(row, "client_id"), s(row, "client_name"),
                s(row, "quote_number"), label(s(row, "status")), s(row, "created_at"), c.actor(s(row, "created_by")), s(row, "requested_date"));
    }

    private List<Map<String, Object>> query(String sql, Object... args) {
        return jdbc.queryForList(sql, args);
    }

    private Map<String, String> references(String sql, UUID orderId) {
        Map<String, String> result = new HashMap<>();
        for (Map<String, Object> row : query(sql, orderId)) result.put(s(row, "id"), s(row, "reference"));
        return result;
    }

    private static String recipeReference(String laboratory, Map<String, Object> recipe) {
        return laboratory + " · " + s(recipe, "alternative_code") + " · V" + s(recipe, "version_no");
    }

    private static boolean recordedAt(List<Map<String, Object>> history, String eventOrStatus, String time) {
        return time != null && history.stream().anyMatch(e -> time.equals(s(e, "created_at"))
                && (eventOrStatus.equals(s(e, "event_type")) || eventOrStatus.equals(s(e, "to_status"))));
    }

    private static String s(Map<String, Object> row, String key) {
        return text(row.get(key));
    }

    private static String text(Object value) {
        if (value == null) return null;
        if (value instanceof Timestamp timestamp) return timestamp.toInstant().toString();
        if (value instanceof OffsetDateTime timestamp) return timestamp.toInstant().toString();
        if (value instanceof Instant timestamp) return timestamp.toString();
        if (value instanceof BigDecimal number) return number.stripTrailingZeros().toPlainString();
        if (value instanceof Boolean flag) return flag ? "Sí" : "No";
        return value.toString();
    }

    private static Map<String, List<Map<String, Object>>> grouped(List<Map<String, Object>> rows) {
        Map<String, List<Map<String, Object>>> result = new LinkedHashMap<>();
        for (Map<String, Object> row : rows) result.computeIfAbsent(s(row, "parent_id"), ignored -> new ArrayList<>()).add(row);
        return result;
    }

    private static List<Map<String, Object>> at(Map<String, List<Map<String, Object>>> grouped, String id) {
        return grouped.getOrDefault(id, List.of());
    }

    private static List<Fact> facts(String... pairs) {
        List<Fact> result = new ArrayList<>();
        for (int i = 0; i < pairs.length; i += 2) result.add(new Fact(pairs[i], pairs[i + 1]));
        return result;
    }

    private static List<TraceTable> tables(TraceTable... tables) {
        return Arrays.stream(tables).filter(t -> !t.rows().isEmpty()).toList();
    }

    private final class TraceContext {
        private static final String ACTOR_MARKER = "\u0001actor:";
        private final Set<String> permissions;
        private final Set<String> actorNames = new LinkedHashSet<>();
        private final Map<String, String> actorLabels = new HashMap<>();
        private final List<TraceEvent> events = new ArrayList<>();

        TraceContext(Authentication authentication) {
            permissions = new LinkedHashSet<>();
            if (authentication != null && authentication.getAuthorities() != null) {
                authentication.getAuthorities().forEach(authority -> permissions.add(authority.getAuthority()));
            }
        }

        boolean has(String permission) {
            return permissions.contains("ROLE_ADMIN") || permissions.contains(permission);
        }

        Stage stage(String key, String title, String permission, String emptyMessage, Supplier<List<TraceRecord>> loader) {
            if (!has(permission)) return new Stage(key, title, "RESTRICTED", List.of(), "Sin permiso para consultar esta etapa");
            return new Stage(key, title, "VISIBLE", loader.get(), emptyMessage);
        }

        String actor(String value) {
            if (value == null || value.isBlank()) return null;
            actorNames.add(value);
            return ACTOR_MARKER + value;
        }

        void resolveActors() {
            if (actorNames.isEmpty()) return;
            // Solo identidad visible: nunca se leen contraseñas, roles ni metadatos de cuenta.
            List<String> names = actorNames.stream().map(name -> name.toLowerCase(Locale.ROOT)).distinct().toList();
            String placeholders = String.join(",", java.util.Collections.nCopies(names.size(), "?"));
            for (Map<String, Object> user : query("select email,display_name from app_users where lower(email) in (" + placeholders + ")", names.toArray())) {
                String email = s(user, "email"), displayName = s(user, "display_name");
                if (email != null) actorLabels.put(email.toLowerCase(Locale.ROOT),
                        displayName == null || displayName.isBlank() ? email : displayName);
            }
        }

        String resolve(String value) {
            if (value == null || !value.startsWith(ACTOR_MARKER)) return value;
            String raw = value.substring(ACTOR_MARKER.length());
            return actorLabels.getOrDefault(raw.toLowerCase(Locale.ROOT), raw);
        }

        TraceRecord record(Map<String, Object> row, String reference, List<Fact> facts, List<TraceTable> tables) {
            return new TraceRecord(s(row, "id"), reference, label(s(row, "status")), s(row, "created_at"),
                    actor(s(row, "created_by")), facts, tables);
        }

        TraceTable table(String title, List<Map<String, Object>> rows, String... columns) {
            List<String> labels = new ArrayList<>();
            for (int i = 0; i < columns.length; i += 2) labels.add(columns[i]);
            List<List<String>> values = new ArrayList<>();
            for (Map<String, Object> row : rows) {
                List<String> cells = new ArrayList<>();
                for (int i = 1; i < columns.length; i += 2) {
                    String key = columns[i];
                    if (key.startsWith("@")) cells.add(actor(s(row, key.substring(1))));
                    else if (key.startsWith("#")) cells.add(label(s(row, key.substring(1))));
                    else cells.add(s(row, key));
                }
                values.add(cells);
            }
            return new TraceTable(title, labels, values);
        }

        void event(String id, String stage, String reference, String occurredAt, String actor, String action, String detail) {
            events.add(new TraceEvent(id, stage, reference, occurredAt, actor(actor), action, detail));
        }

        void domainEvents(String stage, List<Map<String, Object>> rows) {
            for (Map<String, Object> row : rows) {
                String action = TraceLabels.action(s(row, "event_type"), s(row, "from_status"), s(row, "to_status"));
                String result = s(row, "to_result");
                if (result != null && !result.equals(s(row, "from_result"))) action += " · Resultado: " + label(result);
                event(s(row, "id"), stage, s(row, "reference"), s(row, "created_at"), s(row, "actor"), action, s(row, "comment"));
            }
        }

        void creation(String stage, Map<String, Object> row, String reference, List<Map<String, Object>> history, String action) {
            boolean recorded = history.stream().anyMatch(e -> "CREATED".equals(s(e, "event_type"))
                    || "RETURN_REPROCESS".equals(s(e, "event_type"))
                    || (s(e, "event_type") == null && s(e, "from_status") == null
                        && Set.of("NEW", "DRAFT", "IN_DEVELOPMENT").contains(s(e, "to_status"))));
            if (!recorded) event(s(row, "id") + ":created", stage, reference, s(row, "created_at"), s(row, "created_by"), action, null);
        }

        void milestone(String stage, Map<String, Object> row, String reference, String timeColumn, String actorColumn,
                       String action, List<Map<String, Object>> history, String eventOrStatus) {
            String time = s(row, timeColumn);
            // El hito y su transición se guardan por separado; sólo se omite si hay una coincidencia inequívoca.
            boolean recorded = time != null && history.stream()
                    .filter(e -> eventOrStatus.equals(s(e, "event_type"))
                            || (eventOrStatus.equals(s(e, "to_status")) && !eventOrStatus.equals(s(e, "from_status"))))
                    .filter(e -> !"production".equals(stage) || !"actual_start".equals(timeColumn)
                            || "PLANNED".equals(s(e, "from_status")))
                    .filter(e -> s(e, "created_at") != null && Duration.between(Instant.parse(time),
                            Instant.parse(s(e, "created_at"))).abs().compareTo(MILESTONE_EVENT_WINDOW) <= 0)
                    .limit(2).count() == 1;
            if (time != null && !recorded) event(s(row, "id") + ":" + timeColumn, stage, reference, time,
                    actorColumn == null ? null : s(row, actorColumn), action, null);
        }

        OrderSummary resolvedSummary(OrderSummary row) {
            return new OrderSummary(row.id(), row.orderNumber(), row.clientId(), row.clientName(), row.quoteNumber(),
                    row.status(), row.createdAt(), resolve(row.createdBy()), row.requestedDate());
        }

        TraceEvent resolvedEvent(TraceEvent event) {
            return new TraceEvent(event.id(), event.stage(), event.reference(), event.occurredAt(),
                    resolve(event.actor()), event.action(), event.detail());
        }

        Stage resolvedStage(Stage stage) {
            return new Stage(stage.key(), stage.title(), stage.visibility(), stage.records().stream().map(record ->
                    new TraceRecord(record.id(), record.reference(), record.status(), record.createdAt(), resolve(record.actor()),
                            record.facts().stream().map(fact -> new Fact(fact.label(), resolve(fact.value()))).toList(),
                            record.tables().stream().map(table -> new TraceTable(table.title(), table.columns(),
                                    table.rows().stream().map(row -> row.stream().map(this::resolve).toList()).toList())).toList())).toList(), stage.emptyMessage());
        }
    }
}


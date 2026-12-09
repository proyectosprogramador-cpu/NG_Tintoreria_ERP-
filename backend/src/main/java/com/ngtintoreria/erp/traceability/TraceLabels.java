package com.ngtintoreria.erp.traceability;

import java.util.Map;

/** Traduce códigos conocidos y conserva los valores históricos desconocidos. */
final class TraceLabels {
    private TraceLabels() {}
    private static final Map<String, String> LABELS = Map.ofEntries(
            Map.entry("DRAFT", "Borrador"), Map.entry("NEW", "Nuevo"),
            Map.entry("IN_REVIEW", "En revisión"), Map.entry("SENT", "Enviado"),
            Map.entry("APPROVED", "Aprobado"), Map.entry("REJECTED", "Rechazado"),
            Map.entry("EXPIRED", "Vencido"), Map.entry("CANCELLED", "Cancelado"),
            Map.entry("CONFIRMED", "Confirmado"), Map.entry("ON_HOLD", "En espera"),
            Map.entry("READY_FOR_RECEPTION", "Listo para recepción"),
            Map.entry("PARTIALLY_RECEIVED", "Recibido parcialmente"), Map.entry("RECEIVED", "Recibido"),
            Map.entry("IN_INSPECTION", "En inspección"), Map.entry("OBSERVED", "Observado"),
            Map.entry("RELEASED", "Liberado"), Map.entry("PENDING", "Pendiente"),
            Map.entry("INSPECTED", "Inspeccionado"), Map.entry("IN_DEVELOPMENT", "En desarrollo"),
            Map.entry("SUPERSEDED", "Reemplazado por otra versión"), Map.entry("MATCH", "Coincide"),
            Map.entry("ACCEPTABLE", "Aceptable"), Map.entry("OUT_OF_TOLERANCE", "Fuera de tolerancia"),
            Map.entry("PLANNED", "Programado"), Map.entry("IN_PROCESS", "En proceso"),
            Map.entry("PAUSED", "Pausado"), Map.entry("IN_QUALITY", "En calidad"),
            Map.entry("REPROCESS_REQUIRED", "Requiere reproceso"),
            Map.entry("READY_FOR_DISPATCH", "Listo para despacho"),
            Map.entry("QUALITY_REJECTED", "Rechazado por calidad"),
            Map.entry("PARTIALLY_DISPATCHED", "Despachado parcialmente"),
            Map.entry("DISPATCHED", "Despachado"), Map.entry("DELIVERED", "Entregado"),
            Map.entry("AVAILABLE", "Disponible"), Map.entry("SHORTAGE", "Faltante"),
            Map.entry("RESERVED", "Reservado"), Map.entry("CONSUMED", "Consumido"),
            Map.entry("COMPLETED", "Completado"), Map.entry("SKIPPED", "Omitido"),
            Map.entry("SUBMITTED", "Enviado para decisión"), Map.entry("DECIDED", "Con decisión"),
            Map.entry("REPROCESS", "Reproceso"), Map.entry("PASS", "Conforme"), Map.entry("FAIL", "No conforme"),
            Map.entry("READY", "Listo"), Map.entry("UNDER_REVIEW", "En evaluación"),
            Map.entry("REPROCESS_CREATED", "Reproceso creado"), Map.entry("CLOSED", "Cerrado"),
            Map.entry("REPLACEMENT", "Reposición"), Map.entry("CREDIT", "Nota de crédito"),
            Map.entry("NORMAL", "Normal"), Map.entry("HIGH", "Alta"), Map.entry("URGENT", "Urgente"),
            Map.entry("LOW", "Baja"), Map.entry("MEDIUM", "Media"), Map.entry("CRITICAL", "Crítica"),
            Map.entry("MORNING", "Mañana"), Map.entry("AFTERNOON", "Tarde"),
            Map.entry("NIGHT", "Noche"), Map.entry("CUSTOM", "Personalizado"),
            Map.entry("CLIENT", "Cliente"), Map.entry("COMPANY", "Empresa"), Map.entry("THIRD_PARTY", "Tercero"),
            Map.entry("OWN", "Propio"), Map.entry("CLIENT_PICKUP", "Retiro del cliente"),
            Map.entry("ISSUE", "Salida de material"), Map.entry("RETURN", "Devolución de material"),
            Map.entry("MACHINE", "Máquina"), Map.entry("PROCESS", "Proceso"),
            Map.entry("MATERIAL", "Material"), Map.entry("QUALITY", "Calidad"), Map.entry("SAFETY", "Seguridad"),
            Map.entry("OTHER", "Otro"), Map.entry("COLOR_VARIATION", "Variación de color"),
            Map.entry("STAINS", "Manchas"), Map.entry("DAMAGE", "Daño"), Map.entry("MEASUREMENT", "Medidas"),
            Map.entry("FINISH", "Acabado"), Map.entry("CLIENT_REQUEST", "Solicitud del cliente"),
            Map.entry("GOOD", "Buen estado"), Map.entry("COLOR_MATCH", "Igualación de color"),
            Map.entry("PH", "pH"), Map.entry("GRAMMAGE_GSM", "Gramaje"), Map.entry("WIDTH_CM", "Ancho"),
            Map.entry("FASTNESS_WASH", "Solidez al lavado"), Map.entry("FASTNESS_RUB", "Solidez al frote"),
            Map.entry("SHRINKAGE", "Encogimiento"), Map.entry("HAND_FEEL", "Tacto"),
            Map.entry("MOISTURE", "Humedad"), Map.entry("G_L", "g/L"), Map.entry("PCT_OWF", "% sobre peso de tela"),
            Map.entry("EMAIL", "Correo"), Map.entry("PRINT", "Impresión"), Map.entry("WHATSAPP", "WhatsApp")
    );

    static String label(String code) {
        return code == null ? null : LABELS.getOrDefault(code, code);
    }

    static String action(String type, String from, String to) {
        String base = switch (type == null ? "STATUS" : type) {
            case "CREATED" -> "Registro creado";
            case "UPDATED" -> "Registro actualizado";
            case "STATUS" -> "Cambio de estado";
            case "RECIPE_VERSION" -> "Versión de receta registrada";
            case "RECIPE_RELEASED" -> "Receta liberada";
            case "RESCHEDULED" -> "Producción reprogramada";
            case "CANCEL_REQUESTED" -> "Cancelación solicitada";
            case "CANCEL_APPROVED" -> "Cancelación aprobada";
            case "CANCEL_REJECTED" -> "Cancelación rechazada";
            case "OPERATION" -> "Operación actualizada";
            case "MATERIAL_ACTUAL" -> "Consumo real actualizado";
            case "EXECUTION_DATA" -> "Datos de ejecución actualizados";
            case "INCIDENT" -> "Incidencia registrada";
            case "QUALITY_DECISION", "DECISION" -> "Decisión de calidad registrada";
            case "DISPATCH_STATUS" -> "Estado actualizado desde despacho";
            case "RETURN_REPROCESS" -> "Producción creada desde devolución";
            case "SUBMITTED" -> "Inspección enviada para decisión";
            case "EVIDENCE" -> "Evidencia adjuntada";
            case "READY" -> "Despacho preparado";
            case "DISPATCHED" -> "Salida de despacho confirmada";
            case "DELIVERED" -> "Entrega registrada";
            case "RECEIVED" -> "Devolución recibida";
            case "REVIEW_STARTED" -> "Evaluación iniciada";
            case "DECIDED" -> "Resolución registrada";
            case "REPROCESS_CREATED" -> "Orden de reproceso creada";
            case "CLOSED" -> "Devolución cerrada";
            case "CANCELLED" -> "Registro cancelado";
            default -> type;
        };
        if (to == null || to.equals(from)) return base;
        return base + ": " + (from == null ? "" : label(from) + " → ") + label(to);
    }
}

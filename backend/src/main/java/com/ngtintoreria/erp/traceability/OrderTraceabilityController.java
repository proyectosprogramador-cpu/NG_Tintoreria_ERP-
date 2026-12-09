package com.ngtintoreria.erp.traceability;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static com.ngtintoreria.erp.traceability.TraceabilityDtos.*;

@RestController
@RequestMapping("/api/order-traceability")
@PreAuthorize("hasAuthority('ORDERS_READ') or hasRole('ADMIN')")
public class OrderTraceabilityController {
    private final OrderTraceabilityService service;

    public OrderTraceabilityController(OrderTraceabilityService service) {
        this.service = service;
    }

    @GetMapping("/clients")
    public List<ClientOption> clients() {
        return service.clients();
    }

    @GetMapping("/orders")
    public OrderPage orders(@RequestParam(required = false) String q,
                            @RequestParam(required = false) UUID clientId,
                            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                            @RequestParam(defaultValue = "0") int offset,
                            @RequestParam(defaultValue = "50") int limit) {
        return service.orders(q, clientId, from, to, offset, limit);
    }

    @GetMapping("/orders/{id}")
    public OrderTrace detail(@PathVariable UUID id, Authentication authentication) {
        return service.detail(id, authentication);
    }
}

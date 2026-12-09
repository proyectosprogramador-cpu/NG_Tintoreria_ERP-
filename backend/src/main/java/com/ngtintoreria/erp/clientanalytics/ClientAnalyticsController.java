package com.ngtintoreria.erp.clientanalytics;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static com.ngtintoreria.erp.clientanalytics.ClientAnalyticsDtos.*;

@RestController
@RequestMapping("/api/client-analytics")
@PreAuthorize("hasAuthority('ORDERS_READ') or hasRole('ADMIN')")
public class ClientAnalyticsController {
    private final ClientAnalyticsService service;

    public ClientAnalyticsController(ClientAnalyticsService service) {
        this.service = service;
    }

    @GetMapping("/clients")
    public List<ClientOption> clients() {
        return service.clients();
    }

    @GetMapping("/summary")
    public Analytics summary(@RequestParam(required = false) UUID clientId,
                             @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                             @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                             @RequestParam(defaultValue = "PROCESS") String dimension,
                             @RequestParam(defaultValue = "ORDERS") String metric,
                             @RequestParam(required = false) String unit,
                             @RequestParam(defaultValue = "0") int offset,
                             @RequestParam(defaultValue = "50") int limit,
                             Authentication authentication) {
        return service.summary(clientId, from, to, dimension, metric, unit, offset, limit, authentication);
    }
}

package com.ngtintoreria.erp.finance;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import java.util.Map;
import java.util.UUID;

/** Correcciones internas: no anulan comprobantes fiscales ni envían órdenes bancarias. */
@RestController
@RequestMapping("/api/finance")
public class ObligationCompensationController {
    private final ObligationCompensationService service;
    public ObligationCompensationController(ObligationCompensationService service){
        this.service=service;
    }

    @PostMapping("/receivables/{id}/allocations/{allocationId}/compensations")
    @PreAuthorize("hasAuthority('RECEIVABLES_COMPENSATE') and hasAuthority('FINANCE_POST') and hasAuthority('TREASURY_WRITE')")
    public Map<String,Object> compensateReceipt(@PathVariable UUID id,@PathVariable UUID allocationId,
          @RequestBody ObligationCompensationService.CompensationInput input,Authentication auth){
        return service.compensate("AR",id,allocationId,input,auth.getName());
    }

    @PostMapping("/payables/{id}/allocations/{allocationId}/compensations")
    @PreAuthorize("hasAuthority('PAYABLES_COMPENSATE') and hasAuthority('FINANCE_POST') and hasAuthority('TREASURY_WRITE')")
    public Map<String,Object> compensatePayment(@PathVariable UUID id,@PathVariable UUID allocationId,
          @RequestBody ObligationCompensationService.CompensationInput input,Authentication auth){
        return service.compensate("AP",id,allocationId,input,auth.getName());
    }
}

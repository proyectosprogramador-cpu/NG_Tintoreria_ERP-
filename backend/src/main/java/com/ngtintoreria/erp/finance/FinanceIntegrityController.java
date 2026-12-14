package com.ngtintoreria.erp.finance;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/finance")
public class FinanceIntegrityController {
    private final FinanceService finance;
    private final FinanceReconciliationService reconciliation;
    public FinanceIntegrityController(FinanceService finance,FinanceReconciliationService reconciliation){
        this.finance=finance;this.reconciliation=reconciliation;
    }

    @PostMapping("/entries/{id}/reverse")
    @PreAuthorize("hasAuthority('FINANCE_REVERSE') and hasAuthority('FINANCE_POST')")
    public Map<String,Object> reverse(@PathVariable UUID id,
            @RequestBody FinanceService.ReversalInput input,Authentication auth){
        return finance.reverseManualEntry(id,input,auth.getName());
    }

    @GetMapping("/reconciliation")
    @PreAuthorize("hasAuthority('FINANCE_READ') and hasAuthority('TREASURY_READ') and hasAuthority('RECEIVABLES_READ') and hasAuthority('PAYABLES_READ')")
    public Map<String,Object> diagnostic(){return reconciliation.report();}
}

package com.ngtintoreria.erp.finance;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/finance/treasury")
public class BankAndCashCloseController {
    private final BankReconciliationService statements;
    private final CashDailyClosureService closures;
    public BankAndCashCloseController(BankReconciliationService statements,CashDailyClosureService closures){
        this.statements=statements;this.closures=closures;
    }

    @GetMapping("/bank-statements")
    @PreAuthorize("hasAuthority('BANK_STATEMENTS_READ')")
    public List<Map<String,Object>> statements(){return statements.statements();}

    @GetMapping("/bank-statements/{id}")
    @PreAuthorize("hasAuthority('BANK_STATEMENTS_READ')")
    public Map<String,Object> statement(@PathVariable UUID id){return statements.statement(id);}

    @PostMapping("/bank-statements")
    @PreAuthorize("hasAuthority('BANK_STATEMENTS_WRITE')")
    public Map<String,Object> importStatement(@RequestBody BankReconciliationService.StatementInput input,Authentication auth){
        return statements.create(input,auth.getName());
    }

    @GetMapping("/bank-statements/{id}/lines/{lineId}/candidates")
    @PreAuthorize("hasAuthority('BANK_STATEMENTS_READ')")
    public List<Map<String,Object>> candidates(@PathVariable UUID id,@PathVariable UUID lineId){
        return statements.candidates(id,lineId);
    }

    @PostMapping("/bank-statements/{id}/lines/{lineId}/match")
    @PreAuthorize("hasAuthority('BANK_STATEMENTS_WRITE')")
    public Map<String,Object> match(@PathVariable UUID id,@PathVariable UUID lineId,
          @RequestBody BankReconciliationService.MatchInput input,Authentication auth){
        return statements.match(id,lineId,input,auth.getName());
    }

    @PostMapping("/bank-statements/{id}/reconcile")
    @PreAuthorize("hasAuthority('BANK_STATEMENTS_WRITE')")
    public Map<String,Object> reconcile(@PathVariable UUID id,Authentication auth){
        return statements.finish(id,auth.getName());
    }

    @GetMapping("/cash-closures")
    @PreAuthorize("hasAuthority('CASH_CLOSURE_READ')")
    public List<Map<String,Object>> cashClosures(){return closures.closures();}

    @PostMapping("/cash-closures")
    @PreAuthorize("hasAuthority('CASH_CLOSURE_WRITE')")
    public Map<String,Object> cashClose(@RequestBody CashDailyClosureService.ClosureInput input,
                                        Authentication auth){
        return closures.close(input,auth.getName());
    }
}

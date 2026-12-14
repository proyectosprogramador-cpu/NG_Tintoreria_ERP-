package com.ngtintoreria.erp.finance;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Letras internas: la emisión física/legal del título no está implementada. */
@RestController
@RequestMapping("/api/finance/letters")
public class FinanceLettersController {
    private final FinanceLettersService letters;
    public FinanceLettersController(FinanceLettersService letters){this.letters=letters;}

    @GetMapping("/receivables")
    @PreAuthorize("hasAuthority('LETTERS_READ') and hasAuthority('RECEIVABLES_READ')")
    public List<Map<String,Object>> receivables(){return letters.list("AR");}

    @GetMapping("/payables")
    @PreAuthorize("hasAuthority('LETTERS_READ') and hasAuthority('PAYABLES_READ')")
    public List<Map<String,Object>> payables(){return letters.list("AP");}

    @GetMapping("/receivables/{id}")
    @PreAuthorize("hasAuthority('LETTERS_READ') and hasAuthority('RECEIVABLES_READ')")
    public Map<String,Object> receivable(@PathVariable UUID id){return letters.detail("AR",id);}

    @GetMapping("/payables/{id}")
    @PreAuthorize("hasAuthority('LETTERS_READ') and hasAuthority('PAYABLES_READ')")
    public Map<String,Object> payable(@PathVariable UUID id){return letters.detail("AP",id);}

    @PostMapping("/receivables")
    @PreAuthorize("hasAuthority('LETTERS_WRITE') and hasAuthority('RECEIVABLES_WRITE')")
    public Map<String,Object> createReceivable(@RequestBody FinanceLettersService.CreateInput request,
                                                Authentication auth){
        return letters.create("AR",request,auth.getName());
    }

    @PostMapping("/payables")
    @PreAuthorize("hasAuthority('LETTERS_WRITE') and hasAuthority('PAYABLES_WRITE')")
    public Map<String,Object> createPayable(@RequestBody FinanceLettersService.CreateInput request,
                                             Authentication auth){
        return letters.create("AP",request,auth.getName());
    }

    @PostMapping("/receivables/{id}/accept")
    @PreAuthorize("hasAuthority('LETTERS_WRITE') and hasAuthority('RECEIVABLES_WRITE')")
    public Map<String,Object> acceptReceivable(@PathVariable UUID id,Authentication auth){
        return letters.accept("AR",id,auth.getName());
    }

    @PostMapping("/payables/{id}/accept")
    @PreAuthorize("hasAuthority('LETTERS_WRITE') and hasAuthority('PAYABLES_WRITE')")
    public Map<String,Object> acceptPayable(@PathVariable UUID id,Authentication auth){
        return letters.accept("AP",id,auth.getName());
    }

    @PostMapping("/receivables/{id}/cancel")
    @PreAuthorize("hasAuthority('LETTERS_WRITE') and hasAuthority('RECEIVABLES_WRITE')")
    public Map<String,Object> cancelReceivable(@PathVariable UUID id,
                 @RequestBody FinanceLettersService.CancelInput input,Authentication auth){
        return letters.cancel("AR",id,input,auth.getName());
    }

    @PostMapping("/payables/{id}/cancel")
    @PreAuthorize("hasAuthority('LETTERS_WRITE') and hasAuthority('PAYABLES_WRITE')")
    public Map<String,Object> cancelPayable(@PathVariable UUID id,
                 @RequestBody FinanceLettersService.CancelInput input,Authentication auth){
        return letters.cancel("AP",id,input,auth.getName());
    }

    @PostMapping("/receivables/{id}/renew")
    @PreAuthorize("hasAuthority('LETTERS_WRITE') and hasAuthority('RECEIVABLES_WRITE')")
    public Map<String,Object> renewReceivable(@PathVariable UUID id,
                 @RequestBody FinanceLettersService.RenewInput input,Authentication auth){
        return letters.renew("AR",id,input,auth.getName());
    }

    @PostMapping("/payables/{id}/renew")
    @PreAuthorize("hasAuthority('LETTERS_WRITE') and hasAuthority('PAYABLES_WRITE')")
    public Map<String,Object> renewPayable(@PathVariable UUID id,
                 @RequestBody FinanceLettersService.RenewInput input,Authentication auth){
        return letters.renew("AP",id,input,auth.getName());
    }

    @PostMapping("/receivables/{id}/payments")
    @PreAuthorize("hasAuthority('LETTERS_SETTLE') and hasAuthority('RECEIVABLES_SETTLE') and hasAuthority('TREASURY_WRITE') and hasAuthority('FINANCE_POST')")
    public Map<String,Object> payReceivable(@PathVariable UUID id,
                 @RequestBody FinanceLettersService.PayInput input,Authentication auth){
        return letters.pay("AR",id,input,auth.getName());
    }

    @PostMapping("/payables/{id}/payments")
    @PreAuthorize("hasAuthority('LETTERS_SETTLE') and hasAuthority('PAYABLES_SETTLE') and hasAuthority('TREASURY_WRITE') and hasAuthority('FINANCE_POST')")
    public Map<String,Object> payPayable(@PathVariable UUID id,
                 @RequestBody FinanceLettersService.PayInput input,Authentication auth){
        return letters.pay("AP",id,input,auth.getName());
    }
}

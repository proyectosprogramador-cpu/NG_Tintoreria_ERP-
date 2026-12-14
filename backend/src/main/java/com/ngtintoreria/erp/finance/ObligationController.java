package com.ngtintoreria.erp.finance;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.*;

@RestController
@RequestMapping("/api/finance")
public class ObligationController {
    private final ObligationService service;
    public ObligationController(ObligationService service){this.service=service;}

    @GetMapping("/receivables")
    @PreAuthorize("hasAuthority('RECEIVABLES_READ')")
    public List<Map<String,Object>> receivables(){return service.list("AR");}

    @GetMapping("/receivables/summary")
    @PreAuthorize("hasAuthority('RECEIVABLES_READ')")
    public Map<String,Object> receivablesSummary(){return service.summary("AR");}

    @GetMapping("/receivables/{id}")
    @PreAuthorize("hasAuthority('RECEIVABLES_READ')")
    public Map<String,Object> receivable(@PathVariable UUID id){return service.detail("AR",id);}

    @PostMapping("/receivables")
    @PreAuthorize("hasAuthority('RECEIVABLES_WRITE')")
    public Map<String,Object> createReceivable(@RequestBody ObligationService.CreateInput request,Authentication auth){
        return service.create("AR",request,auth.getName());
    }

    @PostMapping("/receivables/{id}/settlements")
    @PreAuthorize("hasAuthority('RECEIVABLES_SETTLE') and hasAuthority('TREASURY_WRITE') and hasAuthority('FINANCE_POST')")
    public Map<String,Object> receipt(@PathVariable UUID id,@RequestBody ObligationService.SettleInput request,Authentication auth){
        return service.settle("AR",id,request,auth.getName());
    }

    @GetMapping("/payables")
    @PreAuthorize("hasAuthority('PAYABLES_READ')")
    public List<Map<String,Object>> payables(){return service.list("AP");}

    @GetMapping("/payables/summary")
    @PreAuthorize("hasAuthority('PAYABLES_READ')")
    public Map<String,Object> payablesSummary(){return service.summary("AP");}

    @GetMapping("/payables/{id}")
    @PreAuthorize("hasAuthority('PAYABLES_READ')")
    public Map<String,Object> payable(@PathVariable UUID id){return service.detail("AP",id);}

    @PostMapping("/payables")
    @PreAuthorize("hasAuthority('PAYABLES_WRITE')")
    public Map<String,Object> createPayable(@RequestBody ObligationService.CreateInput request,Authentication auth){
        return service.create("AP",request,auth.getName());
    }

    @PostMapping("/payables/{id}/settlements")
    @PreAuthorize("hasAuthority('PAYABLES_SETTLE') and hasAuthority('TREASURY_WRITE') and hasAuthority('FINANCE_POST')")
    public Map<String,Object> payment(@PathVariable UUID id,@RequestBody ObligationService.SettleInput request,Authentication auth){
        return service.settle("AP",id,request,auth.getName());
    }
}

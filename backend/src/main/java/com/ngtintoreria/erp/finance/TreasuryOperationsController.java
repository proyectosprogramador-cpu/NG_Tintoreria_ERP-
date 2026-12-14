package com.ngtintoreria.erp.finance;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/finance/treasury")
public class TreasuryOperationsController {
    private final TreasuryOperationsService service;
    public TreasuryOperationsController(TreasuryOperationsService service){this.service=service;}

    @GetMapping("/transfers")
    @PreAuthorize("hasAuthority('TREASURY_READ')")
    public List<Map<String,Object>> transfers(){return service.transfers();}

    @PostMapping("/transfers")
    @PreAuthorize("hasAuthority('TREASURY_TRANSFER') and hasAuthority('TREASURY_WRITE') and hasAuthority('FINANCE_POST')")
    public Map<String,Object> transfer(@RequestBody TreasuryOperationsService.TransferInput data,Authentication auth){
        return service.transfer(data,auth.getName());
    }

    @GetMapping("/cash-counts")
    @PreAuthorize("hasAuthority('TREASURY_READ')")
    public List<Map<String,Object>> cashCounts(){return service.cashCounts();}

    @PostMapping("/cash-counts")
    @PreAuthorize("hasAuthority('TREASURY_CASH_COUNT') and hasAuthority('TREASURY_WRITE')")
    public Map<String,Object> cashCount(@RequestBody TreasuryOperationsService.CountInput data,Authentication auth){
        return service.recordCashCount(data,auth.getName());
    }
}

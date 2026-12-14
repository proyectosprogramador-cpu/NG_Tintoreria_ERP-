package com.ngtintoreria.erp.finance;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import java.util.*;

@RestController
@RequestMapping("/api/finance")
public class FinanceController {
    private final FinanceService service;
    public FinanceController(FinanceService service){this.service=service;}

    @GetMapping("/accounts")
    @PreAuthorize("hasAuthority('FINANCE_READ')")
    public List<Map<String,Object>> accounts(){return service.accounts();}

    @PostMapping("/accounts")
    @PreAuthorize("hasAuthority('FINANCE_WRITE')")
    public Map<String,Object> account(@RequestBody FinanceService.AccountInput v,Authentication auth){
        return service.createAccount(v,auth.getName());
    }

    @GetMapping("/periods")
    @PreAuthorize("hasAuthority('FINANCE_READ')")
    public List<Map<String,Object>> periods(){return service.periods();}

    @PostMapping("/periods")
    @PreAuthorize("hasAuthority('FINANCE_WRITE')")
    public Map<String,Object> period(@RequestBody FinanceService.PeriodInput v,Authentication auth){
        return service.openPeriod(v,auth.getName());
    }

    @PostMapping("/periods/{id}/close")
    @PreAuthorize("hasAuthority('FINANCE_CLOSE')")
    public Map<String,Object> close(@PathVariable UUID id,Authentication auth){
        return service.closePeriod(id,auth.getName());
    }

    @GetMapping("/entries")
    @PreAuthorize("hasAuthority('FINANCE_READ')")
    public List<Map<String,Object>> entries(){return service.entries();}

    @GetMapping("/entries/{id}")
    @PreAuthorize("hasAuthority('FINANCE_READ')")
    public Map<String,Object> entry(@PathVariable UUID id){return service.entry(id);}

    @PostMapping("/entries")
    @PreAuthorize("hasAuthority('FINANCE_POST')")
    public Map<String,Object> journal(@RequestBody FinanceService.JournalInput v,Authentication auth){
        return service.postJournal(v,auth.getName());
    }

    @GetMapping("/trial-balance")
    @PreAuthorize("hasAuthority('FINANCE_READ')")
    public List<Map<String,Object>> trialBalance(){return service.trialBalance();}

    @GetMapping("/wallets")
    @PreAuthorize("hasAuthority('TREASURY_READ')")
    public List<Map<String,Object>> wallets(){return service.wallets();}

    @PostMapping("/wallets")
    @PreAuthorize("hasAuthority('TREASURY_WRITE')")
    public Map<String,Object> wallet(@RequestBody FinanceService.WalletInput v,Authentication auth){
        return service.createWallet(v,auth.getName());
    }

    @GetMapping("/movements")
    @PreAuthorize("hasAuthority('TREASURY_READ')")
    public List<Map<String,Object>> movements(){return service.movements();}

    @PostMapping("/movements")
    @PreAuthorize("hasAuthority('TREASURY_WRITE')")
    public Map<String,Object> movement(@RequestBody FinanceService.MovementInput v,Authentication auth){
        // El prefijo ARAP es exclusivo del módulo de aplicación CxC/CxP.
        // Evita que un movimiento manual se reutilice como pago de una obligación.
        if(v!=null&&v.externalKey()!=null&&
            (v.externalKey().startsWith("ARAP:")||v.externalKey().startsWith("TRF:")))
            throw new IllegalArgumentException("La clave de operación está reservada para Cuentas por Cobrar/Pagar");
        return service.recordMovement(v,auth.getName());
    }
}

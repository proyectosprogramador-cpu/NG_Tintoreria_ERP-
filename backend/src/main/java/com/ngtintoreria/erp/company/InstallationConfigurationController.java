package com.ngtintoreria.erp.company;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/** Solo configuración de la empresa instalada. Nunca habilita SUNAT ni Planillas. */
@RestController
@RequestMapping("/api/company/installation")
public class InstallationConfigurationController {
    private final InstallationConfigurationService service;

    public InstallationConfigurationController(InstallationConfigurationService service){
        this.service=service;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('COMPANY_CONFIG_READ')")
    public Map<String,Object> profile(){return service.configuration();}

    @GetMapping("/readiness")
    @PreAuthorize("hasAuthority('COMPANY_CONFIG_READ')")
    public Map<String,Object> readiness(){return service.readiness();}

    @GetMapping("/history")
    @PreAuthorize("hasAuthority('COMPANY_CONFIG_READ')")
    public List<Map<String,Object>> history(){return service.history();}

    @PutMapping
    @PreAuthorize("hasAuthority('COMPANY_CONFIG_WRITE')")
    public Map<String,Object> update(@RequestBody InstallationConfigurationService.SettingsInput input,
                                     Authentication auth){
        return service.update(input,auth.getName());
    }

    @PostMapping("/request-review")
    @PreAuthorize("hasAuthority('COMPANY_CONFIG_REVIEW')")
    public Map<String,Object> review(@RequestBody InstallationConfigurationService.ReviewInput input,
                                     Authentication auth){
        return service.requestReview(input,auth.getName());
    }
}

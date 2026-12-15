package com.ngtintoreria.erp.hr;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/hr")
public class PersonnelController {
    private final PersonnelService service;
    public PersonnelController(PersonnelService service){this.service=service;}

    @GetMapping("/positions")
    @PreAuthorize("hasAuthority('HR_READ')")
    public List<Map<String,Object>> positions(){return service.positions();}

    @PostMapping("/positions")
    @PreAuthorize("hasAuthority('HR_WRITE')")
    public Map<String,Object> addPosition(@RequestBody PersonnelService.PositionInput input,Authentication a){
        return service.createPosition(input,a.getName());
    }

    @GetMapping("/employees")
    @PreAuthorize("hasAuthority('HR_READ')")
    public List<Map<String,Object>> employees(){return service.employees();}

    @PostMapping("/employees")
    @PreAuthorize("hasAuthority('HR_WRITE')")
    public Map<String,Object> addEmployee(@RequestBody PersonnelService.EmployeeInput input,Authentication a){
        return service.createEmployee(input,a.getName());
    }

    @PostMapping("/employees/{id}/deactivate")
    @PreAuthorize("hasAuthority('HR_WRITE')")
    public Map<String,Object> deactivate(@PathVariable UUID id,Authentication a){
        return service.deactivateEmployee(id,a.getName());
    }

    @GetMapping("/shifts")
    @PreAuthorize("hasAuthority('HR_READ')")
    public List<Map<String,Object>> shifts(){return service.shifts();}

    @PostMapping("/shifts")
    @PreAuthorize("hasAuthority('HR_WRITE')")
    public Map<String,Object> addShift(@RequestBody PersonnelService.ShiftInput input,Authentication a){
        return service.createShift(input,a.getName());
    }

    @GetMapping("/contracts")
    @PreAuthorize("hasAuthority('HR_READ')")
    public List<Map<String,Object>> contracts(){return service.contracts();}

    @PostMapping("/contracts")
    @PreAuthorize("hasAuthority('HR_WRITE')")
    public Map<String,Object> addContract(@RequestBody PersonnelService.ContractInput input,Authentication a){
        return service.createContract(input,a.getName());
    }

    @PostMapping("/contracts/{id}/close")
    @PreAuthorize("hasAuthority('HR_WRITE')")
    public Map<String,Object> closeContract(@PathVariable UUID id,Authentication a){
        return service.closeContract(id,a.getName());
    }

    @GetMapping("/attendance")
    @PreAuthorize("hasAuthority('HR_READ')")
    public List<Map<String,Object>> attendance(@RequestParam(required=false) LocalDate from,
                                               @RequestParam(required=false) LocalDate to){
        return service.attendance(from,to);
    }

    @PostMapping("/attendance")
    @PreAuthorize("hasAuthority('HR_ATTENDANCE_WRITE')")
    public Map<String,Object> attendance(@RequestBody PersonnelService.AttendanceInput input,Authentication a){
        return service.recordAttendance(input,a.getName());
    }

    @GetMapping("/incidents")
    @PreAuthorize("hasAuthority('HR_READ')")
    public List<Map<String,Object>> incidents(@RequestParam(required=false) LocalDate from,
                                              @RequestParam(required=false) LocalDate to){
        return service.incidents(from,to);
    }

    @PostMapping("/incidents")
    @PreAuthorize("hasAuthority('HR_INCIDENT_WRITE')")
    public Map<String,Object> report(@RequestBody PersonnelService.IncidentInput input,Authentication a){
        return service.reportIncident(input,a.getName());
    }

    @PostMapping("/incidents/{id}/review")
    @PreAuthorize("hasAuthority('HR_INCIDENT_REVIEW')")
    public Map<String,Object> review(@PathVariable UUID id,
                  @RequestBody PersonnelService.IncidentReviewInput input,Authentication a){
        return service.reviewIncident(id,input,a.getName());
    }
}

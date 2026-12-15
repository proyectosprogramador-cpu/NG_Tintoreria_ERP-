package com.ngtintoreria.erp.hr;

import com.ngtintoreria.erp.audit.AuditService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.*;

/**
 * Gestión de personal de una instalación empresarial (single-company).
 * No calcula sueldos, impuestos, aportes, beneficios, ni crea planillas.
 */
@Service
public class PersonnelService {
    private final JdbcTemplate db;
    private final AuditService audit;
    public PersonnelService(JdbcTemplate db, AuditService audit){this.db=db;this.audit=audit;}

    public record PositionInput(String code,String name,String area){}
    public record EmployeeInput(String documentType,String documentNumber,String firstNames,
                                String lastNames,UUID positionId,LocalDate hireDate,
                                String contactEmail,String emergencyContact,String notes){}
    public record ShiftInput(String code,String name,LocalTime startTime,LocalTime endTime,Integer breakMinutes){}
    public record ContractInput(UUID employeeId,LocalDate startDate,LocalDate endDate,
                                String contractType,UUID shiftId,String notes){}
    public record AttendanceInput(UUID employeeId,LocalDate date,UUID shiftId,
                                  String status,LocalTime checkIn,LocalTime checkOut,String notes){}
    public record IncidentInput(UUID employeeId,LocalDate date,String type,Integer minutes,String description){}
    public record IncidentReviewInput(String decision,String note){}

    private static String required(String raw,String label,int min,int max){
        String s=raw==null?"":raw.trim();
        if(s.length()<min||s.length()>max)
            throw new IllegalArgumentException(label+" requiere "+min+"–"+max+" caracteres");
        return s;
    }
    private static String optional(String s,int max,String label){
        if(s==null||s.isBlank())return null;
        if(s.trim().length()>max)throw new IllegalArgumentException(label+" demasiado largo");
        return s.trim();
    }
    private static String allowed(String s,String label,Set<String> choices){
        String v=required(s,label,2,30).toUpperCase(Locale.ROOT);
        if(!choices.contains(v))throw new IllegalArgumentException(label+" inválido");
        return v;
    }
    private static LocalDate date(LocalDate d,String name){
        if(d==null)throw new IllegalArgumentException("Indique "+name);
        if(d.isBefore(LocalDate.of(1990,1,1))||d.isAfter(LocalDate.now().plusYears(2)))
            throw new IllegalArgumentException(name+" fuera del intervalo permitido");
        return d;
    }
    private static String code(String input){
        String out=required(input,"Código",2,30).toUpperCase(Locale.ROOT);
        if(!out.matches("[A-Z0-9_-]{2,30}"))
            throw new IllegalArgumentException("El código solo admite letras, números, guion y guion bajo");
        return out;
    }
    private Map<String,Object> employee(UUID id, boolean lock){
        List<Map<String,Object>> employees=db.queryForList(
            "select * from hr_employees where id=?"+(lock?" for update":""),id);
        if(employees.isEmpty())throw new NoSuchElementException("Trabajador inexistente");
        return employees.get(0);
    }
    private void activeEmployee(UUID id){
        if(id==null||!"ACTIVE".equals(employee(id,false).get("status")))
            throw new IllegalArgumentException("Seleccione un trabajador activo");
    }
    private void activePosition(UUID id){
        if(id==null||!Boolean.TRUE.equals(db.queryForObject(
             "select coalesce((select active from hr_positions where id=?),false)",Boolean.class,id)))
            throw new IllegalArgumentException("Seleccione un cargo activo");
    }
    private void activeShift(UUID id){
        if(id!=null&&!Boolean.TRUE.equals(db.queryForObject(
             "select coalesce((select active from hr_shifts where id=?),false)",Boolean.class,id)))
            throw new IllegalArgumentException("Seleccione un turno activo");
    }

    public List<Map<String,Object>> positions(){
        return db.queryForList("select * from hr_positions order by name limit 300");
    }
    public List<Map<String,Object>> employees(){
        return db.queryForList("""
            select e.id,e.employee_number,e.document_type,e.document_number,
              e.first_names,e.last_names,e.position_id,p.name position_name,p.area,
              e.hire_date,e.status,e.contact_email,e.emergency_contact,e.notes,e.created_at
            from hr_employees e join hr_positions p on p.id=e.position_id
            order by e.employee_number desc limit 400
            """);
    }
    public List<Map<String,Object>> shifts(){
        return db.queryForList("select * from hr_shifts order by code limit 300");
    }
    public List<Map<String,Object>> contracts(){
        return db.queryForList("""
            select c.*,e.employee_number,e.first_names,e.last_names,
                   s.name shift_name
            from hr_contracts c
            join hr_employees e on e.id=c.employee_id
            left join hr_shifts s on s.id=c.shift_id
            order by c.created_at desc limit 400
            """);
    }
    public List<Map<String,Object>> attendance(LocalDate from,LocalDate to){
        LocalDate first=from==null?LocalDate.now().minusDays(30):date(from,"inicio");
        LocalDate last=to==null?LocalDate.now():date(to,"fin");
        if(last.isBefore(first)||last.isAfter(first.plusDays(93)))
            throw new IllegalArgumentException("Seleccione un rango máximo de 93 días");
        return db.queryForList("""
            select a.*,e.employee_number,e.first_names,e.last_names,s.name shift_name
            from hr_attendance a join hr_employees e on e.id=a.employee_id
            left join hr_shifts s on s.id=a.shift_id
            where a.work_date between ? and ?
            order by a.work_date desc,e.employee_number limit 1000
            """,first,last);
    }
    public List<Map<String,Object>> incidents(LocalDate from,LocalDate to){
        LocalDate first=from==null?LocalDate.now().minusDays(30):date(from,"inicio");
        LocalDate last=to==null?LocalDate.now():date(to,"fin");
        if(last.isBefore(first)||last.isAfter(first.plusDays(93)))
            throw new IllegalArgumentException("Seleccione un rango máximo de 93 días");
        return db.queryForList("""
            select i.*,e.employee_number,e.first_names,e.last_names
            from hr_incidents i join hr_employees e on e.id=i.employee_id
            where i.incident_date between ? and ?
            order by i.incident_date desc,i.created_at desc limit 1000
            """,first,last);
    }

    @Transactional
    public Map<String,Object> createPosition(PositionInput input,String actor){
        if(input==null)throw new IllegalArgumentException("Complete los datos del cargo");
        String c=code(input.code()),n=required(input.name(),"Nombre",3,120),a=required(input.area(),"Área",2,90);
        UUID id=db.queryForObject("""
            insert into hr_positions(code,name,area,created_by)
            values(?,?,?,?) returning id
            """,UUID.class,c,n,a,actor);
        audit.recordAs(actor,"CREATE","HR_POSITION",id.toString(),c,true);
        return db.queryForMap("select * from hr_positions where id=?",id);
    }
    @Transactional
    public Map<String,Object> createEmployee(EmployeeInput input,String actor){
        if(input==null)throw new IllegalArgumentException("Complete la ficha del trabajador");
        String kind=allowed(input.documentType(),"Tipo de documento",
            Set.of("DNI","CE","PASSPORT","OTHER"));
        String document=required(input.documentNumber(),"Documento",5,30).toUpperCase(Locale.ROOT);
        if("DNI".equals(kind)&&!document.matches("[0-9]{8}"))
            throw new IllegalArgumentException("El DNI debe contener ocho dígitos");
        String first=required(input.firstNames(),"Nombres",2,120);
        String last=required(input.lastNames(),"Apellidos",2,120);
        activePosition(input.positionId());
        LocalDate hire=date(input.hireDate(),"fecha de ingreso");
        String email=optional(input.contactEmail(),160,"Email");
        if(email!=null&&(!email.matches("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$")))
            throw new IllegalArgumentException("Correo electrónico inválido");
        String emergency=optional(input.emergencyContact(),160,"Contacto de emergencia");
        String notes=optional(input.notes(),500,"Observaciones");
        Long next=db.queryForObject("select nextval('hr_employee_seq')",Long.class);
        String number="EMP-"+String.format(Locale.ROOT,"%06d",next);
        UUID id=db.queryForObject("""
            insert into hr_employees(employee_number,document_type,document_number,
              first_names,last_names,position_id,hire_date,contact_email,emergency_contact,
              notes,created_by)
            values(?,?,?,?,?,?,?,?,?,?,?) returning id
            """,UUID.class,number,kind,document,first,last,input.positionId(),
            hire,email,emergency,notes,actor);
        audit.recordAs(actor,"CREATE","HR_EMPLOYEE",id.toString(),number,true);
        return db.queryForMap("select * from hr_employees where id=?",id);
    }
    @Transactional
    public Map<String,Object> deactivateEmployee(UUID id,String actor){
        Map<String,Object> current=employee(id,true);
        if("INACTIVE".equals(current.get("status")))return current;
        Long contracts=db.queryForObject(
            "select count(*) from hr_contracts where employee_id=? and status='ACTIVE'",Long.class,id);
        if(contracts!=null&&contracts>0)
            throw new IllegalArgumentException("Cierre primero el contrato activo del trabajador");
        db.update("update hr_employees set status='INACTIVE',updated_by=?,updated_at=now() where id=?",actor,id);
        audit.recordAs(actor,"DEACTIVATE","HR_EMPLOYEE",id.toString(),
            String.valueOf(current.get("employee_number")),true);
        return employee(id,false);
    }
    @Transactional
    public Map<String,Object> createShift(ShiftInput input,String actor){
        if(input==null||input.startTime()==null||input.endTime()==null
            ||input.startTime().equals(input.endTime()))
            throw new IllegalArgumentException("El turno requiere horas distintas de inicio y fin");
        String c=code(input.code()),n=required(input.name(),"Turno",2,120);
        int breakMinutes=input.breakMinutes()==null?0:input.breakMinutes();
        if(breakMinutes<0||breakMinutes>240)throw new IllegalArgumentException("Descanso fuera de rango");
        UUID id=db.queryForObject("""
            insert into hr_shifts(code,name,start_time,end_time,break_minutes,created_by)
            values(?,?,?,?,?,?) returning id
            """,UUID.class,c,n,input.startTime(),input.endTime(),breakMinutes,actor);
        audit.recordAs(actor,"CREATE","HR_SHIFT",id.toString(),c,true);
        return db.queryForMap("select * from hr_shifts where id=?",id);
    }
    @Transactional
    public Map<String,Object> createContract(ContractInput input,String actor){
        if(input==null||input.employeeId()==null)
            throw new IllegalArgumentException("Seleccione trabajador para el contrato");
        Map<String,Object> employee=employee(input.employeeId(),true);
        if(!"ACTIVE".equals(employee.get("status")))
            throw new IllegalArgumentException("El trabajador está inactivo");
        String kind=allowed(input.contractType(),"Tipo de contrato",
            Set.of("INDEFINITE","FIXED_TERM","PART_TIME","OTHER"));
        LocalDate start=date(input.startDate(),"inicio del contrato");
        if(start.isBefore(LocalDate.parse(String.valueOf(employee.get("hire_date")))))
            throw new IllegalArgumentException("Contrato anterior al ingreso del trabajador");
        LocalDate end=input.endDate()==null?null:date(input.endDate(),"fin de contrato");
        if(end!=null&&end.isBefore(start))
            throw new IllegalArgumentException("Fin de contrato anterior al inicio");
        activeShift(input.shiftId());
        String notes=optional(input.notes(),500,"Observaciones");
        Long count=db.queryForObject(
           "select count(*) from hr_contracts where employee_id=? and status='ACTIVE'",Long.class,input.employeeId());
        if(count!=null&&count>0)
            throw new IllegalArgumentException("El trabajador ya tiene un contrato activo");
        Long next=db.queryForObject("select nextval('hr_contract_seq')",Long.class);
        String number="CTR-"+String.format(Locale.ROOT,"%06d",next);
        UUID id=db.queryForObject("""
            insert into hr_contracts(contract_number,employee_id,start_date,end_date,
              contract_type,shift_id,notes,created_by) values(?,?,?,?,?,?,?,?) returning id
            """,UUID.class,number,input.employeeId(),start,end,kind,input.shiftId(),notes,actor);
        audit.recordAs(actor,"CREATE","HR_CONTRACT",id.toString(),number,true);
        return db.queryForMap("select * from hr_contracts where id=?",id);
    }
    @Transactional
    public Map<String,Object> closeContract(UUID id,String actor){
        List<Map<String,Object>> rows=db.queryForList(
           "select * from hr_contracts where id=? for update",id);
        if(rows.isEmpty())throw new NoSuchElementException("Contrato no encontrado");
        Map<String,Object> contract=rows.get(0);
        if("CLOSED".equals(contract.get("status")))return contract;
        db.update("""
            update hr_contracts set status='CLOSED',closed_by=?,closed_at=now()
            where id=? and status='ACTIVE'
            """,actor,id);
        audit.recordAs(actor,"CLOSE","HR_CONTRACT",id.toString(),
            String.valueOf(contract.get("contract_number")),true);
        return db.queryForMap("select * from hr_contracts where id=?",id);
    }
    @Transactional
    public Map<String,Object> recordAttendance(AttendanceInput input,String actor){
        if(input==null)throw new IllegalArgumentException("Complete la asistencia");
        activeEmployee(input.employeeId());
        LocalDate day=date(input.date(),"fecha de asistencia");
        String status=allowed(input.status(),"Estado de asistencia",
            Set.of("PRESENT","ABSENT","LEAVE","REST"));
        activeShift(input.shiftId());
        if("PRESENT".equals(status)&&input.checkIn()==null)
            throw new IllegalArgumentException("Asistencia presente exige hora de ingreso");
        if(!"PRESENT".equals(status)&&(input.checkIn()!=null||input.checkOut()!=null))
            throw new IllegalArgumentException("Ausencias, licencias y descanso no registran marcación");
        if(input.checkOut()!=null&&input.checkIn()==null)
            throw new IllegalArgumentException("Indique la entrada antes de la salida");
        String notes=optional(input.notes(),500,"Observaciones");
        // A second request for the day fails via UNIQUE(employee_id,work_date).
        UUID id=db.queryForObject("""
            insert into hr_attendance(employee_id,work_date,shift_id,attendance_status,
               check_in,check_out,notes,created_by)
            values(?,?,?,?,?,?,?,?) returning id
            """,UUID.class,input.employeeId(),day,input.shiftId(),status,
            input.checkIn(),input.checkOut(),notes,actor);
        audit.recordAs(actor,"RECORD","HR_ATTENDANCE",id.toString(),status+" · "+day,true);
        return db.queryForMap("select * from hr_attendance where id=?",id);
    }
    @Transactional
    public Map<String,Object> reportIncident(IncidentInput input,String actor){
        if(input==null)throw new IllegalArgumentException("Complete la incidencia");
        activeEmployee(input.employeeId());
        LocalDate day=date(input.date(),"fecha de incidencia");
        String type=allowed(input.type(),"Tipo de incidencia",
             Set.of("LATE","ABSENCE","PERMISSION","VACATION","OVERTIME","OTHER"));
        if(input.minutes()!=null&&(input.minutes()<0||input.minutes()>1440))
            throw new IllegalArgumentException("Minutos fuera de rango");
        String description=required(input.description(),"Detalle de incidencia",10,500);
        UUID id=db.queryForObject("""
            insert into hr_incidents(employee_id,incident_date,incident_type,minutes,
                description,created_by) values(?,?,?,?,?,?) returning id
            """,UUID.class,input.employeeId(),day,type,input.minutes(),description,actor);
        audit.recordAs(actor,"REPORT","HR_INCIDENT",id.toString(),type+" · "+day,true);
        return db.queryForMap("select * from hr_incidents where id=?",id);
    }
    @Transactional
    public Map<String,Object> reviewIncident(UUID id,IncidentReviewInput input,String actor){
        if(input==null)throw new IllegalArgumentException("Seleccione decisión");
        String decision=allowed(input.decision(),"Decisión",Set.of("APPROVED","REJECTED"));
        String note=required(input.note(),"Sustento de la revisión",10,500);
        List<Map<String,Object>> rows=db.queryForList(
            "select * from hr_incidents where id=? for update",id);
        if(rows.isEmpty())throw new NoSuchElementException("Incidencia no encontrada");
        if(!"REPORTED".equals(rows.get(0).get("status")))
            throw new IllegalArgumentException("La incidencia ya fue revisada; no puede modificarse");
        db.update("""
            update hr_incidents set status=?,review_note=?,reviewed_by=?,reviewed_at=now()
            where id=? and status='REPORTED'
            """,decision,note,actor,id);
        audit.recordAs(actor,"REVIEW","HR_INCIDENT",id.toString(),decision,true);
        return db.queryForMap("select * from hr_incidents where id=?",id);
    }
}

-- V39: Personal y asistencia, exclusivamente operativo. No calcula planillas
-- ni CTS, ESSALUD, AFP/ONP, IR, gratificaciones u obligaciones tributarias.
-- La instalación sigue siendo de UNA sola empresa; no se habilita multi-tenant.
CREATE SEQUENCE hr_employee_seq START WITH 1;
CREATE SEQUENCE hr_contract_seq START WITH 1;

CREATE TABLE hr_positions (
 id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
 code varchar(30) NOT NULL UNIQUE CHECK(length(btrim(code))>=2),
 name varchar(120) NOT NULL CHECK(length(btrim(name))>=3),
 area varchar(90) NOT NULL,
 active boolean NOT NULL DEFAULT true,
 created_by varchar(160) NOT NULL,
 created_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE hr_employees (
 id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
 employee_number varchar(40) NOT NULL UNIQUE,
 document_type varchar(20) NOT NULL CHECK(document_type IN ('DNI','CE','PASSPORT','OTHER')),
 document_number varchar(30) NOT NULL,
 first_names varchar(120) NOT NULL,
 last_names varchar(120) NOT NULL,
 position_id uuid NOT NULL REFERENCES hr_positions(id) ON DELETE RESTRICT,
 hire_date date NOT NULL,
 status varchar(20) NOT NULL DEFAULT 'ACTIVE' CHECK(status IN ('ACTIVE','INACTIVE')),
 contact_email varchar(160),
 emergency_contact varchar(160),
 notes varchar(500),
 created_by varchar(160) NOT NULL,
 created_at timestamptz NOT NULL DEFAULT now(),
 updated_by varchar(160),
 updated_at timestamptz NOT NULL DEFAULT now(),
 UNIQUE(document_type,document_number),
 CHECK(length(btrim(document_number))>=5),
 CHECK(length(btrim(first_names))>=2),
 CHECK(length(btrim(last_names))>=2)
);
CREATE INDEX idx_hr_employees_position ON hr_employees(position_id,status);

CREATE TABLE hr_shifts (
 id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
 code varchar(30) NOT NULL UNIQUE,
 name varchar(120) NOT NULL,
 start_time time NOT NULL,
 end_time time NOT NULL,
 break_minutes integer NOT NULL DEFAULT 0 CHECK(break_minutes BETWEEN 0 AND 240),
 active boolean NOT NULL DEFAULT true,
 created_by varchar(160) NOT NULL,
 created_at timestamptz NOT NULL DEFAULT now(),
 CHECK(start_time<>end_time)
);
CREATE TABLE hr_contracts (
 id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
 contract_number varchar(40) NOT NULL UNIQUE,
 employee_id uuid NOT NULL REFERENCES hr_employees(id) ON DELETE RESTRICT,
 start_date date NOT NULL,
 end_date date,
 contract_type varchar(30) NOT NULL CHECK(contract_type IN
     ('INDEFINITE','FIXED_TERM','PART_TIME','OTHER')),
 status varchar(12) NOT NULL DEFAULT 'ACTIVE' CHECK(status IN ('ACTIVE','CLOSED')),
 shift_id uuid REFERENCES hr_shifts(id) ON DELETE RESTRICT,
 notes varchar(500),
 created_by varchar(160) NOT NULL,
 created_at timestamptz NOT NULL DEFAULT now(),
 closed_by varchar(160),
 closed_at timestamptz,
 CHECK(end_date IS NULL OR end_date>=start_date)
);
-- En esta fase solo se registra un contrato vigente por trabajador; los
-- contratos históricos se conservan sin borrar ni cambiar su período.
CREATE UNIQUE INDEX uq_hr_active_contract ON hr_contracts(employee_id)
 WHERE status='ACTIVE';

CREATE TABLE hr_attendance (
 id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
 employee_id uuid NOT NULL REFERENCES hr_employees(id) ON DELETE RESTRICT,
 work_date date NOT NULL,
 shift_id uuid REFERENCES hr_shifts(id) ON DELETE RESTRICT,
 attendance_status varchar(20) NOT NULL CHECK(attendance_status IN ('PRESENT','ABSENT','LEAVE','REST')),
 check_in time, check_out time,
 notes varchar(500),
 created_by varchar(160) NOT NULL,
 created_at timestamptz NOT NULL DEFAULT now(),
 UNIQUE(employee_id,work_date),
 CHECK(attendance_status<>'PRESENT' OR check_in IS NOT NULL),
 CHECK(check_out IS NULL OR check_in IS NOT NULL)
);
CREATE INDEX idx_hr_attendance_date ON hr_attendance(work_date,employee_id);

CREATE TABLE hr_incidents (
 id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
 employee_id uuid NOT NULL REFERENCES hr_employees(id) ON DELETE RESTRICT,
 incident_date date NOT NULL,
 incident_type varchar(25) NOT NULL CHECK(incident_type IN
  ('LATE','ABSENCE','PERMISSION','VACATION','OVERTIME','OTHER')),
 minutes integer CHECK(minutes BETWEEN 0 AND 1440),
 description varchar(500) NOT NULL CHECK(length(btrim(description))>=10),
 status varchar(20) NOT NULL DEFAULT 'REPORTED'
   CHECK(status IN ('REPORTED','APPROVED','REJECTED')),
 created_by varchar(160) NOT NULL,
 created_at timestamptz NOT NULL DEFAULT now(),
 reviewed_by varchar(160),
 reviewed_at timestamptz,
 review_note varchar(500)
);
CREATE INDEX idx_hr_incidents_date ON hr_incidents(incident_date,employee_id,status);

INSERT INTO roles(code,name) VALUES ('HR','Recursos Humanos') ON CONFLICT(code) DO NOTHING;
INSERT INTO permissions(code,name) VALUES
 ('HR_READ','Consultar fichas de personal y asistencia'),
 ('HR_WRITE','Registrar personal, cargos, contratos y turnos'),
 ('HR_ATTENDANCE_WRITE','Registrar asistencia del personal'),
 ('HR_INCIDENT_WRITE','Registrar incidencias laborales'),
 ('HR_INCIDENT_REVIEW','Revisar y aprobar incidencias')
ON CONFLICT(code) DO NOTHING;
INSERT INTO role_permissions(role_id,permission_id)
 SELECT r.id,p.id FROM roles r JOIN permissions p ON p.code IN
 ('HR_READ','HR_WRITE','HR_ATTENDANCE_WRITE','HR_INCIDENT_WRITE','HR_INCIDENT_REVIEW')
 WHERE r.code IN ('ADMIN','HR') ON CONFLICT DO NOTHING;

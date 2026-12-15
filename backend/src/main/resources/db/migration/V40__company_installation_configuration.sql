-- V40. Single-company installation configuration; NOT a multi-tenant schema.
-- No tax/payroll calculation or external fiscal activation can be enabled here.
CREATE TABLE erp_installation_configuration (
 id smallint PRIMARY KEY DEFAULT 1 CHECK(id=1),
 installation_key varchar(40) NOT NULL UNIQUE DEFAULT 'DEFAULT-INSTALLATION'
     CHECK(installation_key ~ '^[A-Z0-9_-]{4,40}$'),
 tax_regime varchar(16) NOT NULL DEFAULT 'UNCONFIRMED'
     CHECK(tax_regime IN ('UNCONFIRMED','RMT','GENERAL','RER','OTHER')),
 labor_regime varchar(16) NOT NULL DEFAULT 'UNCONFIRMED'
     CHECK(labor_regime IN ('UNCONFIRMED','GENERAL','MICRO','SMALL','OTHER')),
 accounting_plan varchar(20) NOT NULL DEFAULT 'UNCONFIRMED'
     CHECK(accounting_plan IN ('UNCONFIRMED','PCGE','CUSTOM')),
 tax_evidence_reference varchar(160),
 labor_evidence_reference varchar(160),
 opening_balances_reference varchar(160),
 configuration_notes varchar(500),
 review_status varchar(25) NOT NULL DEFAULT 'DRAFT'
     CHECK(review_status IN ('DRAFT','REVIEW_REQUESTED')),
 review_requested_by varchar(160),
 review_requested_at timestamptz,
 module_activation_status varchar(20) NOT NULL DEFAULT 'LOCKED'
     CHECK(module_activation_status='LOCKED'),
 tenant_mode varchar(32) NOT NULL DEFAULT 'SINGLE_COMPANY'
     CHECK(tenant_mode='SINGLE_COMPANY'),
 fiscal_issuance_status varchar(20) NOT NULL DEFAULT 'DISABLED'
     CHECK(fiscal_issuance_status='DISABLED'),
 payroll_calculation_status varchar(20) NOT NULL DEFAULT 'DISABLED'
     CHECK(payroll_calculation_status='DISABLED'),
 version integer NOT NULL DEFAULT 1 CHECK(version>0),
 updated_by varchar(160) NOT NULL DEFAULT 'SYSTEM',
 updated_at timestamptz NOT NULL DEFAULT now()
);
INSERT INTO erp_installation_configuration(id) VALUES (1);

CREATE TABLE erp_configuration_history(
 id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
 version integer NOT NULL UNIQUE,
 actor varchar(160) NOT NULL,
 event varchar(40) NOT NULL CHECK(event IN ('UPDATE','REQUEST_REVIEW')),
 installation_key varchar(40) NOT NULL,
 tax_regime varchar(16) NOT NULL,
 labor_regime varchar(16) NOT NULL,
 accounting_plan varchar(20) NOT NULL,
 review_status varchar(25) NOT NULL,
 created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX idx_erp_config_history_created ON erp_configuration_history(created_at DESC);

INSERT INTO permissions(code,name) VALUES
 ('COMPANY_CONFIG_READ','Consultar parámetros empresariales internos'),
 ('COMPANY_CONFIG_WRITE','Editar configuración de la instalación'),
 ('COMPANY_CONFIG_REVIEW','Solicitar revisión del perfil empresarial')
ON CONFLICT(code) DO NOTHING;

INSERT INTO role_permissions(role_id,permission_id)
SELECT r.id,p.id FROM roles r JOIN permissions p ON p.code IN
 ('COMPANY_CONFIG_READ','COMPANY_CONFIG_WRITE','COMPANY_CONFIG_REVIEW')
WHERE r.code='ADMIN'
ON CONFLICT DO NOTHING;

-- V38: Letras internas por cobrar/pagar vinculadas al auxiliar financiero.
-- No emite títulos valores ni documentos fiscales ante SUNAT.
-- Las letras no crean un segundo asiento de devengo ni otra deuda contable.
CREATE SEQUENCE fin_letter_seq START WITH 1;

CREATE TABLE fin_letters (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  letter_number varchar(40) NOT NULL UNIQUE,
  request_key varchar(80) NOT NULL UNIQUE,
  side varchar(2) NOT NULL CHECK (side IN ('AR','AP')),
  obligation_id uuid NOT NULL REFERENCES fin_obligations(id) ON DELETE RESTRICT,
  previous_letter_id uuid UNIQUE REFERENCES fin_letters(id) ON DELETE RESTRICT,
  issue_date date NOT NULL,
  due_date date NOT NULL,
  principal numeric(18,2) NOT NULL CHECK (principal>0),
  applied numeric(18,2) NOT NULL DEFAULT 0 CHECK (applied>=0 AND applied<=principal),
  status varchar(12) NOT NULL DEFAULT 'REGISTERED'
    CHECK (status IN ('REGISTERED','ACCEPTED','CANCELLED','RENEWED')),
  notes varchar(500),
  accepted_by varchar(160),
  accepted_at timestamptz,
  cancel_reason varchar(500),
  cancelled_by varchar(160),
  cancelled_at timestamptz,
  renew_reason varchar(500),
  renewed_by varchar(160),
  renewed_at timestamptz,
  created_by varchar(160) NOT NULL,
  created_at timestamptz NOT NULL DEFAULT now(),
  CHECK(due_date>=issue_date)
);
CREATE INDEX idx_fin_letters_obligation ON fin_letters(obligation_id,status,due_date);
CREATE INDEX idx_fin_letters_due ON fin_letters(side,due_date);

CREATE TABLE fin_letter_payments (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  letter_id uuid NOT NULL REFERENCES fin_letters(id) ON DELETE RESTRICT,
  allocation_id uuid NOT NULL UNIQUE REFERENCES fin_allocations(id) ON DELETE RESTRICT,
  amount numeric(18,2) NOT NULL CHECK(amount>0),
  request_key varchar(70) NOT NULL UNIQUE,
  compensation_id uuid UNIQUE REFERENCES fin_allocation_compensations(id) ON DELETE RESTRICT,
  created_by varchar(160) NOT NULL,
  created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX idx_fin_letter_payments_letter ON fin_letter_payments(letter_id,created_at);

INSERT INTO permissions(code,name) VALUES
  ('LETTERS_READ','Consultar letras internas por cobrar y pagar'),
  ('LETTERS_WRITE','Registrar, aceptar, renovar o cancelar letras internas'),
  ('LETTERS_SETTLE','Aplicar cobros y pagos a letras internas')
ON CONFLICT(code) DO NOTHING;
INSERT INTO role_permissions(role_id,permission_id)
 SELECT r.id,p.id FROM roles r JOIN permissions p
 ON p.code IN ('LETTERS_READ','LETTERS_WRITE','LETTERS_SETTLE')
 WHERE r.code IN ('FINANCE','ADMIN')
ON CONFLICT DO NOTHING;

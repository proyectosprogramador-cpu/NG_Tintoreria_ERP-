-- V35: reversión auditada de asientos manuales; no altera los asientos originales.
-- Asientos originados por caja, banco, CxC/CxP o transferencias exigen su
-- propio flujo de corrección para preservar los saldos de sus auxiliares.
CREATE TABLE fin_entry_reversals (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  original_entry_id uuid NOT NULL UNIQUE REFERENCES fin_entries(id) ON DELETE RESTRICT,
  reversal_entry_id uuid NOT NULL UNIQUE REFERENCES fin_entries(id) ON DELETE RESTRICT,
  reversal_date date NOT NULL,
  reason varchar(500) NOT NULL CHECK (length(btrim(reason)) >= 10),
  created_by varchar(160) NOT NULL,
  created_at timestamptz NOT NULL DEFAULT now(),
  CHECK (original_entry_id <> reversal_entry_id)
);
CREATE INDEX idx_fin_reversals_date ON fin_entry_reversals(reversal_date DESC);

INSERT INTO permissions(code,name)
VALUES ('FINANCE_REVERSE','Revertir asientos manuales con auditoría y aprobación')
ON CONFLICT(code) DO NOTHING;

INSERT INTO role_permissions(role_id,permission_id)
SELECT r.id,p.id FROM roles r JOIN permissions p ON p.code='FINANCE_REVERSE'
WHERE r.code IN ('FINANCE','ADMIN')
ON CONFLICT DO NOTHING;

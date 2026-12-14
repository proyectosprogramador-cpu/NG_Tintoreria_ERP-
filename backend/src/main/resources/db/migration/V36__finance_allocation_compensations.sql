-- V36: Correcciones internas de aplicaciones CxC/CxP con contrapartida monetaria.
-- No anula facturas/boletas, no emite notas de crédito ni realiza transferencias bancarias reales.
-- Cada cobro/pago puede compensarse una vez; se conservan todas las evidencias y asientos.
CREATE TABLE fin_allocation_compensations (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  allocation_id uuid NOT NULL UNIQUE REFERENCES fin_allocations(id) ON DELETE RESTRICT,
  obligation_id uuid NOT NULL REFERENCES fin_obligations(id) ON DELETE RESTRICT,
  compensating_movement_id uuid NOT NULL UNIQUE REFERENCES fin_money_movements(id) ON DELETE RESTRICT,
  compensation_date date NOT NULL,
  amount numeric(18,2) NOT NULL CHECK(amount > 0),
  reason varchar(500) NOT NULL CHECK(length(btrim(reason)) >= 10),
  evidence_reference varchar(120) NOT NULL CHECK(length(btrim(evidence_reference)) >= 6),
  request_key varchar(80) NOT NULL UNIQUE,
  created_by varchar(160) NOT NULL,
  created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX idx_fin_allocation_compensations_obligation
  ON fin_allocation_compensations(obligation_id,created_at DESC);

INSERT INTO permissions(code,name) VALUES
 ('RECEIVABLES_COMPENSATE','Compensar un cobro aplicado con evidencia y auditoría'),
 ('PAYABLES_COMPENSATE','Compensar un pago aplicado con evidencia y auditoría')
ON CONFLICT(code) DO NOTHING;

INSERT INTO role_permissions(role_id,permission_id)
SELECT r.id,p.id FROM roles r JOIN permissions p
  ON p.code IN ('RECEIVABLES_COMPENSATE','PAYABLES_COMPENSATE')
WHERE r.code IN ('FINANCE','ADMIN')
ON CONFLICT DO NOTHING;

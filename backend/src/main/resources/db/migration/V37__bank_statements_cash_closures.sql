-- V37: conciliación con extractos bancarios cargados internamente y cierre diario de caja.
-- No conecta con bancos reales, no crea asientos contables y no envía a SUNAT.
CREATE SEQUENCE fin_bank_statement_seq START WITH 1;
CREATE SEQUENCE fin_cash_closure_seq START WITH 1;

CREATE TABLE fin_bank_statements (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  statement_number varchar(40) NOT NULL UNIQUE,
  wallet_id uuid NOT NULL REFERENCES fin_wallets(id) ON DELETE RESTRICT,
  external_reference varchar(100) NOT NULL,
  date_from date NOT NULL,
  date_to date NOT NULL,
  opening_balance numeric(18,2) NOT NULL,
  closing_balance numeric(18,2) NOT NULL,
  status varchar(16) NOT NULL DEFAULT 'OPEN' CHECK(status IN ('OPEN','RECONCILED')),
  created_by varchar(160) NOT NULL,
  created_at timestamptz NOT NULL DEFAULT now(),
  reconciled_by varchar(160),
  reconciled_at timestamptz,
  CHECK(date_from<=date_to),
  UNIQUE(wallet_id,external_reference)
);

CREATE TABLE fin_bank_statement_lines (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  statement_id uuid NOT NULL REFERENCES fin_bank_statements(id) ON DELETE RESTRICT,
  line_no integer NOT NULL CHECK(line_no>0),
  transaction_date date NOT NULL,
  external_reference varchar(100) NOT NULL CHECK(length(trim(external_reference))>0),
  description varchar(300) NOT NULL,
  direction varchar(3) NOT NULL CHECK(direction IN ('IN','OUT')),
  amount numeric(18,2) NOT NULL CHECK(amount>0),
  matched_movement_id uuid REFERENCES fin_money_movements(id) ON DELETE RESTRICT,
  matched_by varchar(160),
  matched_at timestamptz,
  UNIQUE(statement_id,line_no),
  UNIQUE(statement_id,external_reference)
);
CREATE UNIQUE INDEX uq_fin_bank_statement_movement_match
  ON fin_bank_statement_lines(matched_movement_id) WHERE matched_movement_id IS NOT NULL;
CREATE INDEX idx_fin_statement_lines_statement
  ON fin_bank_statement_lines(statement_id,line_no);

CREATE TABLE fin_cash_daily_closures (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  closure_number varchar(40) NOT NULL UNIQUE,
  wallet_id uuid NOT NULL REFERENCES fin_wallets(id) ON DELETE RESTRICT,
  closing_date date NOT NULL,
  expected_amount numeric(18,2) NOT NULL,
  counted_amount numeric(18,2) NOT NULL CHECK(counted_amount>=0),
  difference numeric(18,2) NOT NULL,
  notes varchar(500),
  request_key varchar(80) NOT NULL UNIQUE,
  closed_by varchar(160) NOT NULL,
  closed_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE(wallet_id,closing_date),
  CHECK(difference=counted_amount-expected_amount),
  CHECK(difference=0 OR length(trim(coalesce(notes,'')))>=10)
);
CREATE INDEX idx_fin_cash_closures_wallet ON fin_cash_daily_closures(wallet_id,closing_date DESC);

INSERT INTO permissions(code,name) VALUES
 ('BANK_STATEMENTS_READ','Consultar extractos y conciliaciones bancarias'),
 ('BANK_STATEMENTS_WRITE','Registrar extractos bancarios y conciliar movimientos'),
 ('CASH_CLOSURE_READ','Consultar cierres de caja'),
 ('CASH_CLOSURE_WRITE','Registrar cierres diarios de caja')
ON CONFLICT(code) DO NOTHING;
INSERT INTO role_permissions(role_id,permission_id)
SELECT r.id,p.id FROM roles r JOIN permissions p
 ON p.code IN ('BANK_STATEMENTS_READ','BANK_STATEMENTS_WRITE','CASH_CLOSURE_READ','CASH_CLOSURE_WRITE')
WHERE r.code IN ('FINANCE','ADMIN')
ON CONFLICT DO NOTHING;

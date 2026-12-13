-- V32: núcleo financiero no fiscal. NO habilita emisiones ni comunicaciones con SUNAT.
-- Asientos confirmados inmutables por API; el cierre de periodo exige permiso separado.
CREATE SEQUENCE fin_entry_number_seq START WITH 1;
CREATE SEQUENCE fin_movement_number_seq START WITH 1;

CREATE TABLE fin_accounts (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  code varchar(24) NOT NULL UNIQUE,
  name varchar(180) NOT NULL,
  kind varchar(16) NOT NULL CHECK (kind IN ('ASSET','LIABILITY','EQUITY','REVENUE','EXPENSE')),
  active boolean NOT NULL DEFAULT true,
  created_at timestamptz NOT NULL DEFAULT now()
);
CREATE TABLE fin_periods (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  fiscal_year integer NOT NULL CHECK (fiscal_year BETWEEN 2000 AND 2100),
  fiscal_month integer NOT NULL CHECK (fiscal_month BETWEEN 1 AND 12),
  status varchar(12) NOT NULL DEFAULT 'OPEN' CHECK (status IN ('OPEN','CLOSED')),
  created_by varchar(160) NOT NULL,
  created_at timestamptz NOT NULL DEFAULT now(),
  closed_by varchar(160),
  closed_at timestamptz,
  UNIQUE(fiscal_year,fiscal_month)
);
CREATE TABLE fin_entries (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  entry_number varchar(40) NOT NULL UNIQUE,
  period_id uuid NOT NULL REFERENCES fin_periods(id),
  entry_date date NOT NULL,
  currency varchar(3) NOT NULL DEFAULT 'PEN' CHECK (currency='PEN'),
  description varchar(350) NOT NULL,
  source_type varchar(40) NOT NULL DEFAULT 'MANUAL',
  source_id uuid,
  created_by varchar(160) NOT NULL,
  posted_at timestamptz NOT NULL DEFAULT now(),
  CONSTRAINT uq_fin_entry_source UNIQUE(source_type,source_id)
);
CREATE TABLE fin_entry_lines (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  entry_id uuid NOT NULL REFERENCES fin_entries(id) ON DELETE RESTRICT,
  line_no integer NOT NULL CHECK(line_no > 0),
  account_id uuid NOT NULL REFERENCES fin_accounts(id),
  debit numeric(18,2) NOT NULL DEFAULT 0 CHECK (debit >= 0),
  credit numeric(18,2) NOT NULL DEFAULT 0 CHECK (credit >= 0),
  detail varchar(250),
  CHECK ((debit > 0 AND credit = 0) OR (credit > 0 AND debit = 0)),
  UNIQUE(entry_id,line_no)
);
CREATE INDEX idx_fin_entries_date ON fin_entries(entry_date,entry_number);
CREATE INDEX idx_fin_lines_account ON fin_entry_lines(account_id,entry_id);

CREATE TABLE fin_wallets (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  code varchar(40) NOT NULL UNIQUE,
  name varchar(180) NOT NULL,
  wallet_type varchar(8) NOT NULL CHECK(wallet_type IN ('CASH','BANK')),
  currency varchar(3) NOT NULL DEFAULT 'PEN' CHECK(currency = 'PEN'),
  gl_account_id uuid NOT NULL UNIQUE REFERENCES fin_accounts(id),
  bank_name varchar(120),
  account_last_four varchar(4) CHECK (account_last_four IS NULL OR account_last_four ~ '^[0-9]{4}$'),
  active boolean NOT NULL DEFAULT true,
  created_at timestamptz NOT NULL DEFAULT now()
);
CREATE TABLE fin_money_movements (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  movement_number varchar(40) NOT NULL UNIQUE,
  wallet_id uuid NOT NULL REFERENCES fin_wallets(id),
  counter_account_id uuid NOT NULL REFERENCES fin_accounts(id),
  entry_id uuid NOT NULL UNIQUE REFERENCES fin_entries(id),
  movement_date date NOT NULL,
  direction varchar(4) NOT NULL CHECK(direction IN ('IN','OUT')),
  amount numeric(18,2) NOT NULL CHECK(amount > 0),
  description varchar(350) NOT NULL,
  counterparty varchar(180),
  external_key varchar(100) NOT NULL UNIQUE,
  created_by varchar(160) NOT NULL,
  created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX idx_fin_movements_wallet ON fin_money_movements(wallet_id,movement_date);

INSERT INTO permissions(code,name) VALUES
 ('FINANCE_READ','Consultar plan de cuentas, periodos y asientos'),
 ('FINANCE_WRITE','Configurar plan de cuentas y periodos'),
 ('FINANCE_POST','Registrar asientos contables'),
 ('FINANCE_CLOSE','Cerrar periodos contables'),
 ('TREASURY_READ','Consultar cajas, bancos y movimientos'),
 ('TREASURY_WRITE','Registrar cajas, bancos y movimientos')
ON CONFLICT(code) DO NOTHING;

INSERT INTO role_permissions(role_id,permission_id)
 SELECT r.id,p.id FROM roles r JOIN permissions p ON p.code IN
 ('FINANCE_READ','FINANCE_WRITE','FINANCE_POST','FINANCE_CLOSE','TREASURY_READ','TREASURY_WRITE')
 WHERE r.code IN ('FINANCE','ADMIN')
ON CONFLICT DO NOTHING;

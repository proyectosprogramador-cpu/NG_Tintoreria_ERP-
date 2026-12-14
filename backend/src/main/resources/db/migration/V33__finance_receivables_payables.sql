-- V33: auxiliares CxC/CxP separados de emisión electrónica SUNAT.
-- Documento recibido/registrado no significa factura emitida por el ERP.
CREATE SEQUENCE fin_receivable_seq START WITH 1;
CREATE SEQUENCE fin_payable_seq START WITH 1;

CREATE TABLE fin_obligations (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  reference_number varchar(40) NOT NULL UNIQUE,
  side varchar(2) NOT NULL CHECK (side IN ('AR','AP')),
  client_id uuid REFERENCES clients(id) ON DELETE RESTRICT,
  supplier_id uuid REFERENCES suppliers(id) ON DELETE RESTRICT,
  control_account_id uuid NOT NULL REFERENCES fin_accounts(id),
  source_kind varchar(20) NOT NULL CHECK (source_kind IN ('SUNAT_REGISTERED','OPENING','INTERNAL')),
  document_type varchar(20) NOT NULL CHECK (document_type IN ('INVOICE','RECEIPT','OTHER','OPENING','INTERNAL')),
  document_reference varchar(100) NOT NULL CHECK (length(trim(document_reference))>0),
  sales_order_id uuid REFERENCES sales_orders(id) ON DELETE RESTRICT,
  purchase_order_id uuid REFERENCES purchase_orders(id) ON DELETE RESTRICT,
  issue_date date NOT NULL,
  due_date date NOT NULL,
  currency varchar(3) NOT NULL DEFAULT 'PEN' CHECK (currency='PEN'),
  total numeric(18,2) NOT NULL CHECK(total>0),
  applied numeric(18,2) NOT NULL DEFAULT 0 CHECK(applied>=0 AND applied<=total),
  notes varchar(500),
  created_by varchar(160) NOT NULL,
  created_at timestamptz NOT NULL DEFAULT now(),
  CHECK ((side='AR' AND client_id IS NOT NULL AND supplier_id IS NULL AND purchase_order_id IS NULL)
      OR (side='AP' AND supplier_id IS NOT NULL AND client_id IS NULL AND sales_order_id IS NULL)),
  CHECK ((source_kind='OPENING' AND document_type='OPENING')
      OR (source_kind='INTERNAL' AND document_type='INTERNAL')
      OR (source_kind='SUNAT_REGISTERED' AND document_type IN ('INVOICE','RECEIPT','OTHER'))),
  CHECK(due_date>=issue_date)
);
CREATE UNIQUE INDEX uq_fin_ar_reference ON fin_obligations(client_id,document_type,document_reference)
  WHERE side='AR';
CREATE UNIQUE INDEX uq_fin_ap_reference ON fin_obligations(supplier_id,document_type,document_reference)
  WHERE side='AP';
CREATE INDEX idx_fin_obligation_due ON fin_obligations(side,due_date,created_at);
CREATE INDEX idx_fin_obligation_sales ON fin_obligations(sales_order_id) WHERE sales_order_id IS NOT NULL;
CREATE INDEX idx_fin_obligation_purchase ON fin_obligations(purchase_order_id) WHERE purchase_order_id IS NOT NULL;

CREATE TABLE fin_allocations (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  obligation_id uuid NOT NULL REFERENCES fin_obligations(id) ON DELETE RESTRICT,
  movement_id uuid NOT NULL UNIQUE REFERENCES fin_money_movements(id) ON DELETE RESTRICT,
  wallet_id uuid NOT NULL REFERENCES fin_wallets(id) ON DELETE RESTRICT,
  applied_date date NOT NULL,
  amount numeric(18,2) NOT NULL CHECK(amount>0),
  idempotency_key varchar(80) NOT NULL UNIQUE,
  created_by varchar(160) NOT NULL,
  created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX idx_fin_allocations_obligation ON fin_allocations(obligation_id,created_at);

INSERT INTO permissions(code,name) VALUES
 ('RECEIVABLES_READ','Consultar saldos de clientes'),
 ('RECEIVABLES_WRITE','Registrar obligaciones por cobrar'),
 ('RECEIVABLES_SETTLE','Aplicar cobros parciales/total'),
 ('PAYABLES_READ','Consultar obligaciones de proveedores'),
 ('PAYABLES_WRITE','Registrar obligaciones por pagar'),
 ('PAYABLES_SETTLE','Aplicar pagos parciales/total')
ON CONFLICT(code) DO NOTHING;

INSERT INTO role_permissions(role_id,permission_id)
SELECT r.id,p.id FROM roles r JOIN permissions p ON p.code IN
 ('RECEIVABLES_READ','RECEIVABLES_WRITE','RECEIVABLES_SETTLE',
  'PAYABLES_READ','PAYABLES_WRITE','PAYABLES_SETTLE')
WHERE r.code IN ('FINANCE','ADMIN')
ON CONFLICT DO NOTHING;

-- Finanzas consulta OC para vincular comprobantes; no obtiene permiso de compra ni recepción.
INSERT INTO role_permissions(role_id,permission_id)
SELECT r.id,p.id FROM roles r JOIN permissions p ON p.code='PURCHASE_ORDERS_READ'
WHERE r.code='FINANCE'
ON CONFLICT DO NOTHING;

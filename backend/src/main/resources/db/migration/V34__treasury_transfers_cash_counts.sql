-- V34: transferencia interna real en libros (un asiento, dos movimientos)
-- y arqueos físicos de caja sin ajustes automáticos ni comunicación SUNAT.
ALTER TABLE fin_money_movements
    DROP CONSTRAINT IF EXISTS fin_money_movements_entry_id_key;
CREATE INDEX IF NOT EXISTS idx_fin_money_movements_entry_id
    ON fin_money_movements(entry_id);

CREATE SEQUENCE fin_transfer_number_seq START WITH 1;
CREATE SEQUENCE fin_cash_count_number_seq START WITH 1;

CREATE TABLE fin_transfers (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    transfer_number varchar(40) NOT NULL UNIQUE,
    origin_wallet_id uuid NOT NULL REFERENCES fin_wallets(id) ON DELETE RESTRICT,
    destination_wallet_id uuid NOT NULL REFERENCES fin_wallets(id) ON DELETE RESTRICT,
    entry_id uuid NOT NULL UNIQUE REFERENCES fin_entries(id) ON DELETE RESTRICT,
    transfer_date date NOT NULL,
    amount numeric(18,2) NOT NULL CHECK(amount>0),
    description varchar(350) NOT NULL CHECK(length(trim(description))>0),
    request_key varchar(80) NOT NULL UNIQUE,
    created_by varchar(160) NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    CHECK(origin_wallet_id<>destination_wallet_id)
);
CREATE INDEX idx_fin_transfers_origin ON fin_transfers(origin_wallet_id,transfer_date);
CREATE INDEX idx_fin_transfers_destination ON fin_transfers(destination_wallet_id,transfer_date);

CREATE TABLE fin_cash_counts (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    count_number varchar(40) NOT NULL UNIQUE,
    wallet_id uuid NOT NULL REFERENCES fin_wallets(id) ON DELETE RESTRICT,
    count_date date NOT NULL,
    expected_amount numeric(18,2) NOT NULL,
    counted_amount numeric(18,2) NOT NULL CHECK(counted_amount>=0),
    difference numeric(18,2) NOT NULL,
    notes varchar(500),
    status varchar(20) NOT NULL DEFAULT 'RECORDED' CHECK(status='RECORDED'),
    request_key varchar(80) NOT NULL UNIQUE,
    counted_by varchar(160) NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    CHECK(difference=counted_amount-expected_amount)
);
CREATE INDEX idx_fin_cash_counts_wallet ON fin_cash_counts(wallet_id,count_date DESC);

INSERT INTO permissions(code,name) VALUES
 ('TREASURY_TRANSFER','Transferir fondos entre cajas y cuentas bancarias'),
 ('TREASURY_CASH_COUNT','Registrar arqueos físicos de caja')
ON CONFLICT(code) DO NOTHING;
INSERT INTO role_permissions(role_id,permission_id)
SELECT r.id,p.id FROM roles r JOIN permissions p
    ON p.code IN ('TREASURY_TRANSFER','TREASURY_CASH_COUNT')
WHERE r.code IN ('ADMIN','FINANCE')
ON CONFLICT DO NOTHING;

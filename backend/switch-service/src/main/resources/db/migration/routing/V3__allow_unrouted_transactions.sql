-- A transaction refused before BIN routing has no issuer.
-- Keep it journalable without inventing an UNKNOWN issuer row.
ALTER TABLE switch_transactions
    ALTER COLUMN issuer_id DROP NOT NULL;

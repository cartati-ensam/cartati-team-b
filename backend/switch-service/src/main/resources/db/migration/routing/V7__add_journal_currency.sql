-- CFL-101: preserve the currency received with the authorization request.
-- Additive migration; clearing remains in the V100+ migration range.
ALTER TABLE switch_transactions
    ADD COLUMN currency CHAR(3) NOT NULL DEFAULT 'MAD';

ALTER TABLE switch_transactions
    ADD CONSTRAINT ck_switch_transactions_currency
        CHECK (currency ~ '^[A-Z]{3}$');

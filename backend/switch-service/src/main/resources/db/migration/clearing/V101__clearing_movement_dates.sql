-- CFL-114: the day of each money movement, needed by the end-of-day clearing file.
-- Filled by a trigger when the status becomes CAPTUREE / REMBOURSEE (only when still empty), so the code
-- that records a capture or a refund does not have to remember it. It may also set the value itself.
-- Additive: no existing column or code changes. A payment fully refunded later keeps its captured_at.

ALTER TABLE switch_transactions ADD COLUMN captured_at TIMESTAMPTZ;
ALTER TABLE switch_refunds ADD COLUMN completed_at TIMESTAMPTZ;

CREATE INDEX idx_switch_transactions_captured_at ON switch_transactions (captured_at) WHERE captured_at IS NOT NULL;
CREATE INDEX idx_switch_refunds_completed_at ON switch_refunds (completed_at) WHERE status = 'REMBOURSEE';

CREATE FUNCTION fn_switch_set_captured_at() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF NEW.status = 'CAPTUREE' AND NEW.captured_at IS NULL THEN
        NEW.captured_at := now();
END IF;
RETURN NEW;
END $$;

CREATE TRIGGER trg_switch_transactions_captured_at
    BEFORE INSERT OR UPDATE OF status ON switch_transactions
    FOR EACH ROW EXECUTE FUNCTION fn_switch_set_captured_at();

CREATE FUNCTION fn_switch_set_refund_completed_at() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF NEW.status = 'REMBOURSEE' AND NEW.completed_at IS NULL THEN
        NEW.completed_at := now();
END IF;
RETURN NEW;
END $$;

CREATE TRIGGER trg_switch_refunds_completed_at
    BEFORE INSERT OR UPDATE OF status ON switch_refunds
    FOR EACH ROW EXECUTE FUNCTION fn_switch_set_refund_completed_at();

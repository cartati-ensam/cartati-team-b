-- The Sprint 2 contract allows delayMs=0 for BANQUE_LENTE.
-- A zero value means that the fault remains enabled but introduces no artificial wait.
-- V2 already has ck_fault_rules_delay (delay_ms >= 0), so only the stricter SLOW-specific
-- constraint has to be removed. This additive migration keeps already-applied V2 immutable.
ALTER TABLE fault_rules
    DROP CONSTRAINT IF EXISTS ck_fault_rules_slow_delay;

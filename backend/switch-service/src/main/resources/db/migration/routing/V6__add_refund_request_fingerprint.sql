-- CFL-109: remember the business data attached to refund_id.
-- This is deliberately in routing V1..V99; P4 owns clearing V100+ migrations.
-- Existing rows remain readable, while every new refund stores its fingerprint.

ALTER TABLE switch_refunds
    ADD COLUMN request_fingerprint VARCHAR(64);

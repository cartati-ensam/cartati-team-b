-- =============================================================================
-- switch-service · switch_db · clearing module · V100: initial schema
-- Moved from clearing-service (clearing_db V2) when clearing became a module of
-- switch-service (ADR-0004). Same tables and constraints. The clearing batch now reads
-- the switch journal (switch_transactions) through the routing module's services.
-- Versions: routing V1..V99 (db/migration/routing), clearing V100 and up (db/migration/clearing).
-- Never edit this file once merged: every later change goes in V101__, V102__ ...
-- =============================================================================

-- clearing_db : lots de compensation et leurs lignes

CREATE TABLE clearing_batches (
                                  id             UUID         PRIMARY KEY,
                                  clearing_date  DATE         NOT NULL,
                                  currency       CHAR(3)      NOT NULL DEFAULT 'MAD',
                                  status         VARCHAR(16)  NOT NULL DEFAULT 'PENDING',
                                  tx_count       INTEGER      NOT NULL DEFAULT 0,
                                  total_cents    BIGINT       NOT NULL DEFAULT 0,        -- net = totals.amountMinor
                                  created_at     TIMESTAMPTZ  NOT NULL DEFAULT now(),    -- = generatedAt
                                  CONSTRAINT uq_clearing_batches_date UNIQUE (clearing_date),
                                  CONSTRAINT ck_clearing_batches_status CHECK (status IN ('PENDING', 'READY', 'FAILED')),
                                  CONSTRAINT ck_clearing_batches_count CHECK (tx_count >= 0)
);

CREATE TABLE clearing_items (
                                id              BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
                                batch_id        UUID         NOT NULL REFERENCES clearing_batches (id),
                                transaction_id  UUID         NOT NULL,
                                operation_id    UUID         NOT NULL,
                                item_type       VARCHAR(8)   NOT NULL,
                                pan_masked      VARCHAR(19)  NOT NULL,
                                acquirer_id     VARCHAR(64)  NOT NULL,
                                issuer_id       VARCHAR(64)  NOT NULL,
                                amount_cents    BIGINT       NOT NULL,
                                created_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
                                CONSTRAINT uq_clearing_items_operation UNIQUE (operation_id, item_type),
                                CONSTRAINT ck_clearing_items_type CHECK (item_type IN ('CAPTURE', 'REFUND')),
                                CONSTRAINT ck_clearing_items_amount CHECK (amount_cents > 0),
                                CONSTRAINT ck_clearing_items_capture_op CHECK (
                                    item_type <> 'CAPTURE' OR operation_id = transaction_id)
);

CREATE INDEX idx_clearing_items_batch ON clearing_items (batch_id);

-- publication fiable de clearing.file.ready (règle commune : outbox)
CREATE TABLE outbox_events (
                               id            BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
                               aggregate_id  VARCHAR(64)  NOT NULL,
                               event_type    VARCHAR(64)  NOT NULL,
                               payload       JSONB        NOT NULL,
                               created_at    TIMESTAMPTZ  NOT NULL DEFAULT now(),
                               published_at  TIMESTAMPTZ
);

CREATE INDEX idx_outbox_unpublished ON outbox_events (created_at) WHERE published_at IS NULL;

-- switch_db V2 — schema from CARTATI database v2.1 (P3 / switch-service)
--
-- Rules applied here:
--   * one database and one role for switch-service;
--   * amounts are BIGINT cents;
--   * transaction_id and refund_id are UUIDs and idempotency keys are UNIQUE;
--   * every table has a UTC created_at timestamp;
--   * activated_by points to users_db by ID only: no cross-database FK;
--   * PAN is never stored: only the BIN and a masked PAN are kept.

CREATE TABLE issuers (
    id         UUID         PRIMARY KEY,
    name       VARCHAR(128) NOT NULL,
    base_url   VARCHAR(2048) NOT NULL,
    timeout_ms INTEGER      NOT NULL DEFAULT 3000,
    active     BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT ck_issuers_timeout CHECK (timeout_ms > 0)
);

CREATE TABLE bin_routes (
    bin_prefix VARCHAR(6) NOT NULL PRIMARY KEY,
    issuer_id  UUID       NOT NULL REFERENCES issuers (id),
    active     BOOLEAN    NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT ck_bin_routes_prefix CHECK (bin_prefix ~ '^[0-9]{6}$')
);

CREATE INDEX idx_bin_routes_issuer ON bin_routes (issuer_id);

CREATE TABLE switch_transactions (
    transaction_id  UUID         PRIMARY KEY,
    idempotency_key VARCHAR(128) NOT NULL,
    acquirer_id     VARCHAR(64)  NOT NULL,
    issuer_id       UUID         NOT NULL REFERENCES issuers (id),
    amount_cents    BIGINT       NOT NULL,
    card_bin        VARCHAR(6)   NOT NULL,
    pan_masked      VARCHAR(19)  NOT NULL,
    status          VARCHAR(24)  NOT NULL DEFAULT 'EN_ATTENTE',
    refusal_code    VARCHAR(32),
    fraud_decision  VARCHAR(8),
    request_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    response_at     TIMESTAMPTZ,
    version         BIGINT       NOT NULL DEFAULT 0,
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT uq_switch_transactions_idempotency UNIQUE (idempotency_key),
    CONSTRAINT ck_switch_transactions_amount CHECK (amount_cents > 0),
    CONSTRAINT ck_switch_transactions_bin CHECK (card_bin ~ '^[0-9]{6}$'),
    CONSTRAINT ck_switch_transactions_pan_masked CHECK (
        pan_masked ~ '^[0-9]{6}\*{6,9}[0-9]{4}$'
    ),
    CONSTRAINT ck_switch_transactions_status CHECK (
        status IN ('EN_ATTENTE', 'OTP_REQUIRED', 'AUTORISEE', 'REFUSEE',
                   'ANNULEE', 'CAPTUREE', 'REMBOURSEE')
    ),
    CONSTRAINT ck_switch_transactions_fraud CHECK (
        fraud_decision IS NULL OR fraud_decision IN ('ALLOW', 'DENY')
    ),
    CONSTRAINT ck_switch_transactions_refusal_code CHECK (
        refusal_code IS NULL OR refusal_code IN (
            'SOLDE_INSUFFISANT', 'CARTE_BLOQUEE', 'CARTE_EXPIREE',
            'PLAFOND_DEPASSE', 'OTP_INVALIDE', 'SUSPICION_FRAUDE',
            'BANQUE_INDISPONIBLE', 'CARTE_INCONNUE', 'CVV_INVALIDE'
        )
    ),
    CONSTRAINT ck_switch_transactions_refusal CHECK (
        (status = 'REFUSEE' AND refusal_code IS NOT NULL)
        OR (status <> 'REFUSEE' AND refusal_code IS NULL)
    ),
    CONSTRAINT ck_switch_transactions_version CHECK (version >= 0)
);

CREATE INDEX idx_switch_transactions_issuer ON switch_transactions (issuer_id);
CREATE INDEX idx_switch_transactions_status ON switch_transactions (status);

CREATE TABLE switch_messages (
    id             UUID        PRIMARY KEY,
    transaction_id UUID        NOT NULL REFERENCES switch_transactions (transaction_id),
    direction      VARCHAR(8)  NOT NULL,
    message_type   VARCHAR(64) NOT NULL,
    peer           VARCHAR(64) NOT NULL,
    payload_masked JSONB       NOT NULL DEFAULT '{}'::jsonb,
    latency_ms     INTEGER,
    created_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT ck_switch_messages_direction CHECK (direction IN ('INBOUND', 'OUTBOUND')),
    CONSTRAINT ck_switch_messages_latency CHECK (latency_ms IS NULL OR latency_ms >= 0)
);

CREATE INDEX idx_switch_messages_transaction
    ON switch_messages (transaction_id, created_at);

CREATE TABLE reversals (
    id             UUID        PRIMARY KEY,
    transaction_id UUID        NOT NULL REFERENCES switch_transactions (transaction_id),
    reason         VARCHAR(64) NOT NULL,
    status         VARCHAR(16) NOT NULL DEFAULT 'PENDING',
    attempts       INTEGER     NOT NULL DEFAULT 0,
    created_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_reversals_transaction UNIQUE (transaction_id),
    CONSTRAINT ck_reversals_status CHECK (status IN ('PENDING', 'SENT', 'CONFIRMED', 'FAILED')),
    CONSTRAINT ck_reversals_attempts CHECK (attempts >= 0)
);

CREATE TABLE switch_refunds (
    refund_id     UUID        PRIMARY KEY,
    transaction_id UUID       NOT NULL REFERENCES switch_transactions (transaction_id),
    issuer_id     UUID        NOT NULL REFERENCES issuers (id),
    amount_cents  BIGINT      NOT NULL,
    status        VARCHAR(16) NOT NULL DEFAULT 'PENDING',
    created_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT ck_switch_refunds_amount CHECK (amount_cents > 0),
    CONSTRAINT ck_switch_refunds_status CHECK (
        status IN ('PENDING', 'SENT', 'REMBOURSEE', 'REFUSEE', 'FAILED')
    )
);

CREATE INDEX idx_switch_refunds_transaction ON switch_refunds (transaction_id);
CREATE INDEX idx_switch_refunds_issuer ON switch_refunds (issuer_id);

CREATE TABLE fault_rules (
    id           UUID        PRIMARY KEY,
    mode         VARCHAR(20) NOT NULL,
    issuer_id    UUID        REFERENCES issuers (id),
    delay_ms     INTEGER     NOT NULL DEFAULT 0,
    enabled      BOOLEAN     NOT NULL DEFAULT TRUE,
    activated_by UUID        NOT NULL,
    expires_at   TIMESTAMPTZ,
    created_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT ck_fault_rules_mode CHECK (
        mode IN ('SLOW', 'DOWN', 'LOST_RESPONSE', 'DUPLICATE')
    ),
    CONSTRAINT ck_fault_rules_delay CHECK (delay_ms >= 0),
    CONSTRAINT ck_fault_rules_slow_delay CHECK (mode <> 'SLOW' OR delay_ms > 0)
    -- activated_by is a users_db.users.id reference by value only.
);

CREATE INDEX idx_fault_rules_active
    ON fault_rules (enabled, expires_at);
CREATE INDEX idx_fault_rules_issuer
    ON fault_rules (issuer_id);

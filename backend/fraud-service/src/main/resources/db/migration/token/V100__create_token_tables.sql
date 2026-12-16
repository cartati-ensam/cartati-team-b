-- =============================================================================
-- fraud-service · fraud_db · token module · V100: initial schema
-- Moved from token-service (token_db V2) when tokenization became a module of
-- fraud-service (ADR-0004). Same tables and constraints. This is the vault of real card
-- numbers for the wallet: pan_encrypted only, with its own key; the detection module never
-- reads these tables.
-- Versions: detection V1..V99 (db/migration/detection), token V100 and up (db/migration/token).
-- Never edit this file once merged: every later change goes in V101__, V102__ ...
-- =============================================================================

-- token_db : portefeuille mobile (tokenisation)

CREATE TABLE tokens (
                        token         VARCHAR(64)  PRIMARY KEY,
                        pan_encrypted BYTEA        NOT NULL,       -- jamais le PAN en clair
                        issuer_id     VARCHAR(64)  NOT NULL,
                        device_id     VARCHAR(128) NOT NULL,
                        status        VARCHAR(16)  NOT NULL DEFAULT 'ACTIVE',
                        expires_at    TIMESTAMPTZ  NOT NULL,
                        created_at    TIMESTAMPTZ  NOT NULL DEFAULT now(),
                        CONSTRAINT ck_tokens_status CHECK (status IN ('ACTIVE', 'REVOKED', 'EXPIRED'))
);

CREATE TABLE cryptograms (
                             id          BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
                             token       VARCHAR(64)  NOT NULL REFERENCES tokens (token),
                             nonce       VARCHAR(64)  NOT NULL,
                             used_at     TIMESTAMPTZ  NOT NULL DEFAULT now(),
                             created_at  TIMESTAMPTZ  NOT NULL DEFAULT now(),
    -- anti-rejeu : un même (token, nonce) ne peut être inséré qu'une fois
                             CONSTRAINT uq_cryptograms_token_nonce UNIQUE (token, nonce)
);

-- pas de clé étrangère ici : on veut aussi journaliser les tokens inconnus
CREATE TABLE token_usage_log (
                                 id              BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
                                 token           VARCHAR(64)  NOT NULL,
                                 transaction_id  UUID,
                                 result          VARCHAR(32)  NOT NULL,
                                 created_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
                                 CONSTRAINT ck_token_usage_result CHECK (result IN (
                                                                                    'SUCCESS', 'REPLAY', 'EXPIRED', 'REVOKED',
                                                                                    'UNKNOWN_TOKEN', 'INVALID_CRYPTOGRAM'))
);

CREATE INDEX idx_token_usage_log_token ON token_usage_log (token, created_at);

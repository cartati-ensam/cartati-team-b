-- fraud_db : règles, événements d'évaluation, profils de carte

CREATE TABLE fraud_rules (
                             id          BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
                             code        VARCHAR(64)  NOT NULL,
                             rule_type   VARCHAR(32)  NOT NULL,
                             params      JSONB        NOT NULL DEFAULT '{}'::jsonb,
                             action      VARCHAR(8)   NOT NULL DEFAULT 'DENY',
                             enabled     BOOLEAN      NOT NULL DEFAULT TRUE,
                             created_at  TIMESTAMPTZ  NOT NULL DEFAULT now(),
                             CONSTRAINT uq_fraud_rules_code UNIQUE (code),
                             CONSTRAINT ck_fraud_rules_type CHECK (rule_type IN ('FREQUENCY', 'AMOUNT', 'COUNTRY')),
                             CONSTRAINT ck_fraud_rules_action CHECK (action IN ('DENY', 'ALLOW'))
    );

CREATE TABLE fraud_events (
                              id              BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
                              transaction_id  UUID         NOT NULL,
                              pan_hash        VARCHAR(64)  NOT NULL,   -- HMAC-SHA256 en hexa = 64 caractères
                              amount_cents    BIGINT       NOT NULL,
                              country         VARCHAR(2)   NOT NULL,   -- ISO 3166-1 alpha-2
                              decision        VARCHAR(8)   NOT NULL,
                              reason          VARCHAR(255),
                              created_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
                              CONSTRAINT uq_fraud_events_transaction UNIQUE (transaction_id),   -- idempotence
                              CONSTRAINT ck_fraud_events_amount CHECK (amount_cents > 0),
                              CONSTRAINT ck_fraud_events_decision CHECK (decision IN ('ALLOW', 'DENY')),
                              CONSTRAINT ck_fraud_events_reason CHECK (decision = 'ALLOW' OR reason IS NOT NULL)
);

-- règle de fréquence : "combien d'événements pour ce pan_hash depuis X minutes ?"
CREATE INDEX idx_fraud_events_pan_hash_created_at
    ON fraud_events (pan_hash, created_at);

CREATE TABLE card_profiles (
                               pan_hash          VARCHAR(64)  PRIMARY KEY,
                               home_country      VARCHAR(2)   NOT NULL,
                               avg_amount_cents  BIGINT       NOT NULL,
                               created_at        TIMESTAMPTZ  NOT NULL DEFAULT now(),
                               updated_at        TIMESTAMPTZ  NOT NULL DEFAULT now(),
                               CONSTRAINT ck_card_profiles_avg CHECK (avg_amount_cents >= 0)
);

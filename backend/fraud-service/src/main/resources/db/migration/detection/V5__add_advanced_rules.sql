-- CFL-99: advanced anti-fraud rules. Additive: no existing rule changes.
-- The CHECK of V2 only knows the first three rule types.
ALTER TABLE fraud_rules DROP CONSTRAINT IF EXISTS ck_fraud_rules_type;
ALTER TABLE fraud_rules ADD CONSTRAINT ck_fraud_rules_type
    CHECK (rule_type IN ('FREQUENCY', 'AMOUNT', 'COUNTRY', 'CUMULATIVE', 'SCORE'));

INSERT INTO fraud_rules (code, rule_type, params, action, enabled) VALUES
                                                                       -- total spent by one card over a sliding window (5000.00 MAD over 24 h)
                                                                       ('CUMULATIVE_DEFAULT', 'CUMULATIVE',
                                                                        '{"maxCumulativeCents": 500000, "windowMinutes": 1440}'::jsonb, 'DENY', TRUE),
                                                                       -- combined risk score, 0..100, weights add up to 100
                                                                       ('SCORE_DEFAULT', 'SCORE',
                                                                        '{"threshold": 60, "windowMinutes": 60, "frequencyRef": 10, "amountRef": 5,
                                                                          "frequencyWeight": 25, "amountWeight": 35, "countryWeight": 30, "newCardWeight": 10}'::jsonb,
                                                                        'DENY', TRUE);

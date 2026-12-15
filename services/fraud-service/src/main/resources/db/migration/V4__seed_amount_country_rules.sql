INSERT INTO fraud_rules (code, rule_type, params, action, enabled) VALUES
                                                                       ('AMOUNT_DEFAULT',  'AMOUNT',  '{"multiplier": 5, "minAmountCents": 10000}'::jsonb, 'DENY', TRUE),
                                                                       ('COUNTRY_DEFAULT', 'COUNTRY', '{"allowedCountries": []}'::jsonb,                   'DENY', TRUE);

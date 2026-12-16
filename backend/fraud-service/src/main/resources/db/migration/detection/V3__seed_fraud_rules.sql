INSERT INTO fraud_rules (code, rule_type, params, action, enabled)
VALUES ('FREQUENCY_DEFAULT', 'FREQUENCY',
        '{"maxCount": 5, "windowMinutes": 10}'::jsonb, 'DENY', TRUE);

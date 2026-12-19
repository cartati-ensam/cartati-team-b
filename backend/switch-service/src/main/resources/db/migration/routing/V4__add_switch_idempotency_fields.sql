-- CFL-87: keep the request identity and the response fields needed for an exact replay.
-- request_fingerprint excludes OTP and requestedAt; OTP resubmission is a valid second step.
ALTER TABLE switch_transactions
    ADD COLUMN request_fingerprint VARCHAR(64),
    ADD COLUMN authorization_code VARCHAR(32);

-- CFL-125: route Team C's prepaid and virtual cards through the existing issuer.
-- 497010 is the classic card range of the same issuer. Do not create another
-- issuers row: the issuer identity must remain shared for routing and clearing.
--
-- The shared environment already provisions 497010. On a brand-new database
-- without route data this migration is intentionally a no-op; the base issuer
-- route must be provisioned first, after which this migration can be applied
-- in the shared environment.

DO $$
DECLARE
    classic_issuer_id UUID;
    classic_active BOOLEAN;
BEGIN
    SELECT issuer_id, active
      INTO classic_issuer_id, classic_active
      FROM bin_routes
     WHERE bin_prefix = '497010';

    IF classic_issuer_id IS NULL THEN
        RAISE NOTICE 'CFL-125: bin 497010 is not provisioned; no product BIN routes added';
        RETURN;
    END IF;

    IF EXISTS (
        SELECT 1
          FROM bin_routes
         WHERE bin_prefix IN ('497011', '497012')
           AND issuer_id <> classic_issuer_id
    ) THEN
        RAISE EXCEPTION
            'CFL-125: prepaid or virtual BIN is already assigned to another issuer';
    END IF;

    INSERT INTO bin_routes (bin_prefix, issuer_id, active)
    VALUES
        ('497011', classic_issuer_id, classic_active),
        ('497012', classic_issuer_id, classic_active)
    ON CONFLICT (bin_prefix) DO NOTHING;
END $$;

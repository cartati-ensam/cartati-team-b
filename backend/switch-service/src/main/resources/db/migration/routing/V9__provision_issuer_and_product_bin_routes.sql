-- CFL-125: provision the issuer and all supported card-product BINs.
--
-- V8 is already merged and may have been applied as a no-op on an empty
-- database. This corrective migration is therefore the authoritative seed:
-- reuse the issuer of 497010 when it exists; otherwise create the documented
-- Team C issuer and its classic BIN, then add the prepaid and virtual BINs.

DO $$
DECLARE
    classic_issuer_id UUID;
    classic_active BOOLEAN;
    provisioned_issuer_id CONSTANT UUID := 'c0000000-0000-0000-0000-000000000001';
BEGIN
    SELECT issuer_id, active
      INTO classic_issuer_id, classic_active
      FROM bin_routes
     WHERE bin_prefix = '497010';

    IF classic_issuer_id IS NULL THEN
        classic_issuer_id := provisioned_issuer_id;
        classic_active := TRUE;

        INSERT INTO issuers (id, name, base_url, timeout_ms, active)
        VALUES (
            classic_issuer_id,
            'CARTATI Banque émettrice',
            '${issuerBaseUrl}',
            3000,
            TRUE
        )
        ON CONFLICT (id) DO NOTHING;

        INSERT INTO bin_routes (bin_prefix, issuer_id, active)
        VALUES ('497010', classic_issuer_id, TRUE)
        ON CONFLICT (bin_prefix) DO NOTHING;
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

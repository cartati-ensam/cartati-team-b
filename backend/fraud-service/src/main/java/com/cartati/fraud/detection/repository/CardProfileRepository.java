package com.cartati.fraud.detection.repository;

import com.cartati.fraud.detection.domain.CardProfile;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface CardProfileRepository extends JpaRepository<CardProfile, String> {

    /** Crée le profil, ou met à jour la moyenne. home_country n'est jamais écrasé. Sûr en cas de requêtes simultanées. */
    @Modifying
    @Query(value = """
            INSERT INTO card_profiles (pan_hash, home_country, avg_amount_cents)
            VALUES (:panHash, :country, :avg)
            ON CONFLICT (pan_hash) DO UPDATE
            SET avg_amount_cents = EXCLUDED.avg_amount_cents, updated_at = now()
            """, nativeQuery = true)
    void upsert(@Param("panHash") String panHash, @Param("country") String country, @Param("avg") long avg);
}

package com.cartati.fraud.token.repository;

import com.cartati.fraud.token.domain.CryptogramUse;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface CryptogramUseRepository extends JpaRepository<CryptogramUse, Long> {

    /**
     * Consomme un nonce de façon atomique : 1 = premier usage, 0 = déjà utilisé (rejeu).
     * Avec deux requêtes simultanées, PostgreSQL fait attendre la seconde jusqu'à la fin de la première
     * (UNIQUE (token, nonce)), puis elle obtient 0. Aucune exception à interpréter.
     */
    @Modifying
    @Query(value = "INSERT INTO cryptograms (token, nonce) VALUES (:token, :nonce) "
        + "ON CONFLICT (token, nonce) DO NOTHING", nativeQuery = true)
    int insertIfAbsent(@Param("token") String token, @Param("nonce") String nonce);
}

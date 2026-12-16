package com.cartati.switching.routing.repository;

import com.cartati.switching.routing.domain.BinRouteEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface BinRouteRepository extends JpaRepository<BinRouteEntity, String> {

    Optional<BinRouteEntity> findByBinPrefixAndActiveTrue(String binPrefix);
}

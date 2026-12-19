package com.cartati.switching.routing.repository;

import com.cartati.switching.routing.domain.FaultRuleEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface FaultRuleRepository extends JpaRepository<FaultRuleEntity, UUID> {

    /**
     * CFL-100 exposes global faults. Issuer-specific rules remain compatible with the schema
     * but are intentionally outside this endpoint until the contract adds an issuer selector.
     */
    List<FaultRuleEntity> findByIssuerIdIsNullOrderByCreatedAtDescIdDesc();
}

package com.cartati.fraud.detection.repository;

import com.cartati.fraud.detection.domain.FraudRule;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface FraudRuleRepository extends JpaRepository<FraudRule, Long> {
    List<FraudRule> findByEnabledTrueOrderByCodeAsc();
    List<FraudRule> findAllByOrderByCodeAsc();
    Optional<FraudRule> findByCode(String code);
}

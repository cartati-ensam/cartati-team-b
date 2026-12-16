package com.cartati.switching.routing.repository;

import com.cartati.switching.routing.domain.IssuerEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface IssuerRepository extends JpaRepository<IssuerEntity, UUID> {

    Optional<IssuerEntity> findByIdAndActiveTrue(UUID id);
}

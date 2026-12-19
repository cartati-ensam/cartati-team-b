package com.cartati.fraud.token.repository;

import com.cartati.fraud.token.domain.Token;
import org.springframework.data.jpa.repository.JpaRepository;

public interface TokenRepository extends JpaRepository<Token, String> {}

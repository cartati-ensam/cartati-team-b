package com.cartati.switching.routing.service;

import com.cartati.switching.routing.domain.BinRouteEntity;
import com.cartati.switching.routing.domain.IssuerEntity;
import com.cartati.switching.routing.exception.UnknownBinException;
import com.cartati.switching.routing.repository.BinRouteRepository;
import com.cartati.switching.routing.repository.IssuerRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;
import java.util.UUID;

@Service
public class BinRoutingService {

    private static final Pattern BIN_PATTERN = Pattern.compile("^[0-9]{6}$");

    private final BinRouteRepository binRouteRepository;
    private final IssuerRepository issuerRepository;

    public BinRoutingService(BinRouteRepository binRouteRepository,
                             IssuerRepository issuerRepository) {
        this.binRouteRepository = binRouteRepository;
        this.issuerRepository = issuerRepository;
    }

    @Transactional(readOnly = true)
    public IssuerRoute route(String binPrefix) {
        validateBin(binPrefix);

        BinRouteEntity route = binRouteRepository.findByBinPrefixAndActiveTrue(binPrefix)
                .orElseThrow(() -> new UnknownBinException(binPrefix));

        IssuerEntity issuer = issuerRepository.findByIdAndActiveTrue(route.getIssuerId())
                .orElseThrow(() -> new UnknownBinException(binPrefix));

        return new IssuerRoute(issuer.getId(), issuer.getBaseUrl(), issuer.getTimeoutMs());
    }

    /**
     * Resolves the issuer selected when the payment was authorized.
     * Refunds must use this stable issuer identity instead of re-evaluating a mutable BIN route.
     */
    @Transactional(readOnly = true)
    public Optional<IssuerRoute> findActiveRouteByIssuerId(UUID issuerId) {
        if (issuerId == null) {
            return Optional.empty();
        }
        return issuerRepository.findByIdAndActiveTrue(issuerId)
                .map(issuer -> new IssuerRoute(issuer.getId(), issuer.getBaseUrl(), issuer.getTimeoutMs()));
    }

    private void validateBin(String binPrefix) {
        Objects.requireNonNull(binPrefix, "binPrefix");
        if (!BIN_PATTERN.matcher(binPrefix).matches()) {
            throw new IllegalArgumentException("binPrefix must contain exactly 6 digits");
        }
    }
}

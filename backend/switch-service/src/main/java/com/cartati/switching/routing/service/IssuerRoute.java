package com.cartati.switching.routing.service;

import java.util.UUID;

public record IssuerRoute(UUID issuerId, String baseUrl, int timeoutMs) {
}

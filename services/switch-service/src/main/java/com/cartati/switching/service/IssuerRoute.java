package com.cartati.switching.service;

import java.util.UUID;

public record IssuerRoute(UUID issuerId, String baseUrl, int timeoutMs) {
}

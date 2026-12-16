package com.cartati.switching.routing.service;

import com.cartati.common.logging.SensitiveDataMasker;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;

@Component
public class MaskedPayloadFactory {

    private final ObjectMapper objectMapper;

    public MaskedPayloadFactory(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    /**
     * Stores a JSON representation after applying the shared PAN/CVV/OTP safety net.
     * The original request object is never mutated.
     */
    public JsonNode mask(JsonNode payload) {
        if (payload == null || payload.isNull()) {
            return objectMapper.createObjectNode();
        }
        try {
            String json = objectMapper.writeValueAsString(payload);
            return objectMapper.readTree(SensitiveDataMasker.mask(json));
        } catch (JsonProcessingException exception) {
            throw new IllegalArgumentException("Unable to create a masked journal payload", exception);
        }
    }
}

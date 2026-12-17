package com.cartati.switching.routing.service;

import com.cartati.common.logging.SensitiveDataMasker;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.stereotype.Component;

import java.util.Iterator;
import java.util.Map;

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
            JsonNode safePayload = payload.deepCopy();
            removeNullSensitiveFields(safePayload);
            String json = objectMapper.writeValueAsString(safePayload);
            return objectMapper.readTree(SensitiveDataMasker.mask(json));
        } catch (JsonProcessingException exception) {
            throw new IllegalArgumentException("Unable to create a masked journal payload", exception);
        }
    }

    /**
     * SensitiveDataMasker masks values next to their field name. A null JSON value has no
     * value text to preserve, so removing null PAN/CVV/OTP fields avoids creating invalid JSON
     * while keeping the payload semantically equivalent for the journal.
     */
    private static void removeNullSensitiveFields(JsonNode node) {
        if (node.isObject()) {
            ObjectNode object = (ObjectNode) node;
            Iterator<Map.Entry<String, JsonNode>> fields = object.fields();
            while (fields.hasNext()) {
                Map.Entry<String, JsonNode> field = fields.next();
                if (field.getValue().isNull() && isSensitiveField(field.getKey())) {
                    fields.remove();
                } else {
                    removeNullSensitiveFields(field.getValue());
                }
            }
        } else if (node.isArray()) {
            for (JsonNode child : node) {
                removeNullSensitiveFields(child);
            }
        }
    }

    private static boolean isSensitiveField(String name) {
        String normalized = name.replace("_", "").toLowerCase();
        return normalized.equals("pan") || normalized.equals("cvv")
                || normalized.equals("otp") || normalized.equals("pincode");
    }
}

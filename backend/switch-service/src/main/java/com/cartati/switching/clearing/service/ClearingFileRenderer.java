package com.cartati.switching.clearing.service;

import com.cartati.switching.clearing.dto.ClearingFile;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import org.springframework.stereotype.Component;

/** Un seul endroit pour fabriquer les octets : l'événement et le téléchargement ont forcément le même SHA-256. */
@Component
public class ClearingFileRenderer {

    private final ObjectMapper mapper;

    public ClearingFileRenderer(ObjectMapper mapper) {
        this.mapper = mapper;
    }

    public byte[] render(ClearingFile file) {
        try {
            return mapper.writeValueAsBytes(file);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("clearing file cannot be serialized");
        }
    }

    public String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable");
        }
    }
}

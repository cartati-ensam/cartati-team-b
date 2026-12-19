package com.cartati.switching.routing.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

/** Requested state for one fault mode. */
public record FaultSettingRequest(
        @NotNull Boolean enabled,
        @Min(0) @Max(10_000) Integer delayMs) {
}

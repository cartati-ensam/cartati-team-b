package com.cartati.switching.routing.dto;

/** Current state of one fault mode returned by the administration contract. */
public record FaultSettingView(FaultType type, boolean enabled, int delayMs) {
}

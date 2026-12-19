package com.cartati.switching.routing.dto;

import java.time.Instant;
import java.util.List;

/** Snapshot of all four fault modes. */
public record FaultModeState(List<FaultSettingView> faults, Instant updatedAt) {

    public FaultModeState {
        faults = List.copyOf(faults);
    }
}

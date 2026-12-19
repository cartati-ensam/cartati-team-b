package com.cartati.switching.routing.domain;

import com.cartati.switching.routing.dto.FaultType;

/** Values stored by the existing fault_rules.mode database column. */
public enum FaultRuleMode {
    SLOW(FaultType.BANQUE_LENTE),
    DOWN(FaultType.BANQUE_INDISPONIBLE),
    LOST_RESPONSE(FaultType.REPONSE_PERDUE),
    DUPLICATE(FaultType.MESSAGE_DUPLIQUE);

    private final FaultType faultType;

    FaultRuleMode(FaultType faultType) {
        this.faultType = faultType;
    }

    public FaultType faultType() {
        return faultType;
    }

    public static FaultRuleMode from(FaultType faultType) {
        return switch (faultType) {
            case BANQUE_LENTE -> SLOW;
            case BANQUE_INDISPONIBLE -> DOWN;
            case REPONSE_PERDUE -> LOST_RESPONSE;
            case MESSAGE_DUPLIQUE -> DUPLICATE;
        };
    }
}

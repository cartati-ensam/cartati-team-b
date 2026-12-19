package com.cartati.switching.clearing.service;

import java.time.Instant;
import java.util.List;

/** D'où viennent les mouvements du jour. Une seule implémentation en production : RoutingClearingSource. */
public interface ClearingSource {
    List<ClearingLine> linesBetween(Instant fromInclusive, Instant toExclusive);
}

package com.cartati.switching.routing.dto;

import java.util.List;

/** Page envelope required by switch-service.provides-to.teacher.yaml. */
public record JournalPage(
        List<JournalLine> content,
        int page,
        int size,
        long totalElements,
        int totalPages) {

    public JournalPage {
        content = List.copyOf(content);
    }
}

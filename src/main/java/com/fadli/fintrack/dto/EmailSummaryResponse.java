package com.fadli.fintrack.dto;

public record EmailSummaryResponse(
        String messageId,
        String subject,
        String from,
        String body
) {
}

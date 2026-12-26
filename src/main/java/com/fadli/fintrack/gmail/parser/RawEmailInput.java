package com.fadli.fintrack.gmail.parser;

import java.time.Instant;

public record RawEmailInput(
        String messageId,
        String from,
        String subject,
        String body,
        Instant receivedAt
) {
}

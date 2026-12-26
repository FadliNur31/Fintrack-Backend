package com.fadli.fintrack.gmail.parser;

import java.util.Objects;

public record EmailParseResult(
        String messageId,
        ParseStatus status,
        ParsedTransaction transaction,
        String reason
) {
    public static EmailParseResult parsed(String messageId, ParsedTransaction transaction) {
        Objects.requireNonNull(transaction, "Parsed transaction must not be null");
        return new EmailParseResult(messageId, ParseStatus.PARSED, transaction, null);
    }

    public static EmailParseResult uncertain(String messageId, String reason) {
        return new EmailParseResult(messageId, ParseStatus.UNCERTAIN, null, reason);
    }

    public static EmailParseResult notATransaction(String messageId, String reason) {
        return new EmailParseResult(messageId, ParseStatus.NOT_A_TRANSACTION, null, reason);
    }
}

package com.fadli.fintrack.gmail.dto;

import com.fadli.fintrack.gmail.parser.ParsedTransaction;
import com.fadli.fintrack.gmail.entity.EmailSyncStatus;

public record GmailSyncItemResponse(
        String messageId,
        EmailSyncStatus status,
        Long transactionId,
        ParsedTransaction parsedTransaction,
        String reason
) {
}

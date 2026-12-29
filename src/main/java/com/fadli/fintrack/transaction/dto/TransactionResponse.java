package com.fadli.fintrack.transaction.dto;

import com.fadli.fintrack.transaction.entity.TransactionType;

import java.math.BigDecimal;
import java.time.Instant;

public record TransactionResponse(
        Long id,
        BigDecimal amount,
        String currency,
        TransactionType transactionType,
        String category,
        String bankName,
        String description,
        String externalReference,
        String source,
        Instant transactionDate,
        Instant createdAt
) {
}

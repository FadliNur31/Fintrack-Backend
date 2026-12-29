package com.fadli.fintrack.gmail.parser;

import com.fadli.fintrack.transaction.entity.TransactionType;

import java.math.BigDecimal;
import java.time.Instant;

public record ParsedTransaction(
        BigDecimal amount,
        String currency,
        TransactionType transactionType,
        String category,
        String bankName,
        String description,
        String externalReference,
        Instant transactionDate
) {
}

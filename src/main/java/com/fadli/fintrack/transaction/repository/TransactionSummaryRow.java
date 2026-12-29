package com.fadli.fintrack.transaction.repository;

import com.fadli.fintrack.transaction.entity.TransactionType;

import java.math.BigDecimal;

public record TransactionSummaryRow(
        String currency,
        String category,
        TransactionType transactionType,
        BigDecimal totalAmount,
        long count
) {
}

package com.fadli.fintrack.transaction.dto;

import com.fadli.fintrack.transaction.entity.TransactionType;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public record TransactionSummaryResponse(
        Instant from,
        Instant to,
        List<CurrencySummary> currencies
) {
    public record CurrencySummary(
            String currency,
            BigDecimal totalIncome,
            BigDecimal totalExpense,
            BigDecimal netBalance,
            long transactionCount,
            List<CategorySummary> categories
    ) {
    }

    public record CategorySummary(
            String category,
            TransactionType transactionType,
            BigDecimal totalAmount,
            long count
    ) {
    }
}

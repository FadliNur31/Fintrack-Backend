package com.fadli.fintrack.transaction.dto;

import com.fadli.fintrack.transaction.entity.TransactionType;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;

public record CreateTransactionRequest(
        @NotNull(message = "Amount is required")
        @DecimalMin(value = "0.0001", message = "Amount must be greater than zero")
        @Digits(integer = 15, fraction = 4, message = "Amount exceeds supported precision (max 15 integer digits and 4 decimal places)")
        BigDecimal amount,

        @Pattern(regexp = "^[A-Za-z]{3}$", message = "Currency must be a 3-letter ISO code")
        String currency,

        @NotNull(message = "Transaction type is required")
        TransactionType transactionType,

        @Size(max = 64, message = "Category must not exceed 64 characters")
        String category,

        @Size(max = 64, message = "Bank name must not exceed 64 characters")
        String bankName,

        @Size(max = 500, message = "Description must not exceed 500 characters")
        String description,

        @Size(max = 255, message = "External reference must not exceed 255 characters")
        String externalReference,

        @NotNull(message = "Transaction date is required")
        Instant transactionDate
) {
}

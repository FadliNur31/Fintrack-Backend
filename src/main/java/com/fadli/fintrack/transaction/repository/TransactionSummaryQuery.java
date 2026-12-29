package com.fadli.fintrack.transaction.repository;

import java.time.Instant;
import java.util.List;

public interface TransactionSummaryQuery {

    List<TransactionSummaryRow> aggregateSummary(Long userId, Instant from, Instant to, String currency);
}

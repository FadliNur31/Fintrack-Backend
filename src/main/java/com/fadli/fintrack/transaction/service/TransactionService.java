package com.fadli.fintrack.transaction.service;

import com.fadli.fintrack.common.exception.ResourceNotFoundException;
import com.fadli.fintrack.transaction.dto.BankResponse;
import com.fadli.fintrack.transaction.dto.CreateTransactionRequest;
import com.fadli.fintrack.transaction.dto.TransactionPageResponse;
import com.fadli.fintrack.transaction.dto.TransactionResponse;
import com.fadli.fintrack.transaction.dto.TransactionSummaryResponse;
import com.fadli.fintrack.transaction.dto.TransactionSummaryResponse.CategorySummary;
import com.fadli.fintrack.transaction.dto.TransactionSummaryResponse.CurrencySummary;
import com.fadli.fintrack.transaction.dto.UpdateTransactionRequest;
import com.fadli.fintrack.transaction.entity.Transaction;
import com.fadli.fintrack.transaction.entity.TransactionType;
import com.fadli.fintrack.transaction.repository.TransactionRepository;
import com.fadli.fintrack.transaction.repository.TransactionSpecifications;
import com.fadli.fintrack.transaction.repository.TransactionSummaryRow;
import com.fadli.fintrack.user.entity.User;
import com.fadli.fintrack.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class TransactionService {

    private static final String DEFAULT_CURRENCY = "IDR";
    private static final String UNCATEGORIZED = "UNCATEGORIZED";
    private static final String SOURCE_GMAIL = "GMAIL";
    private static final String SOURCE_MANUAL = "MANUAL";
    private static final int MAX_PAGE_SIZE = 100;
    private static final Pattern ISO_CURRENCY_PATTERN = Pattern.compile("^[A-Za-z]{3}$");

    private final TransactionRepository transactionRepository;
    private final UserRepository userRepository;

    @Transactional(readOnly = true)
    public TransactionPageResponse listTransactions(
            Long userId,
            TransactionType type,
            String category,
            String bankName,
            String currency,
            Instant from,
            Instant to,
            String search,
            int page,
            int size) {

        validateDateRange(from, to);
        validatePagination(page, size);
        String normalizedCurrency = normalizeOptionalCurrencyFilter(currency);
        String normalizedCategory = normalizeCategory(category);
        String normalizedBankName = trimToNull(bankName);
        String normalizedSearch = trimToNull(search);

        Pageable pageable = PageRequest.of(
                page,
                size,
                Sort.by(Sort.Order.desc("transactionDate"), Sort.Order.desc("id"))
        );

        Specification<Transaction> spec = TransactionSpecifications.withFilters(
                userId, type, normalizedCategory, normalizedBankName, normalizedCurrency, from, to, normalizedSearch
        );

        Page<Transaction> resultPage = transactionRepository.findAll(spec, pageable);
        List<TransactionResponse> items = resultPage.getContent().stream()
                .map(TransactionService::toResponse)
                .toList();

        return new TransactionPageResponse(
                items,
                resultPage.getNumber(),
                resultPage.getSize(),
                resultPage.getTotalElements(),
                resultPage.getTotalPages(),
                resultPage.hasNext()
        );
    }

    @Transactional(readOnly = true)
    public TransactionResponse getTransaction(Long userId, Long transactionId) {
        Transaction transaction = findOwnedTransaction(userId, transactionId);
        return toResponse(transaction);
    }

    @Transactional
    public TransactionResponse createTransaction(Long userId, CreateTransactionRequest request) {
        if (!userRepository.existsById(userId)) {
            throw new ResourceNotFoundException("User not found");
        }

        User userRef = userRepository.getReferenceById(userId);
        String currency = request.currency() == null || request.currency().isBlank()
                ? DEFAULT_CURRENCY
                : request.currency().trim().toUpperCase(Locale.ROOT);

        Transaction transaction = Transaction.builder()
                .user(userRef)
                .amount(request.amount())
                .currency(currency)
                .transactionType(request.transactionType())
                .category(normalizeCategory(request.category()))
                .bankName(trimToNull(request.bankName()))
                .description(trimToNull(request.description()))
                .externalReference(trimToNull(request.externalReference()))
                .transactionDate(request.transactionDate())
                .build();

        return toResponse(transactionRepository.save(transaction));
    }

    @Transactional
    public TransactionResponse updateTransaction(Long userId, Long transactionId, UpdateTransactionRequest request) {
        Transaction transaction = findOwnedTransaction(userId, transactionId);

        if (request.amount() != null) {
            transaction.setAmount(request.amount());
        }
        if (request.currency() != null) {
            transaction.setCurrency(request.currency().trim().toUpperCase(Locale.ROOT));
        }
        if (request.transactionType() != null) {
            transaction.setTransactionType(request.transactionType());
        }
        if (request.category() != null) {
            transaction.setCategory(normalizeCategory(request.category()));
        }
        if (request.bankName() != null) {
            transaction.setBankName(trimToNull(request.bankName()));
        }
        if (request.description() != null) {
            transaction.setDescription(trimToNull(request.description()));
        }
        if (request.externalReference() != null) {
            transaction.setExternalReference(trimToNull(request.externalReference()));
        }
        if (request.transactionDate() != null) {
            transaction.setTransactionDate(request.transactionDate());
        }

        return toResponse(transactionRepository.save(transaction));
    }

    @Transactional
    public void deleteTransaction(Long userId, Long transactionId) {
        Transaction transaction = findOwnedTransaction(userId, transactionId);
        transactionRepository.delete(transaction);
    }

    @Transactional(readOnly = true)
    public TransactionSummaryResponse getSummary(Long userId, Instant from, Instant to, String currency) {
        validateDateRange(from, to);
        String normalizedCurrency = normalizeOptionalCurrencyFilter(currency);

        List<TransactionSummaryRow> rows = transactionRepository.aggregateSummary(userId, from, to, normalizedCurrency);

        Map<String, List<TransactionSummaryRow>> byCurrency = rows.stream()
                .collect(Collectors.groupingBy(
                        row -> row.currency() != null ? row.currency() : DEFAULT_CURRENCY,
                        TreeMap::new,
                        Collectors.toList()
                ));

        List<CurrencySummary> currencies = byCurrency.entrySet().stream()
                .map(entry -> buildCurrencySummary(entry.getKey(), entry.getValue()))
                .toList();

        return new TransactionSummaryResponse(from, to, currencies);
    }

    @Transactional(readOnly = true)
    public List<BankResponse> getBanks(Long userId) {
        Map<String, String> distinctByLower = new LinkedHashMap<>();
        for (String rawName : transactionRepository.findDistinctBankNamesByUserId(userId)) {
            String trimmed = trimToNull(rawName);
            if (trimmed != null) {
                distinctByLower.putIfAbsent(trimmed.toLowerCase(Locale.ROOT), trimmed);
            }
        }
        return distinctByLower.values().stream()
                .sorted(String.CASE_INSENSITIVE_ORDER)
                .map(BankResponse::new)
                .toList();
    }

    private static CurrencySummary buildCurrencySummary(String currency, List<TransactionSummaryRow> rows) {
        BigDecimal totalIncome = BigDecimal.ZERO;
        BigDecimal totalExpense = BigDecimal.ZERO;
        long totalCount = 0L;
        Map<String, CategorySummary> categories = new LinkedHashMap<>();

        for (TransactionSummaryRow row : rows) {
            BigDecimal amount = row.totalAmount() != null ? row.totalAmount() : BigDecimal.ZERO;
            long count = row.count();
            totalCount += count;

            if (row.transactionType() == TransactionType.INCOME) {
                totalIncome = totalIncome.add(amount);
            } else if (row.transactionType() == TransactionType.EXPENSE) {
                totalExpense = totalExpense.add(amount);
            }

            String categoryName = row.category() != null && !row.category().isBlank()
                    ? row.category()
                    : UNCATEGORIZED;
            String key = categoryName + "|" + row.transactionType();
            categories.merge(
                    key,
                    new CategorySummary(categoryName, row.transactionType(), amount, count),
                    (a, b) -> new CategorySummary(
                            a.category(),
                            a.transactionType(),
                            a.totalAmount().add(b.totalAmount()),
                            a.count() + b.count()
                    )
            );
        }

        List<CategorySummary> sortedCategories = categories.values().stream()
                .sorted(Comparator.comparing(CategorySummary::totalAmount).reversed())
                .toList();

        return new CurrencySummary(
                currency,
                totalIncome,
                totalExpense,
                totalIncome.subtract(totalExpense),
                totalCount,
                sortedCategories
        );
    }

    private Transaction findOwnedTransaction(Long userId, Long transactionId) {
        return transactionRepository.findByIdAndUserId(transactionId, userId)
                .orElseThrow(() -> new ResourceNotFoundException("Transaction not found"));
    }

    private static TransactionResponse toResponse(Transaction tx) {
        String source = tx.getEmailSyncLog() != null ? SOURCE_GMAIL : SOURCE_MANUAL;
        return new TransactionResponse(
                tx.getId(),
                tx.getAmount(),
                tx.getCurrency(),
                tx.getTransactionType(),
                tx.getCategory(),
                tx.getBankName(),
                tx.getDescription(),
                tx.getExternalReference(),
                source,
                tx.getTransactionDate(),
                tx.getCreatedAt()
        );
    }

    private static void validateDateRange(Instant from, Instant to) {
        if (from != null && to != null && from.isAfter(to)) {
            throw new IllegalArgumentException("Parameter 'from' must not be after 'to'");
        }
    }

    private static void validatePagination(int page, int size) {
        if (page < 0) {
            throw new IllegalArgumentException("Parameter 'page' must be 0 or greater");
        }
        if (size < 1 || size > MAX_PAGE_SIZE) {
            throw new IllegalArgumentException("Parameter 'size' must be between 1 and " + MAX_PAGE_SIZE);
        }
    }

    private static String normalizeOptionalCurrencyFilter(String currency) {
        String trimmed = trimToNull(currency);
        if (trimmed == null) {
            return null;
        }
        if (!ISO_CURRENCY_PATTERN.matcher(trimmed).matches()) {
            throw new IllegalArgumentException("Currency must be a 3-letter ISO code");
        }
        return trimmed.toUpperCase(Locale.ROOT);
    }

    private static String normalizeCategory(String category) {
        String trimmed = trimToNull(category);
        return trimmed == null ? null : trimmed.toUpperCase(Locale.ROOT);
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}

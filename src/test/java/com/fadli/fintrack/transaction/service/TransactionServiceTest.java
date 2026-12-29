package com.fadli.fintrack.transaction.service;

import com.fadli.fintrack.common.exception.ResourceNotFoundException;
import com.fadli.fintrack.transaction.dto.BankResponse;
import com.fadli.fintrack.transaction.dto.CreateTransactionRequest;
import com.fadli.fintrack.transaction.dto.TransactionResponse;
import com.fadli.fintrack.transaction.dto.TransactionSummaryResponse;
import com.fadli.fintrack.transaction.dto.TransactionSummaryResponse.CurrencySummary;
import com.fadli.fintrack.transaction.dto.UpdateTransactionRequest;
import com.fadli.fintrack.transaction.entity.Transaction;
import com.fadli.fintrack.transaction.entity.TransactionType;
import com.fadli.fintrack.transaction.repository.TransactionRepository;
import com.fadli.fintrack.transaction.repository.TransactionSummaryRow;
import com.fadli.fintrack.user.entity.User;
import com.fadli.fintrack.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TransactionServiceTest {

    @Mock
    private TransactionRepository transactionRepository;

    @Mock
    private UserRepository userRepository;

    private TransactionService transactionService;

    @BeforeEach
    void setUp() {
        transactionService = new TransactionService(transactionRepository, userRepository);
    }

    @Test
    void createTransactionDefaultsCurrencyNormalizesCategoryAndMarksSourceManual() {
        Long userId = 1L;
        User userRef = User.builder().id(userId).email("user@example.com").build();
        Instant txDate = Instant.parse("2026-12-26T08:00:00Z");

        when(userRepository.existsById(userId)).thenReturn(true);
        when(userRepository.getReferenceById(userId)).thenReturn(userRef);
        when(transactionRepository.save(any(Transaction.class))).thenAnswer(inv -> {
            Transaction tx = inv.getArgument(0);
            tx.setId(99L);
            tx.setCreatedAt(Instant.parse("2026-12-26T08:01:00Z"));
            return tx;
        });

        CreateTransactionRequest request = new CreateTransactionRequest(
                new BigDecimal("45000.50"),
                null,
                TransactionType.EXPENSE,
                "  food ",
                "  BCA  ",
                "  Lunch at Warung  ",
                "   ",
                txDate
        );

        TransactionResponse response = transactionService.createTransaction(userId, request);

        assertThat(response.id()).isEqualTo(99L);
        assertThat(response.amount()).isEqualByComparingTo("45000.50");
        assertThat(response.currency()).isEqualTo("IDR");
        assertThat(response.transactionType()).isEqualTo(TransactionType.EXPENSE);
        assertThat(response.category()).isEqualTo("FOOD");
        assertThat(response.bankName()).isEqualTo("BCA");
        assertThat(response.description()).isEqualTo("Lunch at Warung");
        assertThat(response.externalReference()).isNull();
        assertThat(response.source()).isEqualTo("MANUAL");
        assertThat(response.transactionDate()).isEqualTo(txDate);
    }

    @Test
    void updateTransactionAppliesOnlyNonNullFieldsAndClearsBlankOptionalStrings() {
        Long userId = 1L;
        Transaction existing = Transaction.builder()
                .id(5L)
                .amount(new BigDecimal("50000"))
                .currency("IDR")
                .transactionType(TransactionType.EXPENSE)
                .category("QRIS")
                .bankName("BCA")
                .description("Kopi")
                .externalReference("REF-1")
                .transactionDate(Instant.parse("2026-12-25T10:00:00Z"))
                .build();

        when(transactionRepository.findByIdAndUserId(5L, userId)).thenReturn(Optional.of(existing));
        when(transactionRepository.save(any(Transaction.class))).thenAnswer(inv -> inv.getArgument(0));

        UpdateTransactionRequest patch = new UpdateTransactionRequest(
                null,
                "usd",
                null,
                "savings",
                "   ",
                "   ",
                null,
                null
        );

        TransactionResponse updated = transactionService.updateTransaction(userId, 5L, patch);

        assertThat(updated.amount()).isEqualByComparingTo("50000");
        assertThat(updated.currency()).isEqualTo("USD");
        assertThat(updated.category()).isEqualTo("SAVINGS");
        assertThat(updated.bankName()).isNull();
        assertThat(updated.description()).isNull();
        assertThat(updated.externalReference()).isEqualTo("REF-1");
    }

    @Test
    void getSummarySeparatesCurrenciesMergesUncategorizedAndCalculatesExactBigDecimalBalances() {
        Long userId = 1L;
        Instant from = Instant.parse("2026-12-01T00:00:00Z");
        Instant to = Instant.parse("2026-12-31T23:59:59Z");

        when(transactionRepository.aggregateSummary(userId, from, to, null)).thenReturn(List.of(
                new TransactionSummaryRow("IDR", "SALARY", TransactionType.INCOME, new BigDecimal("7500000.00"), 1L),
                new TransactionSummaryRow("IDR", "SAVINGS", TransactionType.EXPENSE, new BigDecimal("1000000.00"), 1L),
                new TransactionSummaryRow("IDR", "FOOD", TransactionType.EXPENSE, new BigDecimal("250000.50"), 2L),
                new TransactionSummaryRow("USD", "REFUND", TransactionType.INCOME, new BigDecimal("49.95"), 1L),
                new TransactionSummaryRow("USD", null, TransactionType.EXPENSE, new BigDecimal("10.00"), 1L),
                new TransactionSummaryRow("USD", "   ", TransactionType.EXPENSE, new BigDecimal("2.40"), 1L)
        ));

        TransactionSummaryResponse summary = transactionService.getSummary(userId, from, to, null);

        assertThat(summary.from()).isEqualTo(from);
        assertThat(summary.to()).isEqualTo(to);
        assertThat(summary.currencies()).hasSize(2);

        CurrencySummary idr = summary.currencies().get(0);
        assertThat(idr.currency()).isEqualTo("IDR");
        assertThat(idr.totalIncome()).isEqualByComparingTo("7500000.00");
        assertThat(idr.totalExpense()).isEqualByComparingTo("1250000.50");
        assertThat(idr.netBalance()).isEqualByComparingTo("6249999.50");
        assertThat(idr.transactionCount()).isEqualTo(4);
        assertThat(idr.categories()).hasSize(3);
        assertThat(idr.categories().get(0).category()).isEqualTo("SALARY");
        assertThat(idr.categories().get(2).category()).isEqualTo("FOOD");
        assertThat(idr.categories().get(2).count()).isEqualTo(2);

        CurrencySummary usd = summary.currencies().get(1);
        assertThat(usd.currency()).isEqualTo("USD");
        assertThat(usd.totalIncome()).isEqualByComparingTo("49.95");
        assertThat(usd.totalExpense()).isEqualByComparingTo("12.40");
        assertThat(usd.netBalance()).isEqualByComparingTo("37.55");
        assertThat(usd.transactionCount()).isEqualTo(3);
        assertThat(usd.categories()).hasSize(2);
        assertThat(usd.categories()).anySatisfy(cat -> {
            assertThat(cat.category()).isEqualTo("UNCATEGORIZED");
            assertThat(cat.totalAmount()).isEqualByComparingTo("12.40");
            assertThat(cat.count()).isEqualTo(2);
        });
    }

    @Test
    void validatesDateRangePaginationCurrencyAndOwnership() {
        Instant start = Instant.parse("2026-12-20T00:00:00Z");
        Instant earlierEnd = Instant.parse("2026-12-10T00:00:00Z");

        assertThatThrownBy(() -> transactionService.listTransactions(1L, null, null, null, null, start, earlierEnd, null, 0, 20))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("from");

        assertThatThrownBy(() -> transactionService.listTransactions(1L, null, null, null, null, null, null, null, -1, 20))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("page");

        assertThatThrownBy(() -> transactionService.listTransactions(1L, null, null, null, null, null, null, null, 0, 101))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("size");

        assertThatThrownBy(() -> transactionService.getSummary(1L, null, null, "ID"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Currency");

        when(transactionRepository.findByIdAndUserId(999L, 1L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> transactionService.getTransaction(1L, 999L))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void getBanksReturnsDistinctNonBlankBanksDeduplicatedCaseInsensitivelyForUser() {
        Long userId = 1L;
        when(transactionRepository.findDistinctBankNamesByUserId(userId))
                .thenReturn(List.of("  ", "BCA", "bca", "Mandiri", "SeaBank"));

        List<BankResponse> banks = transactionService.getBanks(userId);

        assertThat(banks).containsExactly(
                new BankResponse("BCA"),
                new BankResponse("Mandiri"),
                new BankResponse("SeaBank")
        );
    }
}

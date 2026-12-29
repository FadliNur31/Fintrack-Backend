package com.fadli.fintrack.transaction.controller;

import com.fadli.fintrack.gmail.entity.EmailSyncLog;
import com.fadli.fintrack.gmail.entity.EmailSyncStatus;
import com.fadli.fintrack.gmail.repository.EmailSyncLogRepository;
import com.fadli.fintrack.security.JwtService;
import com.fadli.fintrack.transaction.dto.CreateTransactionRequest;
import com.fadli.fintrack.transaction.dto.UpdateTransactionRequest;
import com.fadli.fintrack.transaction.entity.Transaction;
import com.fadli.fintrack.transaction.entity.TransactionType;
import com.fadli.fintrack.transaction.repository.TransactionRepository;
import com.fadli.fintrack.user.entity.User;
import com.fadli.fintrack.user.service.UserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class TransactionIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserService userService;

    @Autowired
    private JwtService jwtService;

    @Autowired
    private TransactionRepository transactionRepository;

    @Autowired
    private EmailSyncLogRepository emailSyncLogRepository;

    @BeforeEach
    void setUp() {
        transactionRepository.deleteAll();
        emailSyncLogRepository.deleteAll();
    }

    @Test
    void unauthenticatedRequestsToTransactionEndpointsReturnJson401() throws Exception {
        mockMvc.perform(get("/api/transactions"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.success").value(false));

        mockMvc.perform(get("/api/transactions/summary"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.success").value(false));

        mockMvc.perform(get("/api/transactions/bank"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.success").value(false));

        mockMvc.perform(post("/api/transactions")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void fullCrudLifecycleAndValidationWorkEndToEnd() throws Exception {
        User user = userService.upsertGoogleUser("sub-tx-crud", "crud@example.com", "CRUD User", null);
        String jwt = jwtService.generateAccessToken(user);

        // Validation failure: negative amount & invalid currency
        CreateTransactionRequest invalidReq = new CreateTransactionRequest(
                new BigDecimal("-100"),
                "ID",
                TransactionType.EXPENSE,
                "FOOD",
                null,
                "Invalid",
                null,
                Instant.parse("2026-12-26T05:00:00Z")
        );
        mockMvc.perform(post("/api/transactions")
                        .header("Authorization", "Bearer " + jwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(invalidReq)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false));

        // Validation failure: bankName exceeds 64 chars
        CreateTransactionRequest longBankReq = new CreateTransactionRequest(
                new BigDecimal("10000.00"),
                "IDR",
                TransactionType.EXPENSE,
                "FOOD",
                "B".repeat(65),
                "Too long bank",
                null,
                Instant.parse("2026-12-26T05:00:00Z")
        );
        mockMvc.perform(post("/api/transactions")
                        .header("Authorization", "Bearer " + jwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(longBankReq)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false));

        // Create manual transaction with bankName
        CreateTransactionRequest createReq = new CreateTransactionRequest(
                new BigDecimal("42500.00"),
                "idr",
                TransactionType.EXPENSE,
                "food",
                "  BCA  ",
                "Nasi Padang",
                "CASH-001",
                Instant.parse("2026-12-26T05:00:00Z")
        );
        MvcResult createResult = mockMvc.perform(post("/api/transactions")
                        .header("Authorization", "Bearer " + jwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(createReq)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.amount").value(42500.00))
                .andExpect(jsonPath("$.data.currency").value("IDR"))
                .andExpect(jsonPath("$.data.category").value("FOOD"))
                .andExpect(jsonPath("$.data.bankName").value("BCA"))
                .andExpect(jsonPath("$.data.source").value("MANUAL"))
                .andReturn();

        Long txId = objectMapper.readTree(createResult.getResponse().getContentAsString())
                .path("data").path("id").asLong();

        // Backwards-compatible JSON request omitting bankName succeeds with null bankName
        mockMvc.perform(post("/api/transactions")
                        .header("Authorization", "Bearer " + jwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "amount": 15000.00,
                                  "transactionType": "EXPENSE",
                                  "description": "Legacy Client Payload",
                                  "transactionDate": "2026-12-26T06:00:00Z"
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.bankName").doesNotExist());

        // Get by ID
        mockMvc.perform(get("/api/transactions/{id}", txId)
                        .header("Authorization", "Bearer " + jwt))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(txId))
                .andExpect(jsonPath("$.data.bankName").value("BCA"))
                .andExpect(jsonPath("$.data.description").value("Nasi Padang"));

        // Partial update (re-categorize, change bankName and description)
        UpdateTransactionRequest updateReq = new UpdateTransactionRequest(
                new BigDecimal("45000.00"),
                null,
                null,
                "dining",
                "Mandiri",
                "Nasi Padang + Es Teh",
                null,
                null
        );
        mockMvc.perform(patch("/api/transactions/{id}", txId)
                        .header("Authorization", "Bearer " + jwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(updateReq)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.amount").value(45000.00))
                .andExpect(jsonPath("$.data.category").value("DINING"))
                .andExpect(jsonPath("$.data.bankName").value("Mandiri"))
                .andExpect(jsonPath("$.data.description").value("Nasi Padang + Es Teh"))
                .andExpect(jsonPath("$.data.externalReference").value("CASH-001"));

        // Partial update omitting bankName preserves existing bankName
        mockMvc.perform(patch("/api/transactions/{id}", txId)
                        .header("Authorization", "Bearer " + jwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"description\":\"Nasi Padang Special\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.bankName").value("Mandiri"))
                .andExpect(jsonPath("$.data.description").value("Nasi Padang Special"));

        // Partial update with blank bankName clears bankName to null
        mockMvc.perform(patch("/api/transactions/{id}", txId)
                        .header("Authorization", "Bearer " + jwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"bankName\":\"   \"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.bankName").doesNotExist());

        // Delete
        mockMvc.perform(delete("/api/transactions/{id}", txId)
                        .header("Authorization", "Bearer " + jwt))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));

        // Verify deleted -> 404
        mockMvc.perform(get("/api/transactions/{id}", txId)
                        .header("Authorization", "Bearer " + jwt))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.success").value(false));
    }

    @Test
    void filteringPaginationSummaryAndGmailSourceLabelWorkAccurately() throws Exception {
        User user = userService.upsertGoogleUser("sub-tx-filter", "filter@example.com", "Filter User", null);
        String jwt = jwtService.generateAccessToken(user);

        EmailSyncLog syncLog = emailSyncLogRepository.save(EmailSyncLog.builder()
                .user(user)
                .gmailMessageId("gmail-msg-tx-1")
                .status(EmailSyncStatus.SUCCESS)
                .build());

        transactionRepository.save(Transaction.builder()
                .user(user)
                .emailSyncLog(syncLog)
                .amount(new BigDecimal("5000000.00"))
                .currency("IDR")
                .transactionType(TransactionType.INCOME)
                .category("SALARY")
                .bankName("BCA")
                .description("Gaji Desember")
                .externalReference("SAL-2026-12")
                .transactionDate(Instant.parse("2026-12-01T02:00:00Z"))
                .build());

        transactionRepository.save(Transaction.builder()
                .user(user)
                .amount(new BigDecimal("1000000.00"))
                .currency("IDR")
                .transactionType(TransactionType.EXPENSE)
                .category("SAVINGS")
                .bankName("Jago")
                .description("Kantong Nabung")
                .transactionDate(Instant.parse("2026-12-10T03:00:00Z"))
                .build());

        transactionRepository.save(Transaction.builder()
                .user(user)
                .amount(new BigDecimal("35000.00"))
                .currency("IDR")
                .transactionType(TransactionType.EXPENSE)
                .category(null)
                .bankName("Mandiri")
                .description("Kopi Kenangan")
                .transactionDate(Instant.parse("2026-12-20T04:00:00Z"))
                .build());

        transactionRepository.save(Transaction.builder()
                .user(user)
                .amount(new BigDecimal("25.50"))
                .currency("USD")
                .transactionType(TransactionType.EXPENSE)
                .category("CLOUD")
                .description("Cloud Hosting")
                .transactionDate(Instant.parse("2026-12-22T05:00:00Z"))
                .build());

        // Paginated list (newest first, page size 2)
        mockMvc.perform(get("/api/transactions")
                        .header("Authorization", "Bearer " + jwt)
                        .param("page", "0")
                        .param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(4))
                .andExpect(jsonPath("$.data.totalPages").value(2))
                .andExpect(jsonPath("$.data.hasNext").value(true))
                .andExpect(jsonPath("$.data.items[0].description").value("Cloud Hosting"))
                .andExpect(jsonPath("$.data.items[1].description").value("Kopi Kenangan"));

        // Filter by type, category, bankName (case-insensitive), search, and verify GMAIL source
        mockMvc.perform(get("/api/transactions")
                        .header("Authorization", "Bearer " + jwt)
                        .param("type", "INCOME")
                        .param("category", "salary")
                        .param("bankName", "bca")
                        .param("search", "SAL-2026"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(1))
                .andExpect(jsonPath("$.data.items[0].source").value("GMAIL"))
                .andExpect(jsonPath("$.data.items[0].bankName").value("BCA"))
                .andExpect(jsonPath("$.data.items[0].amount").value(5000000.00));

        // Filter by bankName alone (case-insensitive)
        mockMvc.perform(get("/api/transactions")
                        .header("Authorization", "Bearer " + jwt)
                        .param("bankName", "mandiri"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(1))
                .andExpect(jsonPath("$.data.items[0].bankName").value("Mandiri"))
                .andExpect(jsonPath("$.data.items[0].description").value("Kopi Kenangan"));

        // List distinct banks used by user (sorted alphabetically, excludes null bankName)
        mockMvc.perform(get("/api/transactions/bank")
                        .header("Authorization", "Bearer " + jwt))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.length()").value(3))
                .andExpect(jsonPath("$.data[0].bankName").value("BCA"))
                .andExpect(jsonPath("$.data[1].bankName").value("Jago"))
                .andExpect(jsonPath("$.data[2].bankName").value("Mandiri"));

        // Invalid enum param returns 400 (not 500)
        mockMvc.perform(get("/api/transactions")
                        .header("Authorization", "Bearer " + jwt)
                        .param("type", "INVALID_TYPE"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false));

        // Summary grouped by currency (IDR & USD kept separate)
        mockMvc.perform(get("/api/transactions/summary")
                        .header("Authorization", "Bearer " + jwt)
                        .param("from", "2026-12-01T00:00:00Z")
                        .param("to", "2026-12-31T23:59:59Z"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.currencies.length()").value(2))
                .andExpect(jsonPath("$.data.currencies[0].currency").value("IDR"))
                .andExpect(jsonPath("$.data.currencies[0].totalIncome").value(5000000.00))
                .andExpect(jsonPath("$.data.currencies[0].totalExpense").value(1035000.00))
                .andExpect(jsonPath("$.data.currencies[0].netBalance").value(3965000.00))
                .andExpect(jsonPath("$.data.currencies[0].transactionCount").value(3))
                .andExpect(jsonPath("$.data.currencies[1].currency").value("USD"))
                .andExpect(jsonPath("$.data.currencies[1].totalExpense").value(25.50))
                .andExpect(jsonPath("$.data.currencies[1].netBalance").value(-25.50));

        // Summary with all optional filters omitted (from/to/currency all null)
        mockMvc.perform(get("/api/transactions/summary")
                        .header("Authorization", "Bearer " + jwt))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.currencies.length()").value(2))
                .andExpect(jsonPath("$.data.currencies[0].currency").value("IDR"))
                .andExpect(jsonPath("$.data.currencies[0].netBalance").value(3965000.00))
                .andExpect(jsonPath("$.data.currencies[1].currency").value("USD"))
                .andExpect(jsonPath("$.data.currencies[1].totalExpense").value(25.50));

        // Summary filtered by currency only (case-insensitive)
        mockMvc.perform(get("/api/transactions/summary")
                        .header("Authorization", "Bearer " + jwt)
                        .param("currency", "usd"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.currencies.length()").value(1))
                .andExpect(jsonPath("$.data.currencies[0].currency").value("USD"))
                .andExpect(jsonPath("$.data.currencies[0].totalExpense").value(25.50))
                .andExpect(jsonPath("$.data.currencies[0].transactionCount").value(1));
    }

    @Test
    void enforcesStrictMultiUserIsolationAcrossAllTransactionEndpoints() throws Exception {
        User userA = userService.upsertGoogleUser("sub-tx-a", "tx.a@example.com", "User A", null);
        User userB = userService.upsertGoogleUser("sub-tx-b", "tx.b@example.com", "User B", null);
        String jwtB = jwtService.generateAccessToken(userB);

        Transaction txOfA = transactionRepository.save(Transaction.builder()
                .user(userA)
                .amount(new BigDecimal("100000.00"))
                .currency("IDR")
                .transactionType(TransactionType.EXPENSE)
                .category("FOOD")
                .bankName("BCA")
                .description("Secret Dinner")
                .transactionDate(Instant.parse("2026-12-26T10:00:00Z"))
                .build());

        // User B sees empty list, empty summary, and empty banks
        mockMvc.perform(get("/api/transactions").header("Authorization", "Bearer " + jwtB))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(0));

        mockMvc.perform(get("/api/transactions/summary").header("Authorization", "Bearer " + jwtB))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.currencies.length()").value(0));

        mockMvc.perform(get("/api/transactions/bank").header("Authorization", "Bearer " + jwtB))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(0));

        // User B gets 404 when trying to view, update, or delete User A's transaction
        mockMvc.perform(get("/api/transactions/{id}", txOfA.getId())
                        .header("Authorization", "Bearer " + jwtB))
                .andExpect(status().isNotFound());

        mockMvc.perform(patch("/api/transactions/{id}", txOfA.getId())
                        .header("Authorization", "Bearer " + jwtB)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"category\":\"HACKED\"}"))
                .andExpect(status().isNotFound());

        mockMvc.perform(delete("/api/transactions/{id}", txOfA.getId())
                        .header("Authorization", "Bearer " + jwtB))
                .andExpect(status().isNotFound());

        // Confirm User A's transaction is completely untouched
        Transaction stillIntact = transactionRepository.findById(txOfA.getId()).orElseThrow();
        assertThat(stillIntact.getCategory()).isEqualTo("FOOD");
    }
}

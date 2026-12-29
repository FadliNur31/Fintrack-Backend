package com.fadli.fintrack.transaction.controller;

import com.fadli.fintrack.auth.controller.AuthController;
import com.fadli.fintrack.common.dto.ApiResponse;
import com.fadli.fintrack.transaction.dto.BankResponse;
import com.fadli.fintrack.transaction.dto.CreateTransactionRequest;
import com.fadli.fintrack.transaction.dto.TransactionPageResponse;
import com.fadli.fintrack.transaction.dto.TransactionResponse;
import com.fadli.fintrack.transaction.dto.TransactionSummaryResponse;
import com.fadli.fintrack.transaction.dto.UpdateTransactionRequest;
import com.fadli.fintrack.transaction.entity.TransactionType;
import com.fadli.fintrack.transaction.service.TransactionService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;

@RestController
@RequestMapping("/api/transactions")
@RequiredArgsConstructor
public class TransactionController {

    private final TransactionService transactionService;

    @GetMapping
    public ResponseEntity<ApiResponse<TransactionPageResponse>> listTransactions(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam(required = false) TransactionType type,
            @RequestParam(required = false) String category,
            @RequestParam(required = false) String bankName,
            @RequestParam(required = false) String currency,
            @RequestParam(required = false) Instant from,
            @RequestParam(required = false) Instant to,
            @RequestParam(required = false) String search,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {

        Long userId = AuthController.extractUserId(jwt);
        TransactionPageResponse result = transactionService.listTransactions(
                userId, type, category, bankName, currency, from, to, search, page, size
        );
        return ResponseEntity.ok(ApiResponse.success("Transactions retrieved", result));
    }

    @GetMapping("/summary")
    public ResponseEntity<ApiResponse<TransactionSummaryResponse>> getSummary(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam(required = false) Instant from,
            @RequestParam(required = false) Instant to,
            @RequestParam(required = false) String currency) {

        Long userId = AuthController.extractUserId(jwt);
        TransactionSummaryResponse summary = transactionService.getSummary(userId, from, to, currency);
        return ResponseEntity.ok(ApiResponse.success("Transaction summary retrieved", summary));
    }

    @GetMapping("/bank")
    public ResponseEntity<ApiResponse<List<BankResponse>>> getBanks(
            @AuthenticationPrincipal Jwt jwt) {

        Long userId = AuthController.extractUserId(jwt);
        List<BankResponse> banks = transactionService.getBanks(userId);
        return ResponseEntity.ok(ApiResponse.success("Banks retrieved", banks));
    }

    @GetMapping("/{id}")
    public ResponseEntity<ApiResponse<TransactionResponse>> getTransaction(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable Long id) {

        Long userId = AuthController.extractUserId(jwt);
        TransactionResponse transaction = transactionService.getTransaction(userId, id);
        return ResponseEntity.ok(ApiResponse.success("Transaction retrieved", transaction));
    }

    @PostMapping
    public ResponseEntity<ApiResponse<TransactionResponse>> createTransaction(
            @AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody CreateTransactionRequest request) {

        Long userId = AuthController.extractUserId(jwt);
        TransactionResponse created = transactionService.createTransaction(userId, request);
        return ResponseEntity
                .status(HttpStatus.CREATED)
                .body(ApiResponse.success("Transaction created", created));
    }

    @PatchMapping("/{id}")
    public ResponseEntity<ApiResponse<TransactionResponse>> updateTransaction(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable Long id,
            @Valid @RequestBody UpdateTransactionRequest request) {

        Long userId = AuthController.extractUserId(jwt);
        TransactionResponse updated = transactionService.updateTransaction(userId, id, request);
        return ResponseEntity.ok(ApiResponse.success("Transaction updated", updated));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<ApiResponse<Void>> deleteTransaction(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable Long id) {

        Long userId = AuthController.extractUserId(jwt);
        transactionService.deleteTransaction(userId, id);
        return ResponseEntity.ok(ApiResponse.success("Transaction deleted", null));
    }
}

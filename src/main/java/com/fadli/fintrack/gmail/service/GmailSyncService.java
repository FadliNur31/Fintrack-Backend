package com.fadli.fintrack.gmail.service;

import com.fadli.fintrack.common.exception.ResourceNotFoundException;
import com.fadli.fintrack.gmail.dto.GmailSyncItemResponse;
import com.fadli.fintrack.gmail.dto.GmailSyncResponse;
import com.fadli.fintrack.gmail.entity.EmailSyncLog;
import com.fadli.fintrack.gmail.entity.EmailSyncStatus;
import com.fadli.fintrack.gmail.parser.EmailParseResult;
import com.fadli.fintrack.gmail.parser.ParseStatus;
import com.fadli.fintrack.gmail.parser.ParsedTransaction;
import com.fadli.fintrack.gmail.parser.RawEmailInput;
import com.fadli.fintrack.gmail.parser.TransactionEmailParser;
import com.fadli.fintrack.gmail.repository.EmailSyncLogRepository;
import com.fadli.fintrack.transaction.entity.Transaction;
import com.fadli.fintrack.transaction.repository.TransactionRepository;
import com.fadli.fintrack.user.entity.User;
import com.fadli.fintrack.user.repository.UserRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Slf4j
@Service
public class GmailSyncService {

    private static final String ALREADY_SYNCED_REASON = "Already synced";
    private static final String MIME_DECODE_FAILED_REASON = "Failed to decode MIME email";

    private final GmailService gmailService;
    private final TransactionEmailParser transactionEmailParser;
    private final UserRepository userRepository;
    private final EmailSyncLogRepository emailSyncLogRepository;
    private final TransactionRepository transactionRepository;
    private final TransactionTemplate perEmailTransaction;

    public GmailSyncService(
            GmailService gmailService,
            TransactionEmailParser transactionEmailParser,
            UserRepository userRepository,
            EmailSyncLogRepository emailSyncLogRepository,
            TransactionRepository transactionRepository,
            PlatformTransactionManager transactionManager) {
        this.gmailService = gmailService;
        this.transactionEmailParser = transactionEmailParser;
        this.userRepository = userRepository;
        this.emailSyncLogRepository = emailSyncLogRepository;
        this.transactionRepository = transactionRepository;
        this.perEmailTransaction = new TransactionTemplate(transactionManager);
        this.perEmailTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public GmailSyncResponse syncUserEmails(Long userId) {
        if (!userRepository.existsById(userId)) {
            throw new ResourceNotFoundException("User not found");
        }
        return syncVerifiedUserEmails(userId);
    }

    GmailSyncResponse syncVerifiedUserEmails(Long userId) {
        List<String> candidateIds = gmailService.listRecentMessageIdsForUser(userId);
        if (candidateIds.isEmpty()) {
            return new GmailSyncResponse(0, 0, 0, 0, 0, List.of());
        }

        // Layer 1: Batch lookup to skip already-synced message IDs before calling Gmail messages.get
        Set<String> existingMessageIds = emailSyncLogRepository.findExistingMessageIds(userId, candidateIds);
        List<String> newMessageIds = candidateIds.stream()
                .filter(id -> !existingMessageIds.contains(id))
                .toList();

        // Fetch raw email content outside of any DB transaction
        Map<String, RawEmailInput> fetchedById = newMessageIds.isEmpty()
                ? Map.of()
                : gmailService.fetchRawEmailsForUser(userId, newMessageIds);

        List<GmailSyncItemResponse> items = new ArrayList<>(candidateIds.size());
        int imported = 0;
        int skipped = 0;
        int uncertain = 0;
        int failed = 0;

        for (String messageId : candidateIds) {
            if (existingMessageIds.contains(messageId)) {
                items.add(new GmailSyncItemResponse(messageId, EmailSyncStatus.SKIPPED, null, null, ALREADY_SYNCED_REASON));
                skipped++;
                continue;
            }

            RawEmailInput rawEmail = fetchedById.get(messageId);
            EmailParseResult parseResult = rawEmail != null ? transactionEmailParser.parse(rawEmail) : null;

            GmailSyncItemResponse item = persistSingleEmailIdempotently(userId, messageId, rawEmail, parseResult);
            items.add(item);

            switch (item.status()) {
                case SUCCESS -> imported++;
                case SKIPPED -> skipped++;
                case UNCERTAIN -> uncertain++;
                case FAILED -> failed++;
            }
        }

        log.info(
                "Completed Gmail sync for userId={}: fetched={}, imported={}, skipped={}, uncertain={}, failed={}",
                userId, candidateIds.size(), imported, skipped, uncertain, failed
        );

        return new GmailSyncResponse(candidateIds.size(), imported, skipped, uncertain, failed, items);
    }

    private GmailSyncItemResponse persistSingleEmailIdempotently(
            Long userId,
            String messageId,
            RawEmailInput rawEmail,
            EmailParseResult parseResult) {
        try {
            // Layer 2: Atomic per-email DB transaction protected by UNIQUE(user_id, gmail_message_id)
            GmailSyncItemResponse result = perEmailTransaction.execute(
                    status -> persistSingleEmail(userId, messageId, rawEmail, parseResult)
            );
            return result != null
                    ? result
                    : new GmailSyncItemResponse(messageId, EmailSyncStatus.FAILED, null, null, "Empty persistence result");
        } catch (DataIntegrityViolationException ex) {
            log.info("Concurrent duplicate sync detected for userId={}, messageId={}; skipping", userId, messageId);
            return new GmailSyncItemResponse(messageId, EmailSyncStatus.SKIPPED, null, null, ALREADY_SYNCED_REASON);
        }
    }

    private GmailSyncItemResponse persistSingleEmail(
            Long userId,
            String messageId,
            RawEmailInput rawEmail,
            EmailParseResult parseResult) {
        User userRef = userRepository.getReferenceById(userId);

        if (rawEmail == null || parseResult == null) {
            saveSyncLog(userRef, messageId, EmailSyncStatus.FAILED, MIME_DECODE_FAILED_REASON);
            return new GmailSyncItemResponse(messageId, EmailSyncStatus.FAILED, null, null, MIME_DECODE_FAILED_REASON);
        }

        if (parseResult.status() == ParseStatus.NOT_A_TRANSACTION) {
            saveSyncLog(userRef, messageId, EmailSyncStatus.SKIPPED, parseResult.reason());
            return new GmailSyncItemResponse(messageId, EmailSyncStatus.SKIPPED, null, null, parseResult.reason());
        }

        if (parseResult.status() == ParseStatus.UNCERTAIN) {
            saveSyncLog(userRef, messageId, EmailSyncStatus.UNCERTAIN, parseResult.reason());
            return new GmailSyncItemResponse(messageId, EmailSyncStatus.UNCERTAIN, null, null, parseResult.reason());
        }

        ParsedTransaction parsed = parseResult.transaction();
        EmailSyncLog savedLog = saveSyncLog(userRef, messageId, EmailSyncStatus.SUCCESS, null);
        Transaction savedTransaction = transactionRepository.save(
                Transaction.builder()
                        .user(userRef)
                        .emailSyncLog(savedLog)
                        .amount(parsed.amount())
                        .currency(parsed.currency())
                        .transactionType(parsed.transactionType())
                        .category(parsed.category())
                        .bankName(parsed.bankName())
                        .description(parsed.description())
                        .externalReference(parsed.externalReference())
                        .transactionDate(parsed.transactionDate())
                        .build()
        );

        return new GmailSyncItemResponse(messageId, EmailSyncStatus.SUCCESS, savedTransaction.getId(), parsed, null);
    }

    private EmailSyncLog saveSyncLog(User userRef, String messageId, EmailSyncStatus status, String errorMessage) {
        return emailSyncLogRepository.saveAndFlush(EmailSyncLog.builder()
                .user(userRef)
                .gmailMessageId(messageId)
                .status(status)
                .errorMessage(errorMessage)
                .build());
    }
}

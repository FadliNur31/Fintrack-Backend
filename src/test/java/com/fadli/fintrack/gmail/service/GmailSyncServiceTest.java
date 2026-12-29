package com.fadli.fintrack.gmail.service;

import com.fadli.fintrack.common.exception.ExternalServiceException;
import com.fadli.fintrack.gmail.dto.GmailSyncResponse;
import com.fadli.fintrack.gmail.entity.EmailSyncLog;
import com.fadli.fintrack.gmail.entity.EmailSyncStatus;
import com.fadli.fintrack.gmail.parser.RawEmailInput;
import com.fadli.fintrack.gmail.parser.TransactionEmailParser;
import com.fadli.fintrack.gmail.repository.EmailSyncLogRepository;
import com.fadli.fintrack.transaction.entity.Transaction;
import com.fadli.fintrack.transaction.repository.TransactionRepository;
import com.fadli.fintrack.user.entity.User;
import com.fadli.fintrack.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.PlatformTransactionManager;

import java.time.Instant;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class GmailSyncServiceTest {

    @Mock
    private GmailService gmailService;

    @Mock
    private UserRepository userRepository;

    @Mock
    private EmailSyncLogRepository emailSyncLogRepository;

    @Mock
    private TransactionRepository transactionRepository;

    @Mock
    private PlatformTransactionManager transactionManager;

    private GmailSyncService gmailSyncService;

    @BeforeEach
    void setUp() {
        TransactionEmailParser parser = new TransactionEmailParser(ZoneId.of("Asia/Jakarta"));
        gmailSyncService = new GmailSyncService(
                gmailService,
                parser,
                userRepository,
                emailSyncLogRepository,
                transactionRepository,
                transactionManager
        );
    }

    @Test
    void syncUserEmailsSkipsAlreadySyncedIdsAndCategorizesAllNewOutcomes() {
        Long userId = 10L;
        User userRef = User.builder().id(userId).email("user@example.com").build();

        when(userRepository.existsById(userId)).thenReturn(true);
        when(userRepository.getReferenceById(userId)).thenReturn(userRef);
        when(gmailService.listRecentMessageIdsForUser(userId))
                .thenReturn(List.of("msg-old", "msg-valid", "msg-otp", "msg-uncertain", "msg-corrupt"));
        when(emailSyncLogRepository.findExistingMessageIds(userId, List.of("msg-old", "msg-valid", "msg-otp", "msg-uncertain", "msg-corrupt")))
                .thenReturn(Set.of("msg-old"));

        Map<String, RawEmailInput> fetched = new LinkedHashMap<>();
        fetched.put("msg-valid", new RawEmailInput(
                "msg-valid",
                "bca@bca.co.id",
                "Transfer Berhasil",
                "Transfer ke Rekening BCA\nPenerima: Budi\nNominal: IDR 150,000.00\nTanggal: 26 Dec 2026 14:30:05 WIB\nNo. Referensi: REF2026001",
                Instant.parse("2026-12-26T07:31:00Z")
        ));
        fetched.put("msg-otp", new RawEmailInput(
                "msg-otp",
                "noreply@bank.id",
                "Kode OTP Anda",
                "Kode OTP Anda adalah 123456.",
                Instant.parse("2026-12-26T07:32:00Z")
        ));
        fetched.put("msg-uncertain", new RawEmailInput(
                "msg-uncertain",
                "alerts@bank.id",
                "Notifikasi Transaksi",
                "Transaksi berhasil sebesar Rp 90.000 pada 26/12/2026 10:00 WIB.",
                Instant.parse("2026-12-26T03:01:00Z")
        ));

        when(gmailService.fetchRawEmailsForUser(userId, List.of("msg-valid", "msg-otp", "msg-uncertain", "msg-corrupt")))
                .thenReturn(fetched);

        AtomicLong logIdSeq = new AtomicLong(100);
        when(emailSyncLogRepository.saveAndFlush(any(EmailSyncLog.class))).thenAnswer(inv -> {
            EmailSyncLog entry = inv.getArgument(0);
            entry.setId(logIdSeq.incrementAndGet());
            return entry;
        });
        java.util.concurrent.atomic.AtomicReference<Transaction> savedTxRef = new java.util.concurrent.atomic.AtomicReference<>();
        when(transactionRepository.save(any(Transaction.class))).thenAnswer(inv -> {
            Transaction tx = inv.getArgument(0);
            tx.setId(501L);
            savedTxRef.set(tx);
            return tx;
        });

        GmailSyncResponse response = gmailSyncService.syncUserEmails(userId);

        assertThat(response.fetched()).isEqualTo(5);
        assertThat(response.imported()).isEqualTo(1);
        assertThat(response.skipped()).isEqualTo(2);
        assertThat(response.uncertain()).isEqualTo(1);
        assertThat(response.failed()).isEqualTo(1);
        assertThat(response.items()).hasSize(5);
        assertThat(response.items().get(0).status()).isEqualTo(EmailSyncStatus.SKIPPED);
        assertThat(response.items().get(0).reason()).isEqualTo("Already synced");
        assertThat(response.items().get(1).status()).isEqualTo(EmailSyncStatus.SUCCESS);
        assertThat(response.items().get(1).transactionId()).isEqualTo(501L);
        assertThat(response.items().get(1).parsedTransaction().amount()).isEqualByComparingTo("150000.00");
        assertThat(response.items().get(1).parsedTransaction().bankName()).isEqualTo("BCA");
        assertThat(savedTxRef.get().getBankName()).isEqualTo("BCA");
        assertThat(response.items().get(2).status()).isEqualTo(EmailSyncStatus.SKIPPED);
        assertThat(response.items().get(3).status()).isEqualTo(EmailSyncStatus.UNCERTAIN);
        assertThat(response.items().get(4).status()).isEqualTo(EmailSyncStatus.FAILED);

        verify(gmailService).fetchRawEmailsForUser(userId, List.of("msg-valid", "msg-otp", "msg-uncertain", "msg-corrupt"));
    }

    @Test
    void handlesConcurrentRaceConditionDataIntegrityViolationAsSkipped() {
        Long userId = 10L;
        User userRef = User.builder().id(userId).email("user@example.com").build();

        when(userRepository.existsById(userId)).thenReturn(true);
        when(userRepository.getReferenceById(userId)).thenReturn(userRef);
        when(gmailService.listRecentMessageIdsForUser(userId)).thenReturn(List.of("msg-race"));
        when(emailSyncLogRepository.findExistingMessageIds(userId, List.of("msg-race"))).thenReturn(Set.of());
        when(gmailService.fetchRawEmailsForUser(userId, List.of("msg-race"))).thenReturn(Map.of(
                "msg-race",
                new RawEmailInput(
                        "msg-race",
                        "bca@bca.co.id",
                        "Pembayaran QRIS Berhasil",
                        "Merchant: Kopi\nNominal: Rp 30.000\nTanggal: 26/12/2026 10:00 WIB",
                        null
                )
        ));
        when(emailSyncLogRepository.saveAndFlush(any(EmailSyncLog.class)))
                .thenThrow(new DataIntegrityViolationException("duplicate key uq_email_sync_user_message"));

        GmailSyncResponse response = gmailSyncService.syncUserEmails(userId);

        assertThat(response.imported()).isEqualTo(0);
        assertThat(response.skipped()).isEqualTo(1);
        assertThat(response.items().getFirst().status()).isEqualTo(EmailSyncStatus.SKIPPED);
        assertThat(response.items().getFirst().reason()).isEqualTo("Already synced");
        verify(transactionRepository, never()).save(any());
    }

    @Test
    void doesNotLockMessagesWhenTransientGmailApiErrorOccurs() {
        Long userId = 10L;
        when(userRepository.existsById(userId)).thenReturn(true);
        when(gmailService.listRecentMessageIdsForUser(userId)).thenReturn(List.of("msg-1"));
        when(emailSyncLogRepository.findExistingMessageIds(userId, List.of("msg-1"))).thenReturn(Set.of());
        when(gmailService.fetchRawEmailsForUser(userId, List.of("msg-1")))
                .thenThrow(new ExternalServiceException("Gmail API returned HTTP 503"));

        assertThatThrownBy(() -> gmailSyncService.syncUserEmails(userId))
                .isInstanceOf(ExternalServiceException.class);

        verify(emailSyncLogRepository, never()).saveAndFlush(any());
        verify(transactionRepository, never()).save(any());
    }
}

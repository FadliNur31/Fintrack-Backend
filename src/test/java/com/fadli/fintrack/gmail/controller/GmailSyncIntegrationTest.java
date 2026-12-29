package com.fadli.fintrack.gmail.controller;

import com.fadli.fintrack.gmail.entity.EmailSyncLog;
import com.fadli.fintrack.gmail.entity.EmailSyncStatus;
import com.fadli.fintrack.gmail.repository.EmailSyncLogRepository;
import com.fadli.fintrack.gmail.service.GmailService;
import com.fadli.fintrack.gmail.parser.RawEmailInput;
import com.fadli.fintrack.transaction.entity.Transaction;
import com.fadli.fintrack.user.entity.User;
import com.fadli.fintrack.transaction.repository.TransactionRepository;
import com.fadli.fintrack.security.JwtService;
import com.fadli.fintrack.user.service.UserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class GmailSyncIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserService userService;

    @Autowired
    private JwtService jwtService;

    @Autowired
    private EmailSyncLogRepository emailSyncLogRepository;

    @Autowired
    private TransactionRepository transactionRepository;

    @MockitoBean
    private GmailService gmailService;

    @BeforeEach
    void setUp() {
        transactionRepository.deleteAll();
        emailSyncLogRepository.deleteAll();
        reset(gmailService);
    }

    @Test
    void unauthenticatedSyncEndpointReturnsJson401() throws Exception {
        mockMvc.perform(post("/api/gmail/sync"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.success").value(false));
    }

    @Test
    void syncEndpointIsIdempotentAcrossRepeatedCallsAndPreventsZombieTransactions() throws Exception {
        User user = userService.upsertGoogleUser("sub-sync-1", "sync@example.com", "Sync User", null);
        String jwt = jwtService.generateAccessToken(user);

        List<String> ids = List.of("msg-s-1", "msg-s-2", "msg-s-3");
        Map<String, RawEmailInput> fetched = new LinkedHashMap<>();
        fetched.put("msg-s-1", new RawEmailInput(
                "msg-s-1",
                "noreply@seabank.co.id",
                "Pembayaran QRIS Berhasil",
                "Merchant: Kopi Kenangan\nNominal: Rp 35.000\nTanggal Transaksi: 26/12/2026 11:20 WIB\nRRN: 001122334455",
                Instant.parse("2026-12-26T04:21:00Z")
        ));
        fetched.put("msg-s-2", new RawEmailInput(
                "msg-s-2",
                "noreply@bank.id",
                "Kode OTP Anda",
                "Kode OTP Anda adalah 112233.",
                Instant.parse("2026-12-26T04:22:00Z")
        ));
        fetched.put("msg-s-3", new RawEmailInput(
                "msg-s-3",
                "alerts@bank.id",
                "Notifikasi Transaksi",
                "Transaksi berhasil sebesar Rp 80.000 pada 26/12/2026 12:00 WIB.",
                Instant.parse("2026-12-26T05:01:00Z")
        ));

        when(gmailService.listRecentMessageIdsForUser(user.getId())).thenReturn(ids);
        when(gmailService.fetchRawEmailsForUser(user.getId(), ids)).thenReturn(fetched);

        // First sync: imports 1 transaction, skips 1 OTP, logs 1 uncertain
        mockMvc.perform(post("/api/gmail/sync")
                        .header("Authorization", "Bearer " + jwt))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.fetched").value(3))
                .andExpect(jsonPath("$.data.imported").value(1))
                .andExpect(jsonPath("$.data.skipped").value(1))
                .andExpect(jsonPath("$.data.uncertain").value(1))
                .andExpect(jsonPath("$.data.failed").value(0))
                .andExpect(jsonPath("$.data.items[0].status").value("SUCCESS"))
                .andExpect(jsonPath("$.data.items[0].transactionId").isNumber())
                .andExpect(jsonPath("$.data.items[0].parsedTransaction.amount").value(35000))
                .andExpect(jsonPath("$.data.items[0].parsedTransaction.category").value("QRIS"))
                .andExpect(jsonPath("$.data.items[0].parsedTransaction.bankName").value("SeaBank"))
                .andExpect(jsonPath("$.data.items[1].status").value("SKIPPED"))
                .andExpect(jsonPath("$.data.items[2].status").value("UNCERTAIN"));

        List<Transaction> savedTransactions = transactionRepository.findByUserIdOrderByTransactionDateDesc(user.getId());
        List<EmailSyncLog> savedLogs = emailSyncLogRepository.findByUserIdOrderBySyncedAtDesc(user.getId());
        assertThat(savedTransactions).hasSize(1);
        assertThat(savedTransactions.getFirst().getBankName()).isEqualTo("SeaBank");
        assertThat(savedLogs).hasSize(3);
        assertThat(savedLogs).extracting(EmailSyncLog::getStatus)
                .containsExactlyInAnyOrder(EmailSyncStatus.SUCCESS, EmailSyncStatus.SKIPPED, EmailSyncStatus.UNCERTAIN);

        // Second sync: must skip all 3 without calling fetchRawEmailsForUser
        reset(gmailService);
        when(gmailService.listRecentMessageIdsForUser(user.getId())).thenReturn(ids);

        mockMvc.perform(post("/api/gmail/sync")
                        .header("Authorization", "Bearer " + jwt))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.fetched").value(3))
                .andExpect(jsonPath("$.data.imported").value(0))
                .andExpect(jsonPath("$.data.skipped").value(3))
                .andExpect(jsonPath("$.data.items[0].reason").value("Already synced"));

        verify(gmailService, never()).fetchRawEmailsForUser(eq(user.getId()), anyList());
        assertThat(transactionRepository.findByUserIdOrderByTransactionDateDesc(user.getId())).hasSize(1);

        // Zombie transaction protection: user deletes the transaction, then syncs again -> stays deleted
        transactionRepository.deleteAll(savedTransactions);
        assertThat(transactionRepository.findByUserIdOrderByTransactionDateDesc(user.getId())).isEmpty();

        mockMvc.perform(post("/api/gmail/sync")
                        .header("Authorization", "Bearer " + jwt))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.imported").value(0))
                .andExpect(jsonPath("$.data.skipped").value(3));

        assertThat(transactionRepository.findByUserIdOrderByTransactionDateDesc(user.getId())).isEmpty();
    }

    @Test
    void syncIsolatesUsersEvenWhenGmailMessageIdsMatch() throws Exception {
        User userA = userService.upsertGoogleUser("sub-iso-a", "iso.a@example.com", "User A", null);
        User userB = userService.upsertGoogleUser("sub-iso-b", "iso.b@example.com", "User B", null);
        String jwtA = jwtService.generateAccessToken(userA);
        String jwtB = jwtService.generateAccessToken(userB);

        RawEmailInput email = new RawEmailInput(
                "shared-msg-id",
                "alerts@bank.id",
                "Pembayaran Berhasil",
                "Merchant: Toko A\nNominal: Rp 50.000\nTanggal: 26/12/2026 09:00 WIB",
                null
        );

        when(gmailService.listRecentMessageIdsForUser(userA.getId())).thenReturn(List.of("shared-msg-id"));
        when(gmailService.fetchRawEmailsForUser(userA.getId(), List.of("shared-msg-id")))
                .thenReturn(Map.of("shared-msg-id", email));

        when(gmailService.listRecentMessageIdsForUser(userB.getId())).thenReturn(List.of("shared-msg-id"));
        when(gmailService.fetchRawEmailsForUser(userB.getId(), List.of("shared-msg-id")))
                .thenReturn(Map.of("shared-msg-id", email));

        mockMvc.perform(post("/api/gmail/sync").header("Authorization", "Bearer " + jwtA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.imported").value(1));

        mockMvc.perform(post("/api/gmail/sync").header("Authorization", "Bearer " + jwtB))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.imported").value(1));

        assertThat(transactionRepository.findByUserIdOrderByTransactionDateDesc(userA.getId())).hasSize(1);
        assertThat(transactionRepository.findByUserIdOrderByTransactionDateDesc(userB.getId())).hasSize(1);
    }
}

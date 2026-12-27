package com.fadli.fintrack.gmail.service;

import com.fadli.fintrack.auth.service.GoogleTokenService;
import com.fadli.fintrack.common.exception.ExternalServiceException;
import com.fadli.fintrack.common.exception.GoogleAccountNotConnectedException;
import com.fadli.fintrack.gmail.dto.GmailSyncResponse;
import com.fadli.fintrack.user.entity.User;
import com.fadli.fintrack.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;

@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(
        prefix = "fintrack.gmail.sync",
        name = "enabled",
        havingValue = "true",
        matchIfMissing = true
)
public class GmailSyncScheduler {

    private final UserRepository userRepository;
    private final GoogleTokenService googleTokenService;
    private final GmailSyncService gmailSyncService;

    @Scheduled(
            fixedDelayString = "${fintrack.gmail.sync.fixed-delay-ms:18000000}",
            initialDelayString = "${fintrack.gmail.sync.initial-delay-ms:60000}"
    )
    public void syncAllConnectedUsers() {
        List<User> users = userRepository.findAll();
        if (users.isEmpty()) {
            return;
        }

        int syncedUsers = 0;
        int totalImported = 0;

        for (User user : users) {
            Long userId = user.getId();
            if (!googleTokenService.isGoogleConnected(userId)) {
                continue;
            }
            try {
                GmailSyncResponse response = gmailSyncService.syncUserEmails(userId);
                syncedUsers++;
                totalImported += response.imported();
            } catch (GoogleAccountNotConnectedException ex) {
                log.warn("Scheduled Gmail sync skipped for userId={}: Google authorization missing or revoked", userId);
            } catch (ExternalServiceException ex) {
                log.warn("Scheduled Gmail sync failed temporarily for userId={}: {}", userId, ex.getMessage());
            } catch (Exception ex) {
                log.error("Unexpected error during scheduled Gmail sync for userId={}", userId, ex);
            }
        }

        if (syncedUsers > 0) {
            log.info("Scheduled Gmail sync finished: usersSynced={}, totalImported={}", syncedUsers, totalImported);
        }
    }
}

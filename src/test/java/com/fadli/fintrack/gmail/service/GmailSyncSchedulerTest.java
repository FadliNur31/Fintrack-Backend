package com.fadli.fintrack.gmail.service;

import com.fadli.fintrack.auth.service.GoogleTokenService;
import com.fadli.fintrack.common.exception.ExternalServiceException;
import com.fadli.fintrack.common.exception.GoogleAccountNotConnectedException;
import com.fadli.fintrack.gmail.dto.GmailSyncResponse;
import com.fadli.fintrack.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class GmailSyncSchedulerTest {

    @Mock
    private UserRepository userRepository;

    @Mock
    private GmailSyncService gmailSyncService;

    private GmailSyncScheduler scheduler;

    @BeforeEach
    void setUp() {
        scheduler = new GmailSyncScheduler(userRepository, gmailSyncService);
    }

    @Test
    void syncsOnlyConnectedUsersReturnedBySingleQuery() {
        when(userRepository.findConnectedUserIds(GoogleTokenService.GOOGLE_REGISTRATION_ID))
                .thenReturn(List.of(1L));
        when(gmailSyncService.syncVerifiedUserEmails(1L))
                .thenReturn(new GmailSyncResponse(2, 1, 1, 0, 0, List.of()));

        scheduler.syncAllConnectedUsers();

        verify(gmailSyncService).syncVerifiedUserEmails(1L);
    }

    @Test
    void doesNothingWhenNoUsersAreConnected() {
        when(userRepository.findConnectedUserIds(GoogleTokenService.GOOGLE_REGISTRATION_ID))
                .thenReturn(List.of());

        scheduler.syncAllConnectedUsers();

        verifyNoInteractions(gmailSyncService);
    }

    @Test
    void isolatesFailuresPerUserSoOtherUsersStillSync() {
        when(userRepository.findConnectedUserIds(GoogleTokenService.GOOGLE_REGISTRATION_ID))
                .thenReturn(List.of(1L, 2L, 3L));

        when(gmailSyncService.syncVerifiedUserEmails(1L))
                .thenThrow(new GoogleAccountNotConnectedException("Revoked"));
        when(gmailSyncService.syncVerifiedUserEmails(2L))
                .thenThrow(new ExternalServiceException("Gmail 503"));
        when(gmailSyncService.syncVerifiedUserEmails(3L))
                .thenReturn(new GmailSyncResponse(1, 1, 0, 0, 0, List.of()));

        scheduler.syncAllConnectedUsers();

        verify(gmailSyncService).syncVerifiedUserEmails(1L);
        verify(gmailSyncService).syncVerifiedUserEmails(2L);
        verify(gmailSyncService).syncVerifiedUserEmails(3L);
    }
}

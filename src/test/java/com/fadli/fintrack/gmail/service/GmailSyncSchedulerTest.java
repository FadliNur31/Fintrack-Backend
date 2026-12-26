package com.fadli.fintrack.gmail.service;

import com.fadli.fintrack.auth.service.GoogleTokenService;
import com.fadli.fintrack.common.exception.ExternalServiceException;
import com.fadli.fintrack.common.exception.GoogleAccountNotConnectedException;
import com.fadli.fintrack.gmail.dto.GmailSyncResponse;
import com.fadli.fintrack.user.entity.User;
import com.fadli.fintrack.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class GmailSyncSchedulerTest {

    @Mock
    private UserRepository userRepository;

    @Mock
    private GoogleTokenService googleTokenService;

    @Mock
    private GmailSyncService gmailSyncService;

    private GmailSyncScheduler scheduler;

    @BeforeEach
    void setUp() {
        scheduler = new GmailSyncScheduler(userRepository, googleTokenService, gmailSyncService);
    }

    @Test
    void syncsOnlyConnectedUsersAndSkipsUnconnectedUsers() {
        User connected = User.builder().id(1L).email("a@example.com").build();
        User unconnected = User.builder().id(2L).email("b@example.com").build();

        when(userRepository.findAll()).thenReturn(List.of(connected, unconnected));
        when(googleTokenService.isGoogleConnected(1L)).thenReturn(true);
        when(googleTokenService.isGoogleConnected(2L)).thenReturn(false);
        when(gmailSyncService.syncUserEmails(1L))
                .thenReturn(new GmailSyncResponse(2, 1, 1, 0, 0, List.of()));

        scheduler.syncAllConnectedUsers();

        verify(gmailSyncService).syncUserEmails(1L);
        verify(gmailSyncService, never()).syncUserEmails(2L);
    }

    @Test
    void isolatesFailuresPerUserSoOtherUsersStillSync() {
        User revokedUser = User.builder().id(1L).email("revoked@example.com").build();
        User failingApiUser = User.builder().id(2L).email("apierr@example.com").build();
        User healthyUser = User.builder().id(3L).email("ok@example.com").build();

        when(userRepository.findAll()).thenReturn(List.of(revokedUser, failingApiUser, healthyUser));
        when(googleTokenService.isGoogleConnected(1L)).thenReturn(true);
        when(googleTokenService.isGoogleConnected(2L)).thenReturn(true);
        when(googleTokenService.isGoogleConnected(3L)).thenReturn(true);

        when(gmailSyncService.syncUserEmails(1L))
                .thenThrow(new GoogleAccountNotConnectedException("Revoked"));
        when(gmailSyncService.syncUserEmails(2L))
                .thenThrow(new ExternalServiceException("Gmail 503"));
        when(gmailSyncService.syncUserEmails(3L))
                .thenReturn(new GmailSyncResponse(1, 1, 0, 0, 0, List.of()));

        scheduler.syncAllConnectedUsers();

        verify(gmailSyncService).syncUserEmails(1L);
        verify(gmailSyncService).syncUserEmails(2L);
        verify(gmailSyncService).syncUserEmails(3L);
    }
}

package com.fadli.fintrack.auth.service;

import com.fadli.fintrack.common.exception.GoogleAccountNotConnectedException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.client.ClientAuthorizationException;
import org.springframework.security.oauth2.client.OAuth2AuthorizeRequest;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClient;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientManager;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientService;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.OAuth2AccessToken;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2RefreshToken;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class GoogleTokenServiceTest {

    @Mock
    private OAuth2AuthorizedClientService authorizedClientService;

    @Mock
    private OAuth2AuthorizedClientManager authorizedClientManager;

    private GoogleTokenService googleTokenService;
    private ClientRegistration googleRegistration;

    @BeforeEach
    void setUp() {
        googleTokenService = new GoogleTokenService(authorizedClientService, authorizedClientManager);
        googleRegistration = ClientRegistration.withRegistrationId("google")
                .clientId("client-id")
                .clientSecret("client-secret")
                .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                .redirectUri("{baseUrl}/login/oauth2/code/{registrationId}")
                .authorizationUri("https://accounts.google.com/o/oauth2/v2/auth")
                .tokenUri("https://oauth2.googleapis.com/token")
                .build();
    }

    @Test
    void bindGoogleClientPreservesExistingRefreshTokenWhenNewLoginOmitsIt() {
        OAuth2AccessToken newAccess = new OAuth2AccessToken(
                OAuth2AccessToken.TokenType.BEARER,
                "new-access-token",
                Instant.now(),
                Instant.now().plusSeconds(3600)
        );
        OAuth2RefreshToken existingRefresh = new OAuth2RefreshToken("existing-refresh-token", Instant.now().minusSeconds(86400));

        OAuth2AuthorizedClient incomingWithoutRefresh = new OAuth2AuthorizedClient(
                googleRegistration, "google-sub-99", newAccess, null
        );
        OAuth2AuthorizedClient storedWithRefresh = new OAuth2AuthorizedClient(
                googleRegistration, "7", newAccess, existingRefresh
        );

        when(authorizedClientService.loadAuthorizedClient("google", "google-sub-99"))
                .thenReturn(incomingWithoutRefresh);
        when(authorizedClientService.loadAuthorizedClient("google", "7"))
                .thenReturn(storedWithRefresh);

        googleTokenService.bindGoogleClientToUser(7L, "google-sub-99");

        ArgumentCaptor<OAuth2AuthorizedClient> clientCaptor = ArgumentCaptor.forClass(OAuth2AuthorizedClient.class);
        verify(authorizedClientService).saveAuthorizedClient(clientCaptor.capture(), any(Authentication.class));
        verify(authorizedClientService).removeAuthorizedClient("google", "google-sub-99");

        OAuth2AuthorizedClient saved = clientCaptor.getValue();
        assertThat(saved.getPrincipalName()).isEqualTo("7");
        assertThat(saved.getAccessToken().getTokenValue()).isEqualTo("new-access-token");
        assertThat(saved.getRefreshToken()).isNotNull();
        assertThat(saved.getRefreshToken().getTokenValue()).isEqualTo("existing-refresh-token");
    }

    @Test
    void getValidAccessTokenThrowsWhenTokenRevokedOrMissing() {
        when(authorizedClientManager.authorize(any(OAuth2AuthorizeRequest.class)))
                .thenThrow(new ClientAuthorizationException(new OAuth2Error("invalid_grant"), "google"));

        assertThatThrownBy(() -> googleTokenService.getValidAccessToken(7L))
                .isInstanceOf(GoogleAccountNotConnectedException.class);
    }

    @Test
    void getValidAccessTokenReturnsAuthorizedToken() {
        OAuth2AccessToken accessToken = new OAuth2AccessToken(
                OAuth2AccessToken.TokenType.BEARER,
                "refreshed-google-token",
                Instant.now(),
                Instant.now().plusSeconds(3600)
        );
        OAuth2AuthorizedClient client = new OAuth2AuthorizedClient(googleRegistration, "7", accessToken);
        when(authorizedClientManager.authorize(any(OAuth2AuthorizeRequest.class))).thenReturn(client);

        assertThat(googleTokenService.getValidAccessToken(7L)).isEqualTo("refreshed-google-token");
        assertThat(googleTokenService.isGoogleConnected(7L)).isFalse();
        when(authorizedClientService.loadAuthorizedClient(eq("google"), eq("7"))).thenReturn(client);
        assertThat(googleTokenService.isGoogleConnected(7L)).isTrue();
    }
}

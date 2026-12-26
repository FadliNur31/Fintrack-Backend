package com.fadli.fintrack.auth.service;

import com.fadli.fintrack.common.exception.GoogleAccountNotConnectedException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.client.ClientAuthorizationException;
import org.springframework.security.oauth2.client.OAuth2AuthorizeRequest;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClient;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientManager;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientService;
import org.springframework.security.oauth2.core.OAuth2RefreshToken;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
public class GoogleTokenService {

    public static final String GOOGLE_REGISTRATION_ID = "google";

    private final OAuth2AuthorizedClientService authorizedClientService;
    private final OAuth2AuthorizedClientManager authorizedClientManager;

    @Transactional
    public void bindGoogleClientToUser(Long userId, String oauthPrincipalName) {
        String userPrincipalName = String.valueOf(userId);
        OAuth2AuthorizedClient oauthClient = authorizedClientService.loadAuthorizedClient(
                GOOGLE_REGISTRATION_ID,
                oauthPrincipalName
        );
        if (oauthClient == null) {
            log.warn("No Google OAuth2AuthorizedClient found after login for userId={}", userId);
            return;
        }

        OAuth2RefreshToken refreshToken = oauthClient.getRefreshToken();
        if (refreshToken == null) {
            OAuth2AuthorizedClient existingUserClient = authorizedClientService.loadAuthorizedClient(
                    GOOGLE_REGISTRATION_ID,
                    userPrincipalName
            );
            if (existingUserClient != null) {
                refreshToken = existingUserClient.getRefreshToken();
            }
        }

        OAuth2AuthorizedClient reboundClient = new OAuth2AuthorizedClient(
                oauthClient.getClientRegistration(),
                userPrincipalName,
                oauthClient.getAccessToken(),
                refreshToken
        );

        Authentication userPrincipal = UsernamePasswordAuthenticationToken.authenticated(
                userPrincipalName,
                "N/A",
                List.of()
        );
        authorizedClientService.saveAuthorizedClient(reboundClient, userPrincipal);

        if (!userPrincipalName.equals(oauthPrincipalName)) {
            authorizedClientService.removeAuthorizedClient(GOOGLE_REGISTRATION_ID, oauthPrincipalName);
        }
    }

    public boolean isGoogleConnected(Long userId) {
        OAuth2AuthorizedClient client = authorizedClientService.loadAuthorizedClient(
                GOOGLE_REGISTRATION_ID,
                String.valueOf(userId)
        );
        return client != null && client.getAccessToken() != null;
    }

    public String getValidAccessToken(Long userId) {
        String userPrincipalName = String.valueOf(userId);
        OAuth2AuthorizeRequest authorizeRequest = OAuth2AuthorizeRequest
                .withClientRegistrationId(GOOGLE_REGISTRATION_ID)
                .principal(userPrincipalName)
                .build();

        try {
            OAuth2AuthorizedClient authorizedClient = authorizedClientManager.authorize(authorizeRequest);
            if (authorizedClient == null || authorizedClient.getAccessToken() == null) {
                throw new GoogleAccountNotConnectedException(
                        "Google account is not connected. Please authenticate via Google OAuth2."
                );
            }
            return authorizedClient.getAccessToken().getTokenValue();
        } catch (ClientAuthorizationException ex) {
            log.warn("Google OAuth2 token refresh/authorization failed for userId={}: {}", userId, ex.getError().getErrorCode());
            throw new GoogleAccountNotConnectedException(
                    "Google authorization expired or was revoked. Please re-authenticate via Google OAuth2."
            );
        }
    }
}

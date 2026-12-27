package com.fadli.fintrack.auth.controller;

import com.fadli.fintrack.auth.dto.AuthCodeIssuedResponse;
import com.fadli.fintrack.auth.dto.RefreshTokenRequest;
import com.fadli.fintrack.auth.dto.TokenExchangeRequest;
import com.fadli.fintrack.auth.repository.AuthCodeRepository;
import com.fadli.fintrack.auth.repository.RefreshTokenRepository;
import com.fadli.fintrack.auth.service.AuthService;
import com.fadli.fintrack.user.entity.User;
import com.fadli.fintrack.security.JwtService;
import com.fadli.fintrack.security.MobileOAuth2AuthorizationRequestResolver;
import com.fadli.fintrack.security.OAuth2LoginSuccessHandler;
import com.fadli.fintrack.security.TokenHashUtils;
import com.fadli.fintrack.user.service.UserService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClient;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientService;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.core.OAuth2AccessToken;
import org.springframework.security.oauth2.core.OAuth2RefreshToken;
import org.springframework.security.oauth2.core.user.DefaultOAuth2User;
import org.springframework.security.oauth2.core.user.OAuth2User;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AuthAndSecurityIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserService userService;

    @Autowired
    private AuthService authService;

    @Autowired
    private JwtService jwtService;

    @Autowired
    private AuthCodeRepository authCodeRepository;

    @Autowired
    private RefreshTokenRepository refreshTokenRepository;

    @Autowired
    private OAuth2AuthorizedClientService authorizedClientService;

    @Autowired
    private ClientRegistrationRepository clientRegistrationRepository;

    @Autowired
    private OAuth2LoginSuccessHandler oauth2LoginSuccessHandler;

    @Test
    void unauthenticatedApiCallsReturnJson401InsteadOfBrowserRedirect() throws Exception {
        mockMvc.perform(get("/api/auth/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.success").value(false));

        mockMvc.perform(post("/api/gmail/sync"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.success").value(false));
    }

    @Test
    void blocksOpenRedirectOnOAuth2InitiationAndAllowsRegisteredDeepLink() throws Exception {
        mockMvc.perform(get("/oauth2/authorization/google")
                        .param("redirect_uri", "https://evil.attacker.example/steal"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false));

        MvcResult validResult = mockMvc.perform(get("/oauth2/authorization/google")
                        .param("redirect_uri", "fintrack://auth/callback"))
                .andExpect(status().is3xxRedirection())
                .andExpect(header().exists("Location"))
                .andReturn();

        String googleRedirect = validResult.getResponse().getHeader("Location");
        assertThat(googleRedirect)
                .contains("accounts.google.com")
                .contains("access_type=offline")
                .contains("prompt=consent")
                .contains("gmail.readonly");
    }

    @Test
    void oauth2CallbackRedirectsWithSingleUseCodeOnlyAndKeepsGoogleTokensServerSide() throws Exception {
        ClientRegistration googleReg = clientRegistrationRepository.findByRegistrationId("google");
        String googleSub = "google-sub-mobile-1";

        OAuth2AccessToken googleAccess = new OAuth2AccessToken(
                OAuth2AccessToken.TokenType.BEARER,
                "google-secret-access-token",
                Instant.now(),
                Instant.now().plusSeconds(3600)
        );
        OAuth2RefreshToken googleRefresh = new OAuth2RefreshToken(
                "google-secret-refresh-token",
                Instant.now()
        );
        authorizedClientService.saveAuthorizedClient(
                new OAuth2AuthorizedClient(googleReg, googleSub, googleAccess, googleRefresh),
                UsernamePasswordAuthenticationToken.authenticated(googleSub, "N/A", List.of())
        );

        OAuth2User principal = new DefaultOAuth2User(
                List.of(new SimpleGrantedAuthority("OAUTH2_USER")),
                Map.of(
                        "sub", googleSub,
                        "email", "mobile.user@example.com",
                        "name", "Mobile User",
                        "picture", "https://example.com/avatar.png"
                ),
                "sub"
        );
        OAuth2AuthenticationToken authToken = new OAuth2AuthenticationToken(
                principal, principal.getAuthorities(), "google"
        );

        MockHttpServletRequest callbackRequest = new MockHttpServletRequest();
        callbackRequest.setAttribute(
                MobileOAuth2AuthorizationRequestResolver.MOBILE_REDIRECT_URI_ATTR,
                "fintrack://auth/callback"
        );
        MockHttpServletResponse callbackResponse = new MockHttpServletResponse();

        oauth2LoginSuccessHandler.onAuthenticationSuccess(callbackRequest, callbackResponse, authToken);

        String redirectedUrl = callbackResponse.getRedirectedUrl();
        assertThat(redirectedUrl).isNotNull();
        assertThat(redirectedUrl).startsWith("fintrack://auth/callback?code=");
        assertThat(redirectedUrl)
                .doesNotContain("accessToken")
                .doesNotContain("refreshToken")
                .doesNotContain("google-secret");

        URI callbackUri = URI.create(redirectedUrl);
        String code = callbackUri.getQuery().replace("code=", "");
        assertThat(authCodeRepository.findByCodeHashWithUser(code)).isEmpty();
        assertThat(authCodeRepository.findByCodeHashWithUser(TokenHashUtils.sha256Hex(code))).isPresent();

        // Wrong redirectUri during exchange is rejected
        mockMvc.perform(post("/api/auth/token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new TokenExchangeRequest(code, "https://app.fintrack.test/auth/callback"))))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.success").value(false));

        // Re-issue clean code to verify valid exchange, single-use replay rejection, refresh rotation & logout
        User savedUser = userService.upsertGoogleUser(
                googleSub, "mobile.user@example.com", "Mobile User", "https://example.com/avatar.png"
        );
        AuthCodeIssuedResponse freshCode = authService.issueAuthorizationCode(savedUser, "fintrack://auth/callback");

        MvcResult tokenResult = mockMvc.perform(post("/api/auth/token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new TokenExchangeRequest(freshCode.code(), "fintrack://auth/callback"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.data.user.email").value("mobile.user@example.com"))
                .andExpect(jsonPath("$.data.user.gmailConnected").value(true))
                .andReturn();

        JsonNode payload = objectMapper.readTree(tokenResult.getResponse().getContentAsString()).path("data");
        String accessToken = payload.path("accessToken").asText();
        String refreshToken = payload.path("refreshToken").asText();
        assertThat(accessToken).isNotBlank();
        assertThat(refreshToken).isNotBlank();
        assertThat(refreshTokenRepository.findByTokenHashWithUser(refreshToken)).isEmpty();
        assertThat(refreshTokenRepository.findByTokenHashWithUser(TokenHashUtils.sha256Hex(refreshToken))).isPresent();

        // Single-use replay of the same authorization code fails immediately with 401
        mockMvc.perform(post("/api/auth/token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new TokenExchangeRequest(freshCode.code(), "fintrack://auth/callback"))))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.success").value(false));

        // Rotate refresh token
        MvcResult refreshResult = mockMvc.perform(post("/api/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new RefreshTokenRequest(refreshToken))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andReturn();

        String rotatedRefresh = objectMapper.readTree(refreshResult.getResponse().getContentAsString())
                .path("data").path("refreshToken").asText();
        assertThat(rotatedRefresh).isNotEqualTo(refreshToken);

        // Old refresh token cannot be reused
        mockMvc.perform(post("/api/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new RefreshTokenRequest(refreshToken))))
                .andExpect(status().isUnauthorized());

        // Logout revokes the rotated refresh token
        mockMvc.perform(post("/api/auth/logout")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new RefreshTokenRequest(rotatedRefresh))))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new RefreshTokenRequest(rotatedRefresh))))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void multiUserJwtIsolationPreventsCrossUserAccess() throws Exception {
        User userA = userService.upsertGoogleUser("sub-user-a", "user.a@example.com", "User A", null);
        User userB = userService.upsertGoogleUser("sub-user-b", "user.b@example.com", "User B", null);

        ClientRegistration googleReg = clientRegistrationRepository.findByRegistrationId("google");
        OAuth2AccessToken tokenA = new OAuth2AccessToken(
                OAuth2AccessToken.TokenType.BEARER,
                "google-token-user-a",
                Instant.now(),
                Instant.now().plusSeconds(3600)
        );
        authorizedClientService.saveAuthorizedClient(
                new OAuth2AuthorizedClient(googleReg, String.valueOf(userA.getId()), tokenA, null),
                UsernamePasswordAuthenticationToken.authenticated(String.valueOf(userA.getId()), "N/A", List.of())
        );

        String jwtA = jwtService.generateAccessToken(userA);
        String jwtB = jwtService.generateAccessToken(userB);

        // User A sees only User A's profile and gmailConnected = true
        mockMvc.perform(get("/api/auth/me")
                        .header("Authorization", "Bearer " + jwtA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(userA.getId()))
                .andExpect(jsonPath("$.data.email").value("user.a@example.com"))
                .andExpect(jsonPath("$.data.gmailConnected").value(true));

        // User B sees only User B's profile and gmailConnected = false (cannot access User A's Google connection)
        mockMvc.perform(get("/api/auth/me")
                        .header("Authorization", "Bearer " + jwtB))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(userB.getId()))
                .andExpect(jsonPath("$.data.email").value("user.b@example.com"))
                .andExpect(jsonPath("$.data.gmailConnected").value(false));

        // User B calling POST /api/gmail/sync gets 401 GoogleAccountNotConnectedException
        mockMvc.perform(post("/api/gmail/sync")
                        .header("Authorization", "Bearer " + jwtB))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.success").value(false));
    }

    @Test
    void corsAllowsConfiguredWebOriginsAndBlocksUnknownOrigins() throws Exception {
        mockMvc.perform(options("/api/transactions")
                        .header("Origin", "http://localhost:5173")
                        .header("Access-Control-Request-Method", "GET")
                        .header("Access-Control-Request-Headers", "Authorization"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:5173"));

        mockMvc.perform(options("/api/transactions")
                        .header("Origin", "https://evil.example.com")
                        .header("Access-Control-Request-Method", "GET"))
                .andExpect(status().isForbidden())
                .andExpect(header().doesNotExist("Access-Control-Allow-Origin"));
    }

    @Test
    void actuatorHealthIsPublicAndOtherActuatorEndpointsRequireAuth() throws Exception {
        mockMvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));

        mockMvc.perform(get("/actuator/env"))
                .andExpect(status().isUnauthorized());
    }
}

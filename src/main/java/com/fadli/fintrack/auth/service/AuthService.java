package com.fadli.fintrack.auth.service;

import com.fadli.fintrack.auth.entity.AuthCode;
import com.fadli.fintrack.auth.entity.RefreshToken;
import com.fadli.fintrack.auth.repository.AuthCodeRepository;
import com.fadli.fintrack.auth.repository.RefreshTokenRepository;
import com.fadli.fintrack.user.service.UserService;
import com.fadli.fintrack.config.AuthProperties;
import com.fadli.fintrack.auth.dto.AuthCodeIssuedResponse;
import com.fadli.fintrack.auth.dto.AuthTokenResponse;
import com.fadli.fintrack.auth.dto.RefreshTokenRequest;
import com.fadli.fintrack.auth.dto.TokenExchangeRequest;
import com.fadli.fintrack.user.dto.UserProfileResponse;
import com.fadli.fintrack.user.entity.User;
import com.fadli.fintrack.common.exception.InvalidAuthTokenException;
import com.fadli.fintrack.security.JwtService;
import com.fadli.fintrack.security.RedirectUriValidator;
import com.fadli.fintrack.security.TokenHashUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Objects;

@Service
@RequiredArgsConstructor
public class AuthService {

    private static final String BEARER_TOKEN_TYPE = "Bearer";

    private final AuthCodeRepository authCodeRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final UserService userService;
    private final GoogleTokenService googleTokenService;
    private final JwtService jwtService;
    private final RedirectUriValidator redirectUriValidator;
    private final AuthProperties authProperties;

    @Transactional
    public AuthCodeIssuedResponse issueAuthorizationCode(User user, String redirectUri) {
        String normalizedRedirectUri = null;
        if (redirectUri != null && !redirectUri.isBlank()) {
            normalizedRedirectUri = redirectUriValidator.validateAndNormalize(redirectUri);
        }

        String rawCode = TokenHashUtils.generateSecureToken();
        String codeHash = TokenHashUtils.sha256Hex(rawCode);
        Instant expiresAt = Instant.now().plusSeconds(authProperties.codeExpirationSeconds());

        AuthCode authCode = AuthCode.builder()
                .codeHash(codeHash)
                .user(user)
                .redirectUri(normalizedRedirectUri)
                .expiresAt(expiresAt)
                .build();
        authCodeRepository.save(authCode);

        return new AuthCodeIssuedResponse(rawCode, authProperties.codeExpirationSeconds());
    }

    @Transactional
    public AuthTokenResponse exchangeAuthorizationCode(TokenExchangeRequest request) {
        String codeHash = TokenHashUtils.sha256Hex(request.code().trim());
        Instant now = Instant.now();

        AuthCode authCode = authCodeRepository.findByCodeHashWithUser(codeHash)
                .orElseThrow(() -> new InvalidAuthTokenException("Invalid or expired authorization code"));

        String boundRedirectUri = normalizeBlankToNull(authCode.getRedirectUri());
        String providedRedirectUri = normalizeBlankToNull(request.redirectUri());
        if (!Objects.equals(boundRedirectUri, providedRedirectUri)) {
            throw new InvalidAuthTokenException("Invalid or expired authorization code");
        }

        int updated = authCodeRepository.markConsumedIfValid(authCode.getId(), now);
        if (updated != 1) {
            throw new InvalidAuthTokenException("Invalid or expired authorization code");
        }

        return issueTokenPair(authCode.getUser(), now);
    }

    @Transactional
    public AuthTokenResponse refreshTokens(RefreshTokenRequest request) {
        String tokenHash = TokenHashUtils.sha256Hex(request.refreshToken().trim());
        Instant now = Instant.now();

        RefreshToken storedToken = refreshTokenRepository.findByTokenHashWithUser(tokenHash)
                .orElseThrow(() -> new InvalidAuthTokenException("Invalid or expired refresh token"));

        int revoked = refreshTokenRepository.revokeIfActive(storedToken.getId(), now);
        if (revoked != 1) {
            throw new InvalidAuthTokenException("Invalid or expired refresh token");
        }

        return issueTokenPair(storedToken.getUser(), now);
    }

    @Transactional
    public void logout(RefreshTokenRequest request) {
        String tokenHash = TokenHashUtils.sha256Hex(request.refreshToken().trim());
        Instant now = Instant.now();

        refreshTokenRepository.findByTokenHashWithUser(tokenHash)
                .ifPresent(token -> refreshTokenRepository.revokeIfActive(token.getId(), now));
    }

    @Transactional(readOnly = true)
    public UserProfileResponse getCurrentUserProfile(Long userId) {
        User user = userService.getById(userId);
        return toUserProfileResponse(user);
    }

    private AuthTokenResponse issueTokenPair(User user, Instant now) {
        String accessToken = jwtService.generateAccessToken(user);

        String rawRefreshToken = TokenHashUtils.generateSecureToken();
        String refreshTokenHash = TokenHashUtils.sha256Hex(rawRefreshToken);
        Instant refreshExpiresAt = now.plusSeconds(authProperties.refreshExpirationSeconds());

        RefreshToken refreshToken = RefreshToken.builder()
                .tokenHash(refreshTokenHash)
                .user(user)
                .expiresAt(refreshExpiresAt)
                .build();
        refreshTokenRepository.save(refreshToken);

        return new AuthTokenResponse(
                accessToken,
                rawRefreshToken,
                BEARER_TOKEN_TYPE,
                jwtService.getAccessExpirationSeconds(),
                toUserProfileResponse(user)
        );
    }

    private UserProfileResponse toUserProfileResponse(User user) {
        boolean gmailConnected = googleTokenService.isGoogleConnected(user.getId());
        return new UserProfileResponse(
                user.getId(),
                user.getEmail(),
                user.getName(),
                user.getPictureUrl(),
                gmailConnected,
                user.getCreatedAt()
        );
    }

    private static String normalizeBlankToNull(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }
}

package com.fadli.fintrack.auth.controller;

import com.fadli.fintrack.auth.service.AuthService;
import com.fadli.fintrack.common.dto.ApiResponse;
import com.fadli.fintrack.auth.dto.AuthTokenResponse;
import com.fadli.fintrack.auth.dto.RefreshTokenRequest;
import com.fadli.fintrack.auth.dto.TokenExchangeRequest;
import com.fadli.fintrack.user.dto.UserProfileResponse;
import com.fadli.fintrack.common.exception.InvalidAuthTokenException;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;

    @PostMapping("/token")
    public ResponseEntity<ApiResponse<AuthTokenResponse>> exchangeCode(
            @Valid @RequestBody TokenExchangeRequest request) {
        AuthTokenResponse tokens = authService.exchangeAuthorizationCode(request);
        return ResponseEntity.ok(ApiResponse.success("Authentication successful", tokens));
    }

    @PostMapping("/refresh")
    public ResponseEntity<ApiResponse<AuthTokenResponse>> refreshToken(
            @Valid @RequestBody RefreshTokenRequest request) {
        AuthTokenResponse tokens = authService.refreshTokens(request);
        return ResponseEntity.ok(ApiResponse.success("Token refreshed", tokens));
    }

    @PostMapping("/logout")
    public ResponseEntity<ApiResponse<Void>> logout(
            @Valid @RequestBody RefreshTokenRequest request) {
        authService.logout(request);
        return ResponseEntity.ok(ApiResponse.success("Logged out", null));
    }

    @GetMapping("/me")
    public ResponseEntity<ApiResponse<UserProfileResponse>> currentUser(
            @AuthenticationPrincipal Jwt jwt) {
        Long userId = extractUserId(jwt);
        UserProfileResponse profile = authService.getCurrentUserProfile(userId);
        return ResponseEntity.ok(ApiResponse.success("User profile retrieved", profile));
    }

    public static Long extractUserId(Jwt jwt) {
        if (jwt == null || jwt.getSubject() == null) {
            throw new InvalidAuthTokenException("Invalid authentication principal");
        }
        try {
            return Long.valueOf(jwt.getSubject());
        } catch (NumberFormatException ex) {
            throw new InvalidAuthTokenException("Malformed subject claim in token");
        }
    }
}

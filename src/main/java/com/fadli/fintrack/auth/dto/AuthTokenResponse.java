package com.fadli.fintrack.auth.dto;

import com.fadli.fintrack.user.dto.UserProfileResponse;

public record AuthTokenResponse(
        String accessToken,
        String refreshToken,
        String tokenType,
        long expiresIn,
        UserProfileResponse user
) {
}

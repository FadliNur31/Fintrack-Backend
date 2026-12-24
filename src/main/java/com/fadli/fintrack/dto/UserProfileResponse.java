package com.fadli.fintrack.dto;

import java.time.Instant;

public record UserProfileResponse(
        Long id,
        String email,
        String name,
        String pictureUrl,
        boolean gmailConnected,
        Instant createdAt
) {
}

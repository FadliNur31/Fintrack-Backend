package com.fadli.fintrack.config;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties(prefix = "fintrack.auth")
public record AuthProperties(
        @Min(value = 60, message = "Refresh token expiration must be at least 60 seconds")
        long refreshExpirationSeconds,

        @Min(value = 15, message = "Authorization code expiration must be at least 15 seconds")
        @Max(value = 600, message = "Authorization code expiration must not exceed 600 seconds")
        long codeExpirationSeconds
) {
}

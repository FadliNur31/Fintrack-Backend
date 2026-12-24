package com.fadli.fintrack.config;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties(prefix = "fintrack.jwt")
public record JwtProperties(
        @NotBlank(message = "JWT issuer must not be blank")
        String issuer,

        @NotBlank(message = "JWT secret must not be blank")
        @Size(min = 32, message = "JWT secret must be at least 32 characters long")
        String secret,

        @Min(value = 60, message = "JWT access token expiration must be at least 60 seconds")
        long accessExpirationSeconds
) {
}

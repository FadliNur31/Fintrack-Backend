package com.fadli.fintrack.auth.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record TokenExchangeRequest(
        @NotBlank(message = "Authorization code is required")
        @Size(max = 256, message = "Invalid authorization code")
        String code,

        @Size(max = 1024, message = "Redirect URI is too long")
        String redirectUri
) {
}

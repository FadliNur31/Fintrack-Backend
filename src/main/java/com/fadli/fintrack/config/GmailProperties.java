package com.fadli.fintrack.config;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties(prefix = "fintrack.gmail")
public record GmailProperties(
        @NotBlank(message = "Gmail base URL must not be blank")
        String baseUrl,

        @NotBlank(message = "Gmail search query must not be blank")
        String defaultQuery,

        @Min(value = 1, message = "Gmail maxResults must be at least 1")
        @Max(value = 50, message = "Gmail maxResults must not exceed 50")
        int maxResults,

        @Min(value = 1, message = "Gmail lookback days must be at least 1")
        @Max(value = 90, message = "Gmail lookback days must not exceed 90")
        int lookbackDays
) {
}

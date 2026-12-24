package com.fadli.fintrack.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;

@ConfigurationProperties(prefix = "fintrack.oauth2")
public record OAuth2CallbackProperties(
        List<String> allowedRedirectUris
) {
    public OAuth2CallbackProperties {
        allowedRedirectUris = allowedRedirectUris == null ? List.of() : List.copyOf(allowedRedirectUris);
    }
}

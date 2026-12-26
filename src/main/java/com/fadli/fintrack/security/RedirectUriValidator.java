package com.fadli.fintrack.security;

import com.fadli.fintrack.config.OAuth2CallbackProperties;
import com.fadli.fintrack.common.exception.InvalidRedirectUriException;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

@Component
public class RedirectUriValidator {

    private final Set<NormalizedUri> allowedUris;

    public RedirectUriValidator(OAuth2CallbackProperties properties) {
        this.allowedUris = properties.allowedRedirectUris().stream()
                .filter(Objects::nonNull)
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .map(RedirectUriValidator::parseStrict)
                .collect(Collectors.toUnmodifiableSet());
    }

    public boolean isValid(String candidateRedirectUri) {
        if (candidateRedirectUri == null || candidateRedirectUri.isBlank()) {
            return false;
        }
        try {
            NormalizedUri candidate = parseStrict(candidateRedirectUri.trim());
            return allowedUris.contains(candidate);
        } catch (InvalidRedirectUriException ex) {
            return false;
        }
    }

    public String validateAndNormalize(String candidateRedirectUri) {
        if (candidateRedirectUri == null || candidateRedirectUri.isBlank()) {
            throw new InvalidRedirectUriException("Redirect URI must not be blank");
        }
        String trimmed = candidateRedirectUri.trim();
        NormalizedUri candidate = parseStrict(trimmed);
        if (!allowedUris.contains(candidate)) {
            throw new InvalidRedirectUriException("Redirect URI is not in the allowed callback list");
        }
        return trimmed;
    }

    private static NormalizedUri parseStrict(String rawUri) {
        if (rawUri.contains("\\") || rawUri.contains("\r") || rawUri.contains("\n")) {
            throw new InvalidRedirectUriException("Malformed redirect URI");
        }
        final URI uri;
        try {
            uri = new URI(rawUri).normalize();
        } catch (URISyntaxException ex) {
            throw new InvalidRedirectUriException("Malformed redirect URI");
        }

        if (!uri.isAbsolute() || uri.isOpaque()) {
            throw new InvalidRedirectUriException("Redirect URI must be an absolute hierarchical URI");
        }
        if (uri.getRawUserInfo() != null || uri.getRawFragment() != null || uri.getRawQuery() != null) {
            throw new InvalidRedirectUriException("Redirect URI must not contain userinfo, query parameters, or fragments");
        }
        String scheme = uri.getScheme().toLowerCase(Locale.ROOT);
        String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
        if (host.isEmpty()) {
            throw new InvalidRedirectUriException("Redirect URI must specify a valid host or authority");
        }
        int port = normalizePort(scheme, uri.getPort());
        String path = normalizePath(uri.getPath());

        return new NormalizedUri(scheme, host, port, path);
    }

    private static int normalizePort(String scheme, int port) {
        if (port == -1) {
            if ("https".equals(scheme)) {
                return 443;
            }
            if ("http".equals(scheme)) {
                return 80;
            }
        }
        return port;
    }

    private static String normalizePath(String path) {
        if (path == null || path.isEmpty()) {
            return "";
        }
        if (path.length() > 1 && path.endsWith("/")) {
            return path.substring(0, path.length() - 1);
        }
        return path;
    }

    private record NormalizedUri(String scheme, String host, int port, String path) {
    }
}

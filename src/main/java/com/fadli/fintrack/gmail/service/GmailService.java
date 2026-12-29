package com.fadli.fintrack.gmail.service;

import com.fadli.fintrack.auth.service.GoogleTokenService;
import com.fadli.fintrack.common.exception.ExternalServiceException;
import com.fadli.fintrack.common.exception.GoogleAccountNotConnectedException;
import com.fadli.fintrack.config.GmailProperties;
import com.fadli.fintrack.gmail.parser.RawEmailInput;
import com.fadli.fintrack.gmail.parser.TransactionEmailParser;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.extern.slf4j.Slf4j;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executor;

@Slf4j
@Service
public class GmailService {

    private static final DateTimeFormatter GMAIL_DATE_FORMAT = DateTimeFormatter.ofPattern("yyyy/MM/dd");

    private final RestClient restClient;
    private final GoogleTokenService googleTokenService;
    private final GmailProperties gmailProperties;
    private final Executor gmailExecutor;
    private final Clock clock;

    @Autowired
    public GmailService(
            RestClient.Builder restClientBuilder,
            GoogleTokenService googleTokenService,
            GmailProperties gmailProperties,
            @Qualifier("gmailExecutor") Executor gmailExecutor) {
        this(
                restClientBuilder,
                googleTokenService,
                gmailProperties,
                gmailExecutor,
                Clock.system(TransactionEmailParser.DEFAULT_TIME_ZONE)
        );
    }

    GmailService(
            RestClient.Builder restClientBuilder,
            GoogleTokenService googleTokenService,
            GmailProperties gmailProperties,
            Executor gmailExecutor,
            Clock clock) {
        this.restClient = restClientBuilder.baseUrl(gmailProperties.baseUrl()).build();
        this.googleTokenService = googleTokenService;
        this.gmailProperties = gmailProperties;
        this.gmailExecutor = gmailExecutor;
        this.clock = Objects.requireNonNull(clock, "Clock must not be null");
    }

    public List<String> listRecentMessageIdsForUser(Long userId) {
        String accessToken = googleTokenService.getValidAccessToken(userId);
        return listMessageIdsWithToken(accessToken);
    }

    public Map<String, RawEmailInput> fetchRawEmailsForUser(Long userId, List<String> messageIds) {
        if (messageIds == null || messageIds.isEmpty()) {
            return Map.of();
        }
        String accessToken = googleTokenService.getValidAccessToken(userId);
        return fetchRawEmailsWithToken(accessToken, messageIds);
    }

    private List<String> listMessageIdsWithToken(String accessToken) {
        LocalDate today = LocalDate.now(clock.withZone(TransactionEmailParser.DEFAULT_TIME_ZONE));
        LocalDate startDate = today.minusDays(gmailProperties.lookbackDays() - 1L);
        LocalDate endDateExclusive = today.plusDays(1);

        String query = String.format(
                "%s after:%s before:%s",
                gmailProperties.defaultQuery(),
                startDate.format(GMAIL_DATE_FORMAT),
                endDateExclusive.format(GMAIL_DATE_FORMAT)
        );

        GmailMessageListResponse response = executeGmailCall(() -> restClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/gmail/v1/users/me/messages")
                        .queryParam("maxResults", gmailProperties.maxResults())
                        .queryParam("q", query)
                        .build())
                .headers(headers -> headers.setBearerAuth(accessToken))
                .retrieve()
                .body(GmailMessageListResponse.class));

        if (response == null || response.messages() == null || response.messages().isEmpty()) {
            return List.of();
        }

        return response.messages().stream()
                .filter(Objects::nonNull)
                .map(GmailMessageRef::id)
                .filter(id -> id != null && !id.isBlank())
                .distinct()
                .toList();
    }

    private Map<String, RawEmailInput> fetchRawEmailsWithToken(String accessToken, List<String> messageIds) {
        if (messageIds.isEmpty()) {
            return Map.of();
        }

        List<CompletableFuture<RawEmailInput>> futures = messageIds.stream()
                .map(messageId -> fetchRawEmailDetailsAsync(accessToken, messageId))
                .toList();

        try {
            CompletableFuture.allOf(futures.toArray(new CompletableFuture[0])).join();
            Map<String, RawEmailInput> results = new LinkedHashMap<>();
            for (CompletableFuture<RawEmailInput> future : futures) {
                RawEmailInput raw = future.join();
                if (raw != null && raw.messageId() != null) {
                    results.put(raw.messageId(), raw);
                }
            }
            return results;
        } catch (CompletionException ex) {
            Throwable cause = ex.getCause();
            if (cause instanceof RuntimeException runtimeEx) {
                throw runtimeEx;
            }
            throw new ExternalServiceException("Failed to fetch email details from Gmail API", cause);
        }
    }

    private CompletableFuture<RawEmailInput> fetchRawEmailDetailsAsync(String accessToken, String messageId) {
        return CompletableFuture.supplyAsync(() -> {
            GmailMessageDetail detail = executeGmailCall(() -> restClient.get()
                    .uri("/gmail/v1/users/me/messages/{id}?format=full", messageId)
                    .headers(headers -> headers.setBearerAuth(accessToken))
                    .retrieve()
                    .body(GmailMessageDetail.class));

            return toRawEmailInput(messageId, detail);
        }, gmailExecutor);
    }

    static RawEmailInput toRawEmailInput(String messageId, GmailMessageDetail detail) {
        if (detail == null || detail.payload() == null) {
            return null;
        }
        try {
            GmailMessagePart payload = detail.payload();
            String subject = findHeader(payload.headers(), "Subject", "");
            String from = findHeader(payload.headers(), "From", "Unknown");
            String body = extractTextFromPart(payload).trim();

            Instant receivedAt = parseInternalDate(detail.internalDate());
            if (receivedAt == null) {
                receivedAt = parseDateHeader(findHeader(payload.headers(), "Date", null));
            }

            return new RawEmailInput(messageId, from, subject, body, receivedAt);
        } catch (IllegalArgumentException ex) {
            log.warn("Failed to decode Gmail payload for messageId={}: {}", messageId, ex.getClass().getSimpleName());
            return null;
        }
    }

    private static String findHeader(List<GmailHeader> headers, String name, String defaultValue) {
        if (headers == null) {
            return defaultValue;
        }
        for (GmailHeader header : headers) {
            if (header != null && name.equalsIgnoreCase(header.name()) && header.value() != null) {
                return header.value();
            }
        }
        return defaultValue;
    }

    private static Instant parseInternalDate(String rawInternalDate) {
        if (rawInternalDate == null || rawInternalDate.isBlank()) {
            return null;
        }
        try {
            return Instant.ofEpochMilli(Long.parseLong(rawInternalDate.trim()));
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private static Instant parseDateHeader(String rawDate) {
        if (rawDate == null || rawDate.isBlank()) {
            return null;
        }
        String cleaned = rawDate.trim()
                .replaceFirst("\\s*\\([^)]*\\)\\s*$", "")
                .replaceAll("\\s+", " ");
        try {
            return ZonedDateTime.parse(cleaned, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant();
        } catch (DateTimeParseException ex) {
            return null;
        }
    }

    private static String extractTextFromPart(GmailMessagePart part) {
        if (part == null || part.mimeType() == null) {
            return "";
        }
        String mimeType = normalizeMimeType(part.mimeType());
        if (mimeType.equals("text/plain")) {
            return decodeBody(part.body());
        }
        if (mimeType.equals("text/html")) {
            String html = decodeBody(part.body());
            return html.isBlank() ? "" : convertHtmlToPlainText(html);
        }
        if (mimeType.equals("multipart/alternative")) {
            if (part.parts() == null) {
                return "";
            }
            String fallback = "";
            for (GmailMessagePart child : part.parts()) {
                if (child == null || child.mimeType() == null) {
                    continue;
                }
                String childMime = normalizeMimeType(child.mimeType());
                if (childMime.equals("text/plain")) {
                    String plain = extractTextFromPart(child);
                    if (!plain.isBlank()) {
                        return plain;
                    }
                } else {
                    String candidate = extractTextFromPart(child);
                    if (!candidate.isBlank()) {
                        fallback = candidate;
                    }
                }
            }
            return fallback;
        }
        if (mimeType.startsWith("multipart/")) {
            if (part.parts() == null) {
                return "";
            }
            StringBuilder builder = new StringBuilder();
            for (GmailMessagePart child : part.parts()) {
                String childText = extractTextFromPart(child);
                if (!childText.isBlank()) {
                    if (!builder.isEmpty()) {
                        builder.append('\n');
                    }
                    builder.append(childText);
                }
            }
            return builder.toString();
        }
        return "";
    }

    private static String normalizeMimeType(String rawMimeType) {
        int semicolon = rawMimeType.indexOf(';');
        String base = semicolon >= 0 ? rawMimeType.substring(0, semicolon) : rawMimeType;
        return base.trim().toLowerCase(Locale.ROOT);
    }

    private static String decodeBody(GmailMessageBody body) {
        if (body == null || body.data() == null || body.data().isBlank()) {
            return "";
        }
        byte[] decoded = Base64.getUrlDecoder().decode(body.data());
        return new String(decoded, StandardCharsets.UTF_8);
    }

    private static String convertHtmlToPlainText(String html) {
        Document doc = Jsoup.parse(html);
        doc.outputSettings(new Document.OutputSettings().prettyPrint(false));
        doc.select("br").before("\\n");
        doc.select("p, div, tr, li, h1, h2, h3, h4, h5, h6").before("\\n");
        doc.select("td, th").append(" ");
        String rawText = doc.text().replace("\\n", "\n");
        return rawText.replaceAll("[ \\t\\x0B\\f\\r]+", " ")
                .replaceAll(" *\\n *", "\n")
                .replaceAll("\\n{3,}", "\n\n")
                .trim();
    }

    private <T> T executeGmailCall(GmailApiCall<T> call) {
        try {
            return call.execute();
        } catch (RestClientResponseException ex) {
            HttpStatusCode status = ex.getStatusCode();
            if (status.value() == HttpStatus.UNAUTHORIZED.value() || status.value() == HttpStatus.FORBIDDEN.value()) {
                throw new GoogleAccountNotConnectedException(
                        "Gmail access token expired or permission was revoked. Please re-authenticate via Google OAuth2."
                );
            }
            throw new ExternalServiceException("Gmail API returned HTTP " + status.value());
        } catch (RestClientException ex) {
            throw new ExternalServiceException("Unable to reach Gmail API", ex);
        }
    }

    @FunctionalInterface
    private interface GmailApiCall<T> {
        T execute();
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record GmailMessageListResponse(List<GmailMessageRef> messages) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record GmailMessageRef(String id) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record GmailMessageDetail(String id, String internalDate, GmailMessagePart payload) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record GmailMessagePart(
            String mimeType,
            List<GmailHeader> headers,
            GmailMessageBody body,
            List<GmailMessagePart> parts
    ) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record GmailHeader(String name, String value) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record GmailMessageBody(String data) {
    }
}

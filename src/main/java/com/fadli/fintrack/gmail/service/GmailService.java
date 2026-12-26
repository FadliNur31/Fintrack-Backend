package com.fadli.fintrack.gmail.service;

import com.fadli.fintrack.auth.service.GoogleTokenService;
import com.fadli.fintrack.config.GmailProperties;
import com.fadli.fintrack.gmail.parser.RawEmailInput;
import com.fadli.fintrack.common.exception.ExternalServiceException;
import com.fadli.fintrack.common.exception.GoogleAccountNotConnectedException;
import jakarta.mail.Address;
import jakarta.mail.Part;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import jakarta.mail.internet.MimeMultipart;
import lombok.extern.slf4j.Slf4j;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.io.ByteArrayInputStream;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Base64;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executor;

@Slf4j
@Service
public class GmailService {

    private static final Session MAIL_SESSION = Session.getInstance(new Properties());
    private static final DateTimeFormatter GMAIL_DATE_FORMAT = DateTimeFormatter.ofPattern("yyyy/MM/dd");

    private final RestClient restClient;
    private final GoogleTokenService googleTokenService;
    private final GmailProperties gmailProperties;
    private final Executor gmailExecutor;

    public GmailService(
            RestClient.Builder restClientBuilder,
            GoogleTokenService googleTokenService,
            GmailProperties gmailProperties,
            @Qualifier("gmailExecutor") Executor gmailExecutor) {
        this.restClient = restClientBuilder.baseUrl(gmailProperties.baseUrl()).build();
        this.googleTokenService = googleTokenService;
        this.gmailProperties = gmailProperties;
        this.gmailExecutor = gmailExecutor;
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
        LocalDate todayUtc = LocalDate.now(ZoneOffset.UTC);
        LocalDate startDate = todayUtc.minusDays(gmailProperties.lookbackDays() - 1L);
        LocalDate endDateExclusive = todayUtc.plusDays(1);

        String query = String.format(
                "%s after:%s before:%s",
                gmailProperties.defaultQuery(),
                startDate.format(GMAIL_DATE_FORMAT),
                endDateExclusive.format(GMAIL_DATE_FORMAT)
        );

        Map<?, ?> response = executeGmailCall(() -> restClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/gmail/v1/users/me/messages")
                        .queryParam("maxResults", gmailProperties.maxResults())
                        .queryParam("q", query)
                        .build())
                .headers(headers -> headers.setBearerAuth(accessToken))
                .retrieve()
                .body(Map.class));

        if (response == null || !(response.get("messages") instanceof List<?> items) || items.isEmpty()) {
            return List.of();
        }

        return items.stream()
                .filter(Map.class::isInstance)
                .map(item -> (Map<?, ?>) item)
                .map(msg -> msg.get("id"))
                .filter(String.class::isInstance)
                .map(String.class::cast)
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
            Map<?, ?> detail = executeGmailCall(() -> restClient.get()
                    .uri("/gmail/v1/users/me/messages/{id}?format=raw", messageId)
                    .headers(headers -> headers.setBearerAuth(accessToken))
                    .retrieve()
                    .body(Map.class));

            if (detail == null || !(detail.get("raw") instanceof String rawBase64Url) || rawBase64Url.isBlank()) {
                return null;
            }
            Instant internalDate = parseInternalDate(detail.get("internalDate"));
            return parseRawEmailToInput(messageId, rawBase64Url, internalDate);
        }, gmailExecutor);
    }

    public static RawEmailInput parseRawEmailToInput(String messageId, String rawBase64Url, Instant internalDate) {
        try {
            byte[] decoded = Base64.getUrlDecoder().decode(rawBase64Url);
            MimeMessage mimeMessage = new MimeMessage(MAIL_SESSION, new ByteArrayInputStream(decoded));

            String subject = mimeMessage.getSubject() != null ? mimeMessage.getSubject() : "";
            Address[] fromAddresses = mimeMessage.getFrom();
            String from = (fromAddresses != null && fromAddresses.length > 0 && fromAddresses[0] != null)
                    ? fromAddresses[0].toString()
                    : "Unknown";
            String body = extractTextFromPart(mimeMessage).trim();

            Instant receivedAt = internalDate;
            if (receivedAt == null) {
                Date sentDate = mimeMessage.getSentDate();
                if (sentDate != null) {
                    receivedAt = sentDate.toInstant();
                }
            }

            return new RawEmailInput(messageId, from, subject, body, receivedAt);
        } catch (Exception ex) {
            log.warn("Failed to parse MIME messageId={}: {}", messageId, ex.getClass().getSimpleName());
            return null;
        }
    }

    private static Instant parseInternalDate(Object rawInternalDate) {
        if (rawInternalDate == null) {
            return null;
        }
        try {
            long epochMillis = Long.parseLong(String.valueOf(rawInternalDate).trim());
            return Instant.ofEpochMilli(epochMillis);
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private static String extractTextFromPart(Part part) throws Exception {
        if (part.isMimeType("text/plain")) {
            Object content = part.getContent();
            return content instanceof String text ? text : "";
        }
        if (part.isMimeType("text/html")) {
            Object content = part.getContent();
            return content instanceof String html ? convertHtmlToPlainText(html) : "";
        }
        if (part.isMimeType("multipart/alternative")) {
            MimeMultipart multipart = (MimeMultipart) part.getContent();
            String htmlFallback = "";
            for (int i = 0; i < multipart.getCount(); i++) {
                Part bodyPart = multipart.getBodyPart(i);
                if (bodyPart.isMimeType("text/plain")) {
                    String plain = extractTextFromPart(bodyPart);
                    if (!plain.isBlank()) {
                        return plain;
                    }
                } else if (bodyPart.isMimeType("text/html")) {
                    htmlFallback = extractTextFromPart(bodyPart);
                } else {
                    String nested = extractTextFromPart(bodyPart);
                    if (!nested.isBlank()) {
                        htmlFallback = nested;
                    }
                }
            }
            return htmlFallback;
        }
        if (part.isMimeType("multipart/*")) {
            MimeMultipart multipart = (MimeMultipart) part.getContent();
            StringBuilder builder = new StringBuilder();
            for (int i = 0; i < multipart.getCount(); i++) {
                String partText = extractTextFromPart(multipart.getBodyPart(i));
                if (!partText.isBlank()) {
                    if (!builder.isEmpty()) {
                        builder.append('\n');
                    }
                    builder.append(partText);
                }
            }
            return builder.toString();
        }
        return "";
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
}

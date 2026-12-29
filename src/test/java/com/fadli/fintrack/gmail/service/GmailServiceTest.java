package com.fadli.fintrack.gmail.service;

import com.fadli.fintrack.auth.service.GoogleTokenService;
import com.fadli.fintrack.common.exception.ExternalServiceException;
import com.fadli.fintrack.common.exception.GoogleAccountNotConnectedException;
import com.fadli.fintrack.config.GmailProperties;
import com.fadli.fintrack.gmail.parser.RawEmailInput;
import com.fadli.fintrack.gmail.parser.TransactionEmailParser;
import com.fadli.fintrack.gmail.service.GmailService.GmailHeader;
import com.fadli.fintrack.gmail.service.GmailService.GmailMessageBody;
import com.fadli.fintrack.gmail.service.GmailService.GmailMessageDetail;
import com.fadli.fintrack.gmail.service.GmailService.GmailMessagePart;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.startsWith;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.queryParam;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

@ExtendWith(MockitoExtension.class)
class GmailServiceTest {

    // 2026-12-28T18:00:00Z is 2026-12-29T01:00:00+07:00 (Asia/Jakarta)
    private static final Clock FIXED_JAKARTA_CLOCK = Clock.fixed(
            Instant.parse("2026-12-28T18:00:00Z"),
            TransactionEmailParser.DEFAULT_TIME_ZONE
    );

    @Mock
    private GoogleTokenService googleTokenService;

    private MockRestServiceServer mockServer;
    private GmailService gmailService;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder();
        mockServer = MockRestServiceServer.bindTo(builder).ignoreExpectOrder(true).build();
        GmailProperties properties = new GmailProperties(
                "https://gmail.googleapis.com",
                "(transaksi OR payment)",
                10,
                1
        );
        gmailService = new GmailService(builder, googleTokenService, properties, Runnable::run, FIXED_JAKARTA_CLOCK);
    }

    @Test
    void toRawEmailInputPrefersPlainTextInMultipartAlternativeAndSkipsAttachments() {
        GmailMessagePart alternative = new GmailMessagePart(
                "multipart/alternative",
                List.of(),
                null,
                List.of(
                        new GmailMessagePart("text/plain", List.of(), new GmailMessageBody(encodeBase64Url("Nominal: IDR 150.000,00\nTujuan: Budi")), null),
                        new GmailMessagePart("text/html", List.of(), new GmailMessageBody(encodeBase64Url("<p>Nominal: IDR 150.000,00</p><p>Tujuan: Budi</p>")), null)
                )
        );
        GmailMessagePart pdfAttachment = new GmailMessagePart(
                "application/pdf",
                List.of(),
                new GmailMessageBody(null),
                null
        );
        GmailMessagePart root = new GmailMessagePart(
                "multipart/mixed",
                List.of(
                        new GmailHeader("From", "alerts@bank.example.com"),
                        new GmailHeader("Subject", "Transfer Berhasil")
                ),
                null,
                List.of(alternative, pdfAttachment)
        );

        RawEmailInput parsed = GmailService.toRawEmailInput("msg-1", new GmailMessageDetail("msg-1", null, root));

        assertThat(parsed).isNotNull();
        assertThat(parsed.messageId()).isEqualTo("msg-1");
        assertThat(parsed.subject()).isEqualTo("Transfer Berhasil");
        assertThat(parsed.from()).isEqualTo("alerts@bank.example.com");
        assertThat(parsed.body()).isEqualTo("Nominal: IDR 150.000,00\nTujuan: Budi");
    }

    @Test
    void toRawEmailInputFallsBackToHtmlWhenPlainTextIsBlankAndPreservesTableSpacing() {
        GmailMessagePart root = new GmailMessagePart(
                "multipart/alternative",
                List.of(
                        new GmailHeader("from", "noreply@bank.co.id"),
                        new GmailHeader("subject", "Payment Notification")
                ),
                null,
                List.of(
                        new GmailMessagePart("text/plain", List.of(), new GmailMessageBody(encodeBase64Url("   \n  ")), null),
                        new GmailMessagePart(
                                "text/html",
                                List.of(),
                                new GmailMessageBody(encodeBase64Url(
                                        "<table><tr><td>Amount</td><td>IDR&nbsp;250,000</td></tr><tr><td>Merchant</td><td>Coffee &amp; Tea</td></tr></table>"
                                )),
                                null
                        )
                )
        );

        RawEmailInput parsed = GmailService.toRawEmailInput("msg-2", new GmailMessageDetail("msg-2", null, root));

        assertThat(parsed).isNotNull();
        assertThat(parsed.from()).isEqualTo("noreply@bank.co.id");
        assertThat(parsed.subject()).isEqualTo("Payment Notification");
        assertThat(parsed.body()).contains("Amount IDR 250,000");
        assertThat(parsed.body()).contains("Merchant Coffee & Tea");
    }

    @Test
    void toRawEmailInputHandlesMalformedBase64AndMissingPayloadSafely() {
        GmailMessagePart malformed = new GmailMessagePart(
                "text/plain",
                List.of(new GmailHeader("Subject", "Bad")),
                new GmailMessageBody("%%%not-valid-base64%%%"),
                null
        );

        assertThat(GmailService.toRawEmailInput("bad-msg", new GmailMessageDetail("bad-msg", null, malformed))).isNull();
        assertThat(GmailService.toRawEmailInput("empty-msg", new GmailMessageDetail("empty-msg", null, null))).isNull();
        assertThat(GmailService.toRawEmailInput("null-msg", null)).isNull();
    }

    @Test
    void listsMessagesWithAsiaJakartaDateWindowAndFetchesRealisticFormatFullPayload() {
        when(googleTokenService.getValidAccessToken(11L)).thenReturn("user-11-google-token");

        String plainBase64 = encodeBase64Url("Paid IDR 50000");
        String htmlBase64 = encodeBase64Url("<p>Paid IDR 50000</p>");
        String detailJson = """
                {
                  "id": "m-100",
                  "threadId": "t-100",
                  "labelIds": ["INBOX", "UNREAD"],
                  "snippet": "Paid IDR 50000",
                  "sizeEstimate": 51200,
                  "payload": {
                    "partId": "",
                    "mimeType": "multipart/mixed",
                    "filename": "",
                    "headers": [
                      {"name": "From", "value": "notif@bank.id"},
                      {"name": "Subject", "value": "QRIS Payment"}
                    ],
                    "body": {"size": 0},
                    "parts": [
                      {
                        "partId": "0",
                        "mimeType": "multipart/alternative",
                        "parts": [
                          {
                            "partId": "0.0",
                            "mimeType": "text/plain; charset=UTF-8",
                            "body": {"size": 14, "data": "%s"}
                          },
                          {
                            "partId": "0.1",
                            "mimeType": "text/html; charset=UTF-8",
                            "body": {"size": 21, "data": "%s"}
                          }
                        ]
                      },
                      {
                        "partId": "1",
                        "mimeType": "image/png",
                        "filename": "logo.png",
                        "body": {"attachmentId": "ANG-img-1", "size": 4096}
                      },
                      {
                        "partId": "2",
                        "mimeType": "application/pdf",
                        "filename": "receipt.pdf",
                        "body": {"attachmentId": "ANG-pdf-1", "size": 45120}
                      }
                    ]
                  }
                }
                """.formatted(plainBase64, htmlBase64);

        mockServer.expect(requestTo(startsWith("https://gmail.googleapis.com/gmail/v1/users/me/messages?")))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header("Authorization", "Bearer user-11-google-token"))
                .andExpect(queryParam("q", allOf(
                        containsString("after:2026/12/29"),
                        containsString("before:2026/12/30")
                )))
                .andRespond(withSuccess("{\"messages\":[null,{\"id\":\"m-100\",\"threadId\":\"t-100\"}]}", MediaType.APPLICATION_JSON));

        mockServer.expect(requestTo("https://gmail.googleapis.com/gmail/v1/users/me/messages/m-100?format=full"))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header("Authorization", "Bearer user-11-google-token"))
                .andRespond(withSuccess(detailJson, MediaType.APPLICATION_JSON));

        List<String> ids = gmailService.listRecentMessageIdsForUser(11L);
        Map<String, RawEmailInput> results = gmailService.fetchRawEmailsForUser(11L, ids);

        mockServer.verify();
        assertThat(ids).containsExactly("m-100");
        assertThat(results).containsKey("m-100");
        assertThat(results.get("m-100").from()).isEqualTo("notif@bank.id");
        assertThat(results.get("m-100").subject()).isEqualTo("QRIS Payment");
        assertThat(results.get("m-100").body()).isEqualTo("Paid IDR 50000");
    }

    @Test
    void mapsGmailUnauthorizedAndServerErrorsCleanly() {
        when(googleTokenService.getValidAccessToken(11L)).thenReturn("expired-token");

        mockServer.expect(requestTo(startsWith("https://gmail.googleapis.com/gmail/v1/users/me/messages?")))
                .andRespond(withStatus(HttpStatus.UNAUTHORIZED));

        assertThatThrownBy(() -> gmailService.listRecentMessageIdsForUser(11L))
                .isInstanceOf(GoogleAccountNotConnectedException.class);
        mockServer.verify();

        mockServer.reset();
        mockServer.expect(requestTo(startsWith("https://gmail.googleapis.com/gmail/v1/users/me/messages?")))
                .andRespond(withServerError());

        assertThatThrownBy(() -> gmailService.listRecentMessageIdsForUser(11L))
                .isInstanceOf(ExternalServiceException.class);
        mockServer.verify();
    }

    @Test
    void extractsInternalDateOrRfc2822DateHeaderFallbackIncludingTimezoneCommentAndMalformedDate() {
        when(googleTokenService.getValidAccessToken(11L)).thenReturn("user-11-google-token");

        Instant internalInstant = Instant.parse("2026-12-26T05:01:00Z");
        String bodyBase64 = encodeBase64Url("Pembayaran sebesar Rp 45.000");
        String detailJson = """
                {
                  "id": "m-200",
                  "internalDate": "%d",
                  "payload": {
                    "mimeType": "text/plain",
                    "headers": [
                      {"name": "From", "value": "alerts@bank.id"},
                      {"name": "Subject", "value": "Pembayaran Berhasil"},
                      {"name": "Date", "value": "Sat, 26 Dec 2026 05:00:00 +0000 (UTC)"}
                    ],
                    "body": {"data": "%s"}
                  }
                }
                """.formatted(internalInstant.toEpochMilli(), bodyBase64);

        mockServer.expect(requestTo("https://gmail.googleapis.com/gmail/v1/users/me/messages/m-200?format=full"))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess(detailJson, MediaType.APPLICATION_JSON));

        Map<String, RawEmailInput> fetched = gmailService.fetchRawEmailsForUser(11L, List.of("m-200"));

        mockServer.verify();
        assertThat(fetched).containsKey("m-200");
        assertThat(fetched.get("m-200").receivedAt()).isEqualTo(internalInstant);

        GmailMessagePart partWithDateComment = new GmailMessagePart(
                "text/plain",
                List.of(
                        new GmailHeader("From", "alerts@bank.id"),
                        new GmailHeader("Subject", "Pembayaran Berhasil"),
                        new GmailHeader("Date", "Sat, 26 Dec 2026 05:00:00 +0000 (UTC)")
                ),
                new GmailMessageBody(bodyBase64),
                null
        );
        RawEmailInput fallbackDate = GmailService.toRawEmailInput("m-201", new GmailMessageDetail("m-201", null, partWithDateComment));
        assertThat(fallbackDate).isNotNull();
        assertThat(fallbackDate.receivedAt()).isEqualTo(Instant.parse("2026-12-26T05:00:00Z"));

        GmailMessagePart partWithDoubleSpaceDay = new GmailMessagePart(
                "text/plain",
                List.of(new GmailHeader("Date", "Sat,  5 Dec 2026 09:00:00 +0700 (WIB)")),
                new GmailMessageBody(bodyBase64),
                null
        );
        RawEmailInput doubleSpaceDate = GmailService.toRawEmailInput("m-201b", new GmailMessageDetail("m-201b", null, partWithDoubleSpaceDay));
        assertThat(doubleSpaceDate).isNotNull();
        assertThat(doubleSpaceDate.receivedAt()).isEqualTo(Instant.parse("2026-12-05T02:00:00Z"));

        GmailMessagePart partWithMalformedDate = new GmailMessagePart(
                "text/plain",
                List.of(new GmailHeader("Date", "not-a-valid-date")),
                new GmailMessageBody(bodyBase64),
                null
        );
        RawEmailInput malformedDate = GmailService.toRawEmailInput("m-202", new GmailMessageDetail("m-202", null, partWithMalformedDate));
        assertThat(malformedDate).isNotNull();
        assertThat(malformedDate.receivedAt()).isNull();
    }

    private static String encodeBase64Url(String text) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(text.getBytes(StandardCharsets.UTF_8));
    }
}

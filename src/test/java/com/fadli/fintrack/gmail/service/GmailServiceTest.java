package com.fadli.fintrack.gmail.service;

import com.fadli.fintrack.auth.service.GoogleTokenService;
import com.fadli.fintrack.common.exception.ExternalServiceException;
import com.fadli.fintrack.common.exception.GoogleAccountNotConnectedException;
import com.fadli.fintrack.config.GmailProperties;
import com.fadli.fintrack.gmail.parser.RawEmailInput;
import jakarta.mail.Session;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeBodyPart;
import jakarta.mail.internet.MimeMessage;
import jakarta.mail.internet.MimeMultipart;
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

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.startsWith;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

@ExtendWith(MockitoExtension.class)
class GmailServiceTest {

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
        gmailService = new GmailService(builder, googleTokenService, properties, Runnable::run);
    }

    @Test
    void parseRawEmailToInputHandlesMultipartAlternativeWithoutDuplicatingHtmlAndPlain() throws Exception {
        MimeMessage message = new MimeMessage(Session.getInstance(new Properties()));
        message.setFrom(new InternetAddress("alerts@bank.example.com"));
        message.setSubject("Transfer Berhasil");

        MimeBodyPart plainPart = new MimeBodyPart();
        plainPart.setText("Nominal: IDR 150.000,00\nTujuan: Budi", StandardCharsets.UTF_8.name());

        MimeBodyPart htmlPart = new MimeBodyPart();
        htmlPart.setContent("<p>Nominal: IDR 150.000,00</p><p>Tujuan: Budi</p>", "text/html; charset=UTF-8");

        MimeMultipart alternative = new MimeMultipart("alternative");
        alternative.addBodyPart(plainPart);
        alternative.addBodyPart(htmlPart);
        message.setContent(alternative);

        String raw = encodeMime(message);
        RawEmailInput parsed = GmailService.parseRawEmailToInput("msg-1", raw, null);

        assertThat(parsed).isNotNull();
        assertThat(parsed.messageId()).isEqualTo("msg-1");
        assertThat(parsed.subject()).isEqualTo("Transfer Berhasil");
        assertThat(parsed.from()).isEqualTo("alerts@bank.example.com");
        assertThat(parsed.body()).isEqualTo("Nominal: IDR 150.000,00\nTujuan: Budi");
    }

    @Test
    void parseRawEmailToInputPreservesTableSeparationAndDecodesHtmlEntities() throws Exception {
        MimeMessage message = new MimeMessage(Session.getInstance(new Properties()));
        message.setFrom(new InternetAddress("noreply@bank.co.id"));
        message.setSubject("Payment Notification");
        message.setContent(
                "<table><tr><td>Amount</td><td>IDR&nbsp;250,000</td></tr><tr><td>Merchant</td><td>Coffee &amp; Tea</td></tr></table>",
                "text/html; charset=UTF-8"
        );

        RawEmailInput parsed = GmailService.parseRawEmailToInput("msg-2", encodeMime(message), null);

        assertThat(parsed).isNotNull();
        assertThat(parsed.body()).contains("Amount IDR 250,000");
        assertThat(parsed.body()).contains("Merchant Coffee & Tea");
    }

    @Test
    void parseRawEmailToInputHandlesMalformedInputSafely() {
        assertThat(GmailService.parseRawEmailToInput("bad-msg", "%%%not-valid-base64%%%", null)).isNull();
    }

    @Test
    void listsAndFetchesMessagesUsingUserToken() throws Exception {
        when(googleTokenService.getValidAccessToken(11L)).thenReturn("user-11-google-token");

        MimeMessage mime = new MimeMessage(Session.getInstance(new Properties()));
        mime.setFrom(new InternetAddress("notif@bank.id"));
        mime.setSubject("QRIS Payment");
        mime.setText("Paid IDR 50000", StandardCharsets.UTF_8.name());
        String raw = encodeMime(mime);

        mockServer.expect(requestTo(startsWith("https://gmail.googleapis.com/gmail/v1/users/me/messages?")))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header("Authorization", "Bearer user-11-google-token"))
                .andRespond(withSuccess("{\"messages\":[{\"id\":\"m-100\"}]}", MediaType.APPLICATION_JSON));

        mockServer.expect(requestTo("https://gmail.googleapis.com/gmail/v1/users/me/messages/m-100?format=raw"))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header("Authorization", "Bearer user-11-google-token"))
                .andRespond(withSuccess("{\"id\":\"m-100\",\"raw\":\"" + raw + "\"}", MediaType.APPLICATION_JSON));

        List<String> ids = gmailService.listRecentMessageIdsForUser(11L);
        Map<String, RawEmailInput> results = gmailService.fetchRawEmailsForUser(11L, ids);

        mockServer.verify();
        assertThat(ids).containsExactly("m-100");
        assertThat(results).containsKey("m-100");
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
    void fetchRawEmailsExtractsInternalDateOrFallbackSentDate() throws Exception {
        when(googleTokenService.getValidAccessToken(11L)).thenReturn("user-11-google-token");

        Instant sentInstant = Instant.parse("2026-12-26T05:00:00Z");
        MimeMessage mime = new MimeMessage(Session.getInstance(new Properties()));
        mime.setFrom(new InternetAddress("alerts@bank.id"));
        mime.setSubject("Pembayaran Berhasil");
        mime.setSentDate(Date.from(sentInstant));
        mime.setText("Pembayaran sebesar Rp 45.000", StandardCharsets.UTF_8.name());
        String raw = encodeMime(mime);

        Instant internalInstant = Instant.parse("2026-12-26T05:01:00Z");
        mockServer.expect(requestTo("https://gmail.googleapis.com/gmail/v1/users/me/messages/m-200?format=raw"))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess(
                        "{\"id\":\"m-200\",\"internalDate\":\"" + internalInstant.toEpochMilli() + "\",\"raw\":\"" + raw + "\"}",
                        MediaType.APPLICATION_JSON
                ));

        Map<String, RawEmailInput> fetched = gmailService.fetchRawEmailsForUser(11L, List.of("m-200"));

        mockServer.verify();
        assertThat(fetched).containsKey("m-200");
        assertThat(fetched.get("m-200").receivedAt()).isEqualTo(internalInstant);

        RawEmailInput fallbackDate = GmailService.parseRawEmailToInput("m-201", raw, null);
        assertThat(fallbackDate).isNotNull();
        assertThat(fallbackDate.receivedAt()).isEqualTo(sentInstant);
    }

    private static String encodeMime(MimeMessage message) throws Exception {
        message.saveChanges();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        message.writeTo(out);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(out.toByteArray());
    }
}

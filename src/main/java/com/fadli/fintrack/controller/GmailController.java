package com.fadli.fintrack.controller;

import com.fadli.fintrack.dto.ApiResponse;
import com.fadli.fintrack.dto.EmailSummaryResponse;
import com.fadli.fintrack.service.GmailService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@Slf4j
@RestController
@RequestMapping("/api/gmail")
@RequiredArgsConstructor
public class GmailController {

    private final GmailService gmailService;

    @GetMapping("/latest")
    public ResponseEntity<ApiResponse<List<EmailSummaryResponse>>> getLatestEmails(
            @AuthenticationPrincipal Jwt jwt) {

        Long userId = AuthController.extractUserId(jwt);
        long startNanos = System.nanoTime();
        List<EmailSummaryResponse> emails = gmailService.getLatestEmailsForUser(userId);
        double durationMs = (System.nanoTime() - startNanos) / 1_000_000.0;

        log.info("Retrieved {} Gmail messages for userId={} in {} ms",
                emails.size(), userId, String.format("%.2f", durationMs));

        return ResponseEntity.ok(ApiResponse.success("Latest financial emails retrieved", emails));
    }
}

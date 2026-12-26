package com.fadli.fintrack.gmail.controller;

import com.fadli.fintrack.auth.controller.AuthController;
import com.fadli.fintrack.common.dto.ApiResponse;
import com.fadli.fintrack.gmail.dto.GmailSyncResponse;
import com.fadli.fintrack.gmail.service.GmailSyncService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/gmail")
@RequiredArgsConstructor
public class GmailController {

    private final GmailSyncService gmailSyncService;

    @PostMapping("/sync")
    public ResponseEntity<ApiResponse<GmailSyncResponse>> syncEmails(
            @AuthenticationPrincipal Jwt jwt) {

        Long userId = AuthController.extractUserId(jwt);
        GmailSyncResponse response = gmailSyncService.syncUserEmails(userId);

        return ResponseEntity.ok(ApiResponse.success("Gmail sync completed", response));
    }
}

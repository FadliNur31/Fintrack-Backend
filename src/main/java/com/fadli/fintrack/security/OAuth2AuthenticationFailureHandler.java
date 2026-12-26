package com.fadli.fintrack.security;

import com.fadli.fintrack.common.dto.ApiResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.AuthenticationFailureHandler;
import org.springframework.stereotype.Component;
import org.springframework.web.util.UriComponentsBuilder;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

@Slf4j
@Component
@RequiredArgsConstructor
public class OAuth2AuthenticationFailureHandler implements AuthenticationFailureHandler {

    private final RedirectUriValidator redirectUriValidator;
    private final ObjectMapper objectMapper;

    @Override
    public void onAuthenticationFailure(
            HttpServletRequest request,
            HttpServletResponse response,
            AuthenticationException exception) throws IOException {

        log.warn("Google OAuth2 authentication failed: {}", exception.getMessage());

        SecurityContextHolder.clearContext();
        HttpSession session = request.getSession(false);
        if (session != null) {
            session.invalidate();
        }

        Object attr = request.getAttribute(MobileOAuth2AuthorizationRequestResolver.MOBILE_REDIRECT_URI_ATTR);
        if (attr instanceof String candidate && redirectUriValidator.isValid(candidate)) {
            String validatedRedirectUri = redirectUriValidator.validateAndNormalize(candidate);
            String targetUrl = UriComponentsBuilder.fromUriString(validatedRedirectUri)
                    .queryParam("error", "oauth2_authentication_failed")
                    .build()
                    .encode()
                    .toUriString();
            response.sendRedirect(targetUrl);
            return;
        }

        response.setStatus(HttpStatus.UNAUTHORIZED.value());
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        objectMapper.writeValue(
                response.getWriter(),
                ApiResponse.error("Google OAuth2 authentication failed")
        );
    }
}

package com.fadli.fintrack.security;

import com.fadli.fintrack.common.dto.ApiResponse;
import com.fadli.fintrack.auth.dto.AuthCodeIssuedResponse;
import com.fadli.fintrack.user.entity.User;
import com.fadli.fintrack.auth.service.AuthService;
import com.fadli.fintrack.auth.service.GoogleTokenService;
import com.fadli.fintrack.user.service.UserService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.core.user.OAuth2User;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;
import org.springframework.stereotype.Component;
import org.springframework.web.util.UriComponentsBuilder;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

@Slf4j
@Component
@RequiredArgsConstructor
public class OAuth2LoginSuccessHandler implements AuthenticationSuccessHandler {

    private final UserService userService;
    private final GoogleTokenService googleTokenService;
    private final AuthService authService;
    private final RedirectUriValidator redirectUriValidator;
    private final ObjectMapper objectMapper;

    @Override
    public void onAuthenticationSuccess(
            HttpServletRequest request,
            HttpServletResponse response,
            Authentication authentication) throws IOException {

        if (!(authentication instanceof OAuth2AuthenticationToken oauthToken)) {
            response.sendError(HttpStatus.UNAUTHORIZED.value(), "Unsupported authentication type");
            return;
        }

        OAuth2User oauthUser = oauthToken.getPrincipal();
        String googleSub = oauthUser.getAttribute("sub");
        if (googleSub == null || googleSub.isBlank()) {
            googleSub = oauthToken.getName();
        }
        String email = oauthUser.getAttribute("email");
        String name = oauthUser.getAttribute("name");
        String pictureUrl = oauthUser.getAttribute("picture");

        User user = userService.upsertGoogleUser(googleSub, email, name, pictureUrl);
        googleTokenService.bindGoogleClientToUser(user.getId(), oauthToken.getName());

        String mobileRedirectUri = extractValidatedRedirectUri(request);
        AuthCodeIssuedResponse codeResponse = authService.issueAuthorizationCode(user, mobileRedirectUri);

        clearTemporaryHandshakeSession(request);
        log.info("Google OAuth2 login succeeded for userId={}", user.getId());

        if (mobileRedirectUri != null) {
            String targetUrl = UriComponentsBuilder.fromUriString(mobileRedirectUri)
                    .queryParam("code", codeResponse.code())
                    .build()
                    .encode()
                    .toUriString();
            response.sendRedirect(targetUrl);
            return;
        }

        response.setStatus(HttpStatus.OK.value());
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        objectMapper.writeValue(
                response.getWriter(),
                ApiResponse.success("Authorization code issued", codeResponse)
        );
    }

    private String extractValidatedRedirectUri(HttpServletRequest request) {
        Object attr = request.getAttribute(MobileOAuth2AuthorizationRequestResolver.MOBILE_REDIRECT_URI_ATTR);
        if (attr instanceof String candidate && redirectUriValidator.isValid(candidate)) {
            return redirectUriValidator.validateAndNormalize(candidate);
        }
        return null;
    }

    private static void clearTemporaryHandshakeSession(HttpServletRequest request) {
        SecurityContextHolder.clearContext();
        HttpSession session = request.getSession(false);
        if (session != null) {
            session.invalidate();
        }
    }
}

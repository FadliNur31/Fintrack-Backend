package com.fadli.fintrack.security;

import com.fadli.fintrack.common.dto.ApiResponse;
import com.fadli.fintrack.common.exception.InvalidRedirectUriException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

@RequiredArgsConstructor
public class RedirectUriValidationFilter extends OncePerRequestFilter {

    private static final String OAUTH2_AUTHORIZATION_PREFIX = "/oauth2/authorization/";

    private final RedirectUriValidator redirectUriValidator;
    private final ObjectMapper objectMapper;

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = extractApplicationPath(request);
        return !path.startsWith(OAUTH2_AUTHORIZATION_PREFIX);
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain) throws ServletException, IOException {
        String redirectUri = request.getParameter(MobileOAuth2AuthorizationRequestResolver.REDIRECT_URI_PARAM);
        if (redirectUri != null) {
            try {
                redirectUriValidator.validateAndNormalize(redirectUri);
            } catch (InvalidRedirectUriException ex) {
                response.setStatus(HttpStatus.BAD_REQUEST.value());
                response.setCharacterEncoding(StandardCharsets.UTF_8.name());
                response.setContentType(MediaType.APPLICATION_JSON_VALUE);
                objectMapper.writeValue(response.getWriter(), ApiResponse.error(ex.getMessage()));
                return;
            }
        }
        filterChain.doFilter(request, response);
    }

    private static String extractApplicationPath(HttpServletRequest request) {
        String requestUri = request.getRequestURI();
        if (requestUri == null) {
            return "";
        }
        String contextPath = request.getContextPath();
        if (contextPath != null && !contextPath.isEmpty() && requestUri.startsWith(contextPath)) {
            return requestUri.substring(contextPath.length());
        }
        return requestUri;
    }
}

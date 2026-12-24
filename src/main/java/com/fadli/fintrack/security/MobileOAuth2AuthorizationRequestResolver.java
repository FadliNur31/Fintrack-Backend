package com.fadli.fintrack.security;

import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.web.DefaultOAuth2AuthorizationRequestResolver;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizationRequestResolver;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest;

import jakarta.servlet.http.HttpServletRequest;
import java.util.LinkedHashMap;
import java.util.Map;

public class MobileOAuth2AuthorizationRequestResolver implements OAuth2AuthorizationRequestResolver {

    public static final String MOBILE_REDIRECT_URI_ATTR = "fintrack_mobile_redirect_uri";
    public static final String REDIRECT_URI_PARAM = "redirect_uri";

    private final DefaultOAuth2AuthorizationRequestResolver delegate;
    private final RedirectUriValidator redirectUriValidator;

    public MobileOAuth2AuthorizationRequestResolver(
            ClientRegistrationRepository clientRegistrationRepository,
            RedirectUriValidator redirectUriValidator) {
        this.delegate = new DefaultOAuth2AuthorizationRequestResolver(
                clientRegistrationRepository,
                "/oauth2/authorization"
        );
        this.redirectUriValidator = redirectUriValidator;
    }

    @Override
    public OAuth2AuthorizationRequest resolve(HttpServletRequest request) {
        OAuth2AuthorizationRequest authorizationRequest = delegate.resolve(request);
        return customize(request, authorizationRequest);
    }

    @Override
    public OAuth2AuthorizationRequest resolve(HttpServletRequest request, String clientRegistrationId) {
        OAuth2AuthorizationRequest authorizationRequest = delegate.resolve(request, clientRegistrationId);
        return customize(request, authorizationRequest);
    }

    private OAuth2AuthorizationRequest customize(
            HttpServletRequest request,
            OAuth2AuthorizationRequest authorizationRequest) {
        if (authorizationRequest == null) {
            return null;
        }

        Map<String, Object> additionalParameters = new LinkedHashMap<>(authorizationRequest.getAdditionalParameters());
        additionalParameters.put("access_type", "offline");
        additionalParameters.put("prompt", "consent");

        Map<String, Object> attributes = new LinkedHashMap<>(authorizationRequest.getAttributes());
        String rawRedirectUri = request.getParameter(REDIRECT_URI_PARAM);
        if (rawRedirectUri != null && !rawRedirectUri.isBlank()) {
            String validatedRedirectUri = redirectUriValidator.validateAndNormalize(rawRedirectUri);
            attributes.put(MOBILE_REDIRECT_URI_ATTR, validatedRedirectUri);
        }

        return OAuth2AuthorizationRequest.from(authorizationRequest)
                .additionalParameters(additionalParameters)
                .attributes(attributes)
                .build();
    }
}

package com.fadli.fintrack.security;

import com.fadli.fintrack.config.OAuth2CallbackProperties;
import com.fadli.fintrack.common.exception.InvalidRedirectUriException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RedirectUriValidatorTest {

    private RedirectUriValidator validator;

    @BeforeEach
    void setUp() {
        validator = new RedirectUriValidator(new OAuth2CallbackProperties(List.of(
                "fintrack://auth/callback",
                "https://app.fintrack.test/auth/callback"
        )));
    }

    @Test
    void acceptsAllowlistedCustomSchemeAndAppLink() {
        assertThat(validator.validateAndNormalize("fintrack://auth/callback"))
                .isEqualTo("fintrack://auth/callback");
        assertThat(validator.validateAndNormalize("  https://app.fintrack.test/auth/callback  "))
                .isEqualTo("https://app.fintrack.test/auth/callback");
        assertThat(validator.isValid("fintrack://auth/callback")).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "",
            "   ",
            "/auth/callback",
            "https://evil.com/auth/callback",
            "https://app.fintrack.test.evil.com/auth/callback",
            "https://app.fintrack.test@evil.com/auth/callback",
            "https://app.fintrack.test/auth/callback/extra",
            "https://app.fintrack.test/auth/callback/../admin",
            "fintrack://auth/callback?preinjected=1",
            "fintrack://auth/callback#fragment",
            "https://app.fintrack.test\\@evil.com/auth/callback",
            "javascript:alert(1)"
    })
    void rejectsDisallowedOrMalformedRedirectUris(String maliciousUri) {
        assertThat(validator.isValid(maliciousUri)).isFalse();
        assertThatThrownBy(() -> validator.validateAndNormalize(maliciousUri))
                .isInstanceOf(InvalidRedirectUriException.class);
    }
}

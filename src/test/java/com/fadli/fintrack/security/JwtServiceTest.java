package com.fadli.fintrack.security;

import com.fadli.fintrack.config.JwtConfig;
import com.fadli.fintrack.config.JwtProperties;
import com.fadli.fintrack.user.entity.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwtException;

import javax.crypto.SecretKey;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtServiceTest {

    private JwtProperties jwtProperties;
    private JwtEncoder jwtEncoder;
    private JwtDecoder jwtDecoder;
    private JwtService jwtService;

    @BeforeEach
    void setUp() {
        jwtProperties = new JwtProperties(
                "fintrack-test",
                "unit-test-secret-key-with-at-least-32-bytes-length!",
                900
        );
        JwtConfig jwtConfig = new JwtConfig();
        SecretKey secretKey = jwtConfig.jwtSecretKey(jwtProperties);
        jwtEncoder = jwtConfig.jwtEncoder(secretKey);
        jwtDecoder = jwtConfig.jwtDecoder(secretKey, jwtProperties);
        jwtService = new JwtService(jwtEncoder, jwtProperties);
    }

    @Test
    void generatesAndValidatesAccessToken() {
        User user = User.builder()
                .id(42L)
                .googleSub("google-sub-42")
                .email("alice@example.com")
                .name("Alice")
                .build();

        String token = jwtService.generateAccessToken(user);
        Jwt decoded = jwtDecoder.decode(token);

        assertThat(decoded.getSubject()).isEqualTo("42");
        assertThat(decoded.getClaimAsString("email")).isEqualTo("alice@example.com");
        assertThat(decoded.getClaimAsString("iss")).isEqualTo("fintrack-test");
        assertThat(decoded.getExpiresAt()).isAfter(Instant.now());
    }

    @Test
    void rejectsExpiredAndTamperedTokens() {
        Instant past = Instant.now().minusSeconds(600);
        String expiredToken = jwtEncoder.encode(JwtEncoderParameters.from(
                JwsHeader.with(MacAlgorithm.HS256).build(),
                JwtClaimsSet.builder()
                        .issuer("fintrack-test")
                        .subject("42")
                        .issuedAt(past.minusSeconds(300))
                        .expiresAt(past)
                        .build()
        )).getTokenValue();

        assertThatThrownBy(() -> jwtDecoder.decode(expiredToken))
                .isInstanceOf(JwtException.class);

        User user = User.builder().id(42L).email("alice@example.com").build();
        String validToken = jwtService.generateAccessToken(user);
        String tampered = validToken.substring(0, validToken.length() - 2) + "ab";

        assertThatThrownBy(() -> jwtDecoder.decode(tampered))
                .isInstanceOf(JwtException.class);
    }
}

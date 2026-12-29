package com.fadli.fintrack.user.repository;

import com.fadli.fintrack.user.entity.User;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class UserRepositoryIntegrationTest {

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void findConnectedUserIdsReturnsOnlyMatchingProviderUsersAndIgnoresNonNumericPrincipals() {
        jdbcTemplate.update("DELETE FROM oauth2_authorized_client");

        User connected1 = userRepository.saveAndFlush(User.builder()
                .googleSub("sub-conn-1")
                .email("conn1@example.com")
                .name("Connected 1")
                .build());
        User unconnected = userRepository.saveAndFlush(User.builder()
                .googleSub("sub-unconn")
                .email("unconn@example.com")
                .name("Unconnected")
                .build());
        User connected2 = userRepository.saveAndFlush(User.builder()
                .googleSub("sub-conn-2")
                .email("conn2@example.com")
                .name("Connected 2")
                .build());

        insertAuthorizedClient("google", String.valueOf(connected1.getId()));
        insertAuthorizedClient("google", String.valueOf(connected2.getId()));
        insertAuthorizedClient("other-provider", String.valueOf(unconnected.getId()));
        insertAuthorizedClient("google", "non-numeric-google-sub-orphan");

        List<Long> connectedIds = userRepository.findConnectedUserIds("google");

        assertThat(connectedIds).containsExactly(connected1.getId(), connected2.getId());
    }

    private void insertAuthorizedClient(String registrationId, String principalName) {
        Instant now = Instant.now();
        jdbcTemplate.update(
                """
                INSERT INTO oauth2_authorized_client (
                    client_registration_id,
                    principal_name,
                    access_token_type,
                    access_token_value,
                    access_token_issued_at,
                    access_token_expires_at
                ) VALUES (?, ?, ?, ?, ?, ?)
                """,
                registrationId,
                principalName,
                "Bearer",
                "dummy-token".getBytes(StandardCharsets.UTF_8),
                Timestamp.from(now),
                Timestamp.from(now.plusSeconds(3600))
        );
    }
}

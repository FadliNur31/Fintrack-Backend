package com.fadli.fintrack.user.repository;

import com.fadli.fintrack.user.entity.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface UserRepository extends JpaRepository<User, Long> {

    Optional<User> findByGoogleSub(String googleSub);

    Optional<User> findByEmail(String email);

    @Query(value = """
            SELECT u.id
            FROM users u
            INNER JOIN oauth2_authorized_client c
                ON c.principal_name = CAST(u.id AS VARCHAR)
               AND c.client_registration_id = :registrationId
            ORDER BY u.id ASC
            """, nativeQuery = true)
    List<Long> findConnectedUserIds(@Param("registrationId") String registrationId);
}

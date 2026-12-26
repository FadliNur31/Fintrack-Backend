package com.fadli.fintrack.gmail.repository;

import com.fadli.fintrack.gmail.entity.EmailSyncLog;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Set;

@Repository
public interface EmailSyncLogRepository extends JpaRepository<EmailSyncLog, Long> {

    boolean existsByUserIdAndGmailMessageId(Long userId, String gmailMessageId);

    @Query("SELECT e.gmailMessageId FROM EmailSyncLog e WHERE e.user.id = :userId AND e.gmailMessageId IN :messageIds")
    Set<String> findExistingMessageIds(
            @Param("userId") Long userId,
            @Param("messageIds") Collection<String> messageIds
    );

    List<EmailSyncLog> findByUserIdOrderBySyncedAtDesc(Long userId);
}

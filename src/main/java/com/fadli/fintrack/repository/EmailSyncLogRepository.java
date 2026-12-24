package com.fadli.fintrack.repository;

import com.fadli.fintrack.entity.EmailSyncLog;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface EmailSyncLogRepository extends JpaRepository<EmailSyncLog, Long> {

    boolean existsByUserIdAndGmailMessageId(Long userId, String gmailMessageId);

    List<EmailSyncLog> findByUserIdOrderBySyncedAtDesc(Long userId);
}

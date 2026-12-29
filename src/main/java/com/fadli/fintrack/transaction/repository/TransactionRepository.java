package com.fadli.fintrack.transaction.repository;

import com.fadli.fintrack.transaction.entity.Transaction;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface TransactionRepository extends
        JpaRepository<Transaction, Long>,
        JpaSpecificationExecutor<Transaction>,
        TransactionSummaryQuery {

    Optional<Transaction> findByIdAndUserId(Long id, Long userId);

    List<Transaction> findByUserIdOrderByTransactionDateDesc(Long userId);

    @Query("""
            SELECT DISTINCT t.bankName
            FROM Transaction t
            WHERE t.user.id = :userId
              AND t.bankName IS NOT NULL
            ORDER BY t.bankName ASC
            """)
    List<String> findDistinctBankNamesByUserId(@Param("userId") Long userId);
}

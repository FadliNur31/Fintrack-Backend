package com.fadli.fintrack.transaction.repository;

import com.fadli.fintrack.transaction.entity.Transaction;
import jakarta.persistence.EntityManager;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import lombok.RequiredArgsConstructor;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

@RequiredArgsConstructor
class TransactionSummaryQueryImpl implements TransactionSummaryQuery {

    private final EntityManager entityManager;

    @Override
    public List<TransactionSummaryRow> aggregateSummary(Long userId, Instant from, Instant to, String currency) {
        CriteriaBuilder cb = entityManager.getCriteriaBuilder();
        CriteriaQuery<TransactionSummaryRow> query = cb.createQuery(TransactionSummaryRow.class);
        Root<Transaction> root = query.from(Transaction.class);

        List<Predicate> predicates = new ArrayList<>();
        predicates.add(cb.equal(root.get("user").get("id"), userId));
        if (currency != null) {
            predicates.add(cb.equal(root.get("currency"), currency));
        }
        if (from != null) {
            predicates.add(cb.greaterThanOrEqualTo(root.get("transactionDate"), from));
        }
        if (to != null) {
            predicates.add(cb.lessThanOrEqualTo(root.get("transactionDate"), to));
        }

        query.select(cb.construct(
                        TransactionSummaryRow.class,
                        root.get("currency"),
                        root.get("category"),
                        root.get("transactionType"),
                        cb.sum(root.<BigDecimal>get("amount")),
                        cb.count(root)
                ))
                .where(predicates.toArray(Predicate[]::new))
                .groupBy(root.get("currency"), root.get("category"), root.get("transactionType"))
                .orderBy(cb.asc(root.get("currency")));

        return entityManager.createQuery(query).getResultList();
    }
}

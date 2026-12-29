package com.fadli.fintrack.transaction.repository;

import com.fadli.fintrack.transaction.entity.Transaction;
import com.fadli.fintrack.transaction.entity.TransactionType;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.jpa.domain.Specification;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class TransactionSpecifications {

    private TransactionSpecifications() {
    }

    public static Specification<Transaction> withFilters(
            Long userId,
            TransactionType type,
            String category,
            String bankName,
            String currency,
            Instant from,
            Instant to,
            String search) {

        return (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.equal(root.get("user").get("id"), userId));

            if (type != null) {
                predicates.add(cb.equal(root.get("transactionType"), type));
            }
            if (category != null) {
                predicates.add(cb.equal(root.get("category"), category));
            }
            if (bankName != null) {
                predicates.add(cb.equal(cb.lower(root.get("bankName")), bankName.toLowerCase(Locale.ROOT)));
            }
            if (currency != null) {
                predicates.add(cb.equal(root.get("currency"), currency));
            }
            if (from != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.get("transactionDate"), from));
            }
            if (to != null) {
                predicates.add(cb.lessThanOrEqualTo(root.get("transactionDate"), to));
            }
            if (search != null) {
                String pattern = "%" + escapeLikePattern(search.toLowerCase(Locale.ROOT)) + "%";
                Predicate descMatch = cb.like(cb.lower(root.get("description")), pattern, '\\');
                Predicate refMatch = cb.like(cb.lower(root.get("externalReference")), pattern, '\\');
                predicates.add(cb.or(descMatch, refMatch));
            }

            return cb.and(predicates.toArray(Predicate[]::new));
        };
    }

    private static String escapeLikePattern(String input) {
        return input
                .replace("\\", "\\\\")
                .replace("%", "\\%")
                .replace("_", "\\_");
    }
}

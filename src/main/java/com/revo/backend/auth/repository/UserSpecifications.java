package com.revo.backend.auth.repository;

import com.revo.backend.auth.entity.User;
import com.revo.backend.report.entity.Report;
import com.revo.backend.report.entity.ReportStatus;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import org.springframework.data.jpa.domain.Specification;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class UserSpecifications {

    private UserSpecifications() {
    }

    /**
     * Bộ lọc danh sách và tìm kiếm người dùng phục vụ ADMIN kiểm duyệt (E13).
     * Từ khóa q tìm không phân biệt hoa thường trên fullName, email, phone và khớp chính xác theo ID nếu là số nguyên dương.
     */
    public static Specification<User> adminUsers(
            String keyword,
            Long exactUserId,
            User.Role role,
            User.Status status,
            Boolean emailVerified,
            Boolean phoneVerified,
            Boolean hasPendingReports
    ) {
        return (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();

            if (keyword != null) {
                String pattern = "%" + escapeLike(keyword.toLowerCase(Locale.ROOT)) + "%";
                List<Predicate> keywordPredicates = new ArrayList<>();
                keywordPredicates.add(cb.like(cb.lower(root.get("fullName")), pattern, '!'));
                keywordPredicates.add(cb.like(cb.lower(root.get("email")), pattern, '!'));
                keywordPredicates.add(cb.like(cb.lower(root.get("phone")), pattern, '!'));
                if (exactUserId != null) {
                    keywordPredicates.add(cb.equal(root.get("id"), exactUserId));
                }
                predicates.add(cb.or(keywordPredicates.toArray(Predicate[]::new)));
            }

            if (role != null) {
                predicates.add(cb.equal(root.get("role"), role));
            }

            if (status != null) {
                predicates.add(cb.equal(root.get("status"), status));
            }

            if (emailVerified != null) {
                predicates.add(cb.equal(root.get("emailVerified"), emailVerified));
            }

            if (phoneVerified != null) {
                predicates.add(cb.equal(root.get("phoneVerified"), phoneVerified));
            }

            if (hasPendingReports != null) {
                Subquery<Long> subquery = query.subquery(Long.class);
                Root<Report> reportRoot = subquery.from(Report.class);
                subquery.select(reportRoot.get("id"))
                        .where(
                                cb.equal(reportRoot.get("reportedUser").get("id"), root.get("id")),
                                cb.equal(reportRoot.get("status"), ReportStatus.PENDING)
                        );
                predicates.add(hasPendingReports ? cb.exists(subquery) : cb.not(cb.exists(subquery)));
            }

            return cb.and(predicates.toArray(Predicate[]::new));
        };
    }

    private static String escapeLike(String value) {
        return value.replace("!", "!!")
                .replace("%", "!%")
                .replace("_", "!_");
    }
}

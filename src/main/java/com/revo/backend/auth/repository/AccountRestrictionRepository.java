
package com.revo.backend.auth.repository;

import com.revo.backend.auth.entity.AccountRestriction;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.Optional;

public interface AccountRestrictionRepository
        extends JpaRepository<AccountRestriction, Long> {

    Optional<AccountRestriction>
    findByUser_IdAndReleasedAtIsNull(Long userId);


    // Tìm USER sở hữu restriction trước khi khóa.
// Chỉ đọc ID, không cập nhật dữ liệu.
    @Query("""
    SELECT r.user.id
    FROM AccountRestriction r
    WHERE r.id = :restrictionId
    """)
    Optional<Long> findUserIdByRestrictionId(
            @Param("restrictionId") Long restrictionId
    );

    // Khóa bản ghi hạn chế khi xử lý E08.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
    SELECT r
    FROM AccountRestriction r
    WHERE r.id = :restrictionId
    """)
    Optional<AccountRestriction> findByIdForUpdate(
            @Param("restrictionId") Long restrictionId
    );

    // Chỉ đếm USER_REPORT còn PENDING.
// Không tính ORDER_COMPLAINT.
    @Query(value = """
    SELECT COUNT(*)
    FROM reports
    WHERE type = 'USER_REPORT'
      AND status = 'PENDING'
      AND reported_user_id = :userId
    """, nativeQuery = true)
    long countPendingUserReports(
            @Param("userId") Long userId
    );

}

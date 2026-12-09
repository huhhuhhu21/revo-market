package com.revo.backend.notification.repository;

import com.revo.backend.notification.entity.Notification;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface NotificationRepository extends JpaRepository<Notification, Long> {

    /**
     * F05: Lấy danh sách thông báo của chính người dùng (mới nhất trước).
     */
    @Query(
            value = """
   SELECT n
   FROM Notification n
   WHERE n.user.id = :userId
     AND (:unreadOnly = false OR n.readAt IS NULL)
   ORDER BY n.createdAt DESC, n.id DESC
   """,
            countQuery = """
   SELECT COUNT(n)
   FROM Notification n
   WHERE n.user.id = :userId
     AND (:unreadOnly = false OR n.readAt IS NULL)
   """
    )
    Page<Notification> findUserNotifications(
            @Param("userId") Long userId,
            @Param("unreadOnly") boolean unreadOnly,
            Pageable pageable
    );

    /**
     * F06: Khóa bản ghi thông báo thuộc đúng chủ sở hữu để đánh dấu đọc an toàn.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
  SELECT n
  FROM Notification n
  WHERE n.id = :notificationId
    AND n.user.id = :userId
  """)
    Optional<Notification> findByIdAndUserIdForUpdate(
            @Param("notificationId") Long notificationId,
            @Param("userId") Long userId
    );

    /**
     * F07: Đếm số thông báo nghiệp vụ chưa đọc của người dùng.
     */
    long countByUser_IdAndReadAtIsNull(Long userId);
}
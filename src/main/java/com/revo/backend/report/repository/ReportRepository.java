package com.revo.backend.report.repository;

import com.revo.backend.report.entity.Report;
import com.revo.backend.report.entity.ReportStatus;
import com.revo.backend.report.entity.ReportType;
import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ReportRepository extends JpaRepository<Report, Long> {

    /**
     * Khóa bản ghi report khi ADMIN xử lý để ngăn 2 ADMIN resolve đồng thời.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT r FROM Report r WHERE r.id = :reportId")
    Optional<Report> findByIdForUpdate(@Param("reportId") Long reportId);

    /**
     * Kiểm tra sớm trùng phản ánh PENDING theo người bị tố cáo (USER_REPORT).
     */
    boolean existsByReporter_IdAndReportedUser_IdAndTypeAndStatus(
            Long reporterId,
            Long reportedUserId,
            ReportType type,
            ReportStatus status
    );

    /**
     * Kiểm tra sớm trùng phản ánh PENDING theo đơn hàng (ORDER_COMPLAINT).
     */
    boolean existsByReporter_IdAndOrder_IdAndTypeAndStatus(
            Long reporterId,
            Long orderId,
            ReportType type,
            ReportStatus status
    );

    /**
     * E02: Danh sách phản ánh của chính người dùng đang đăng nhập (mới nhất trước).
     */
    @Query(
            value = """
   SELECT r
   FROM Report r
   WHERE r.reporter.id = :reporterId
   AND (:type IS NULL OR r.type = :type)
   AND (:status IS NULL OR r.status = :status)
   ORDER BY r.createdAt DESC, r.id DESC
   """,
            countQuery = """
   SELECT COUNT(r)
   FROM Report r
   WHERE r.reporter.id = :reporterId
   AND (:type IS NULL OR r.type = :type)
   AND (:status IS NULL OR r.status = :status)
   """
    )
    Page<Report> findMyReports(
            @Param("reporterId") Long reporterId,
            @Param("type") ReportType type,
            @Param("status") ReportStatus status,
            Pageable pageable
    );

    /**
     * E04: Hàng đợi phản ánh của ADMIN.
     * Sắp xếp PENDING trước RESOLVED; trong cùng trạng thái xếp cũ nhất trước (created_at ASC, id ASC).
     */
    @Query(
            value = """
   SELECT r.*
   FROM reports r
   WHERE (:type IS NULL OR r.type = :type)
   AND (:status IS NULL OR r.status = :status)
   AND (:reporterId IS NULL OR r.reporter_id = :reporterId)
   AND (:reportedUserId IS NULL OR r.reported_user_id = :reportedUserId)
   AND (:orderId IS NULL OR r.order_id = :orderId)
   ORDER BY
    CASE r.status
     WHEN 'PENDING' THEN 0
     WHEN 'RESOLVED' THEN 1
     ELSE 2
    END ASC,
    r.created_at ASC,
    r.id ASC
   """,
            countQuery = """
   SELECT COUNT(*)
   FROM reports r
   WHERE (:type IS NULL OR r.type = :type)
   AND (:status IS NULL OR r.status = :status)
   AND (:reporterId IS NULL OR r.reporter_id = :reporterId)
   AND (:reportedUserId IS NULL OR r.reported_user_id = :reportedUserId)
   AND (:orderId IS NULL OR r.order_id = :orderId)
   """,
            nativeQuery = true
    )
    Page<Report> findAdminReports(
            @Param("type") String type,
            @Param("status") String status,
            @Param("reporterId") Long reporterId,
            @Param("reportedUserId") Long reportedUserId,
            @Param("orderId") Long orderId,
            Pageable pageable
    );

    /**
     * Thống kê báo cáo/khiếu nại theo lô cho từng người dùng bị báo cáo (E13, chống N+1).
     * Cột trả về: [reported_user_id, pending_user_reports, pending_all_reports, total_reports].
     */
    @Query(value = """
        SELECT
            reported_user_id,
            COALESCE(SUM(CASE WHEN type = 'USER_REPORT' AND status = 'PENDING' THEN 1 ELSE 0 END), 0),
            COALESCE(SUM(CASE WHEN status = 'PENDING' THEN 1 ELSE 0 END), 0),
            COUNT(*)
        FROM reports
        WHERE reported_user_id IN (:userIds)
        GROUP BY reported_user_id
        """, nativeQuery = true)
    List<Object[]> countModerationStatsByReportedUserIds(@Param("userIds") Collection<Long> userIds);
}
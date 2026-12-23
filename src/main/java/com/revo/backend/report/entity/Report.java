package com.revo.backend.report.entity;

import com.revo.backend.auth.entity.User;
import com.revo.backend.order.entity.Order;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "reports")
public class Report {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "reporter_id", nullable = false)
    private User reporter;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "reported_user_id")
    private User reportedUser;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "order_id")
    private Order order;

    @Enumerated(EnumType.STRING)
    @Column(name = "type", nullable = false, length = 24)
    private ReportType type;

    @Column(name = "content", columnDefinition = "TEXT")
    private String content;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "evidence_images", nullable = false, columnDefinition = "json")
    private List<String> evidenceImages = new ArrayList<>();

    @Column(name = "evidence_video_url", length = 2048)
    private String evidenceVideoUrl;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 16)
    private ReportStatus status = ReportStatus.PENDING;

    @Enumerated(EnumType.STRING)
    @Column(name = "resolution_action", length = 64)
    private ReportResolutionAction resolutionAction;

    @Column(name = "resolution_reason", columnDefinition = "TEXT")
    private String resolutionReason;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "resolved_by")
    private User resolvedBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "resolved_at")
    private LocalDateTime resolvedAt;

    protected Report() {}

    /**
     * Khởi tạo báo cáo người dùng (USER_REPORT): bắt buộc có reportedUser, không có order.
     */
    public static Report userReport(
            User reporter,
            User reportedUser,
            String content,
            List<String> evidenceImages,
            LocalDateTime now
    ) {
        return userReport(reporter, reportedUser, content, evidenceImages, null, now);
    }

    public static Report userReport(
            User reporter,
            User reportedUser,
            String content,
            List<String> evidenceImages,
            String evidenceVideoUrl,
            LocalDateTime now
    ) {
        Report report = new Report();
        report.reporter = reporter;
        report.reportedUser = reportedUser;
        report.order = null;
        report.type = ReportType.USER_REPORT;
        report.content = content;
        report.evidenceImages = evidenceImages == null ? List.of() : List.copyOf(evidenceImages);
        report.evidenceVideoUrl = evidenceVideoUrl;
        report.status = ReportStatus.PENDING;
        report.createdAt = now;
        return report;
    }

    /**
     * Khởi tạo khiếu nại đơn hàng (ORDER_COMPLAINT): bắt buộc có order, reportedUser tùy chọn.
     */
    public static Report orderComplaint(
            User reporter,
            Order order,
            User reportedUser,
            String content,
            List<String> evidenceImages,
            LocalDateTime now
    ) {
        return orderComplaint(reporter, order, reportedUser, content, evidenceImages, null, now);
    }

    public static Report orderComplaint(
            User reporter,
            Order order,
            User reportedUser,
            String content,
            List<String> evidenceImages,
            String evidenceVideoUrl,
            LocalDateTime now
    ) {
        Report report = new Report();
        report.reporter = reporter;
        report.reportedUser = reportedUser;
        report.order = order;
        report.type = ReportType.ORDER_COMPLAINT;
        report.content = content;
        report.evidenceImages = evidenceImages == null ? List.of() : List.copyOf(evidenceImages);
        report.evidenceVideoUrl = evidenceVideoUrl;
        report.status = ReportStatus.PENDING;
        report.createdAt = now;
        return report;
    }

    /**
     * Gán dấu vết đối tượng bị hạn chế cho ORDER_COMPLAINT ban đầu không chỉ định reportedUser.
     */
    public void assignReportedUser(User targetUser) {
        if (this.status != ReportStatus.PENDING) {
            throw new IllegalStateException("Cannot assign target to resolved report");
        }
        this.reportedUser = targetUser;
    }

    /**
     * Đánh dấu phản ánh đã được ADMIN giải quyết (chỉ cho phép 1 lần chuyển PENDING -> RESOLVED).
     */
    public void resolve(
            ReportResolutionAction action,
            String reason,
            User admin,
            LocalDateTime now
    ) {
        if (this.status != ReportStatus.PENDING) {
            throw new IllegalStateException("Report is already resolved");
        }
        this.status = ReportStatus.RESOLVED;
        this.resolutionAction = action;
        this.resolutionReason = reason;
        this.resolvedBy = admin;
        this.resolvedAt = now;
    }

    public Long getId() { return id; }
    public User getReporter() { return reporter; }
    public User getReportedUser() { return reportedUser; }
    public Order getOrder() { return order; }
    public ReportType getType() { return type; }
    public String getContent() { return content; }
    public List<String> getEvidenceImages() { return evidenceImages; }
    public String getEvidenceVideoUrl() { return evidenceVideoUrl; }
    public ReportStatus getStatus() { return status; }
    public ReportResolutionAction getResolutionAction() { return resolutionAction; }
    public String getResolutionReason() { return resolutionReason; }
    public User getResolvedBy() { return resolvedBy; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public LocalDateTime getResolvedAt() { return resolvedAt; }
}
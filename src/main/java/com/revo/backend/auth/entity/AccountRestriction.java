
package com.revo.backend.auth.entity;

import jakarta.persistence.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "account_restrictions")
public class AccountRestriction {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Column(name = "report_id")
    private Long reportId;

    @Column(name = "reason", nullable = false, columnDefinition = "TEXT")
    private String reason;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "restricted_by", nullable = false)
    private User restrictedBy;

    @Column(name = "restricted_at", nullable = false)
    private LocalDateTime restrictedAt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "released_by")
    private User releasedBy;

    @Column(name = "released_at")
    private LocalDateTime releasedAt;

    @Column(name = "release_reason", columnDefinition = "TEXT")
    private String releaseReason;

    protected AccountRestriction() {}

    public static AccountRestriction direct(
            User user,
            User admin,
            String reason,
            LocalDateTime now
    ) {
        AccountRestriction r = new AccountRestriction();

        r.user = user;
        r.reportId = null;
        r.reason = reason;
        r.restrictedBy = admin;
        r.restrictedAt = now;

        return r;
    }

    public Long getId() { return id; }
    public User getUser() { return user; }
    public Long getReportId() { return reportId; }
    public String getReason() { return reason; }
    public User getRestrictedBy() { return restrictedBy; }
    public LocalDateTime getRestrictedAt() { return restrictedAt; }
    public User getReleasedBy() { return releasedBy; }
    public LocalDateTime getReleasedAt() { return releasedAt; }
    public String getReleaseReason() { return releaseReason; }
    public boolean isActive() { return releasedAt == null; }


    public void release(
            User admin,
            String reason,
            LocalDateTime now
    ) {
        if (releasedAt != null) {
            throw new IllegalStateException(
                    "Restriction already released"
            );
        }

        if (now.isBefore(restrictedAt)) {
            throw new IllegalStateException(
                    "Release time cannot precede restriction time"
            );
        }

        this.releasedBy = admin;
        this.releasedAt = now;
        this.releaseReason = reason;
    }
    /**
     * Tạo bản ghi hạn chế tài khoản phát sinh từ việc giải quyết báo cáo/khiếu nại (E05).
     */
    public static AccountRestriction fromReport(
            User user,
            Long reportId,
            User admin,
            String reason,
            LocalDateTime now
    ) {
        AccountRestriction r = new AccountRestriction();
        r.user = user;
        r.reportId = reportId;
        r.reason = reason;
        r.restrictedBy = admin;
        r.restrictedAt = now;
        return r;
    }
}

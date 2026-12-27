package com.revo.backend.auth.dto;

import com.revo.backend.auth.entity.User;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * DTO danh sách & tìm kiếm người dùng phục vụ ADMIN kiểm duyệt (E13).
 * Không bao giờ trả thông tin nhạy cảm như passwordHash hay loginFailedAt.
 */
public record AdminUserPageResponse(
        List<AdminUserItem> items,
        int page,
        int size,
        long totalElements,
        boolean hasNext
) {

    public record AdminUserItem(
            Long id,
            User.Role role,
            User.Status status,
            String fullName,
            String email,
            String phone,
            boolean emailVerified,
            boolean phoneVerified,
            String avatarUrl,
            String province,
            String ward,
            OffsetDateTime createdAt,
            OffsetDateTime updatedAt,
            ActiveRestrictionSummary activeRestriction,
            ModerationSummary moderation,
            boolean canRestrict,
            boolean canReleaseRestriction
    ) {}

    public record ActiveRestrictionSummary(
            Long restrictionId,
            Long reportId,
            String reason,
            Long restrictedBy,
            OffsetDateTime restrictedAt
    ) {}

    public record ModerationSummary(
            long pendingUserReportsCount,
            long pendingReportsCount,
            long totalReportsAgainstCount,
            long totalRestrictionsCount,
            long totalListingsCount,
            long activeListingsCount,
            long adminHiddenListingsCount
    ) {}
}

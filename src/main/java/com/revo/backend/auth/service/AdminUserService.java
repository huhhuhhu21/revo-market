package com.revo.backend.auth.service;

import com.revo.backend.auth.dto.AdminUserPageResponse;
import com.revo.backend.auth.entity.AccountRestriction;
import com.revo.backend.auth.entity.User;
import com.revo.backend.auth.repository.AccountRestrictionRepository;
import com.revo.backend.auth.repository.UserRepository;
import com.revo.backend.auth.repository.UserSpecifications;
import com.revo.backend.common.exception.BusinessException;
import com.revo.backend.common.exception.ErrorCode;
import com.revo.backend.listing.repository.ListingRepository;
import com.revo.backend.report.repository.ReportRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.text.Normalizer;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * E13: Liệt kê và tìm kiếm toàn bộ người dùng phục vụ ADMIN kiểm duyệt.
 * Nạp tín hiệu kiểm duyệt (hạn chế hiệu lực, báo cáo, tin đăng) theo lô nhằm tránh N+1.
 */
@Service
public class AdminUserService {

    private static final int MAX_KEYWORD_LENGTH = 100;
    private static final int MAX_PAGE_SIZE = 100;

    private final UserRepository userRepository;
    private final AccountRestrictionRepository restrictionRepository;
    private final ReportRepository reportRepository;
    private final ListingRepository listingRepository;

    public AdminUserService(
            UserRepository userRepository,
            AccountRestrictionRepository restrictionRepository,
            ReportRepository reportRepository,
            ListingRepository listingRepository
    ) {
        this.userRepository = userRepository;
        this.restrictionRepository = restrictionRepository;
        this.reportRepository = reportRepository;
        this.listingRepository = listingRepository;
    }

    @Transactional(readOnly = true)
    public AdminUserPageResponse getUsers(
            Long adminId,
            String rawKeyword,
            String rawStatus,
            String rawRole,
            String rawEmailVerified,
            String rawPhoneVerified,
            String rawHasPendingReports,
            int page,
            int size
    ) {
        requireActiveAdmin(adminId);

        if (page < 0 || size < 1 || size > MAX_PAGE_SIZE || (long) page * size > Integer.MAX_VALUE) {
            throw new BusinessException(ErrorCode.INVALID_PAGINATION);
        }

        String keyword = parseKeyword(rawKeyword);
        Long exactUserId = parseExactPositiveIdOrNull(keyword);
        User.Status status = parseStatus(rawStatus);
        User.Role role = parseRole(rawRole);
        Boolean emailVerified = parseOptionalBoolean(rawEmailVerified);
        Boolean phoneVerified = parseOptionalBoolean(rawPhoneVerified);
        Boolean hasPendingReports = parseOptionalBoolean(rawHasPendingReports);

        PageRequest pageable = PageRequest.of(
                page,
                size,
                Sort.by(
                        Sort.Order.desc("createdAt"),
                        Sort.Order.desc("id")
                )
        );

        Page<User> result = userRepository.findAll(
                UserSpecifications.adminUsers(
                        keyword,
                        exactUserId,
                        role,
                        status,
                        emailVerified,
                        phoneVerified,
                        hasPendingReports
                ),
                pageable
        );

        List<User> users = result.getContent();
        if (users.isEmpty()) {
            return new AdminUserPageResponse(
                    List.of(),
                    result.getNumber(),
                    result.getSize(),
                    result.getTotalElements(),
                    result.hasNext()
            );
        }

        List<Long> userIds = users.stream().map(User::getId).toList();

        // Nạp theo lô hạn chế đang hiệu lực, tổng số lần hạn chế, báo cáo và bài đăng để chống N+1.
        Map<Long, AdminUserPageResponse.ActiveRestrictionSummary> activeRestrictions = new HashMap<>();
        for (AccountRestriction r : restrictionRepository.findActiveByUserIds(userIds)) {
            activeRestrictions.putIfAbsent(
                    r.getUser().getId(),
                    new AdminUserPageResponse.ActiveRestrictionSummary(
                            r.getId(),
                            r.getReportId(),
                            r.getReason(),
                            r.getRestrictedBy().getId(),
                            utc(r.getRestrictedAt())
                    )
            );
        }

        Map<Long, Long> totalRestrictionsMap = new HashMap<>();
        for (Object[] row : restrictionRepository.countTotalByUserIds(userIds)) {
            totalRestrictionsMap.put(toLong(row[0]), toLong(row[1]));
        }

        Map<Long, long[]> reportStatsMap = new HashMap<>();
        for (Object[] row : reportRepository.countModerationStatsByReportedUserIds(userIds)) {
            reportStatsMap.put(
                    toLong(row[0]),
                    new long[]{toLong(row[1]), toLong(row[2]), toLong(row[3])}
            );
        }

        Map<Long, long[]> listingStatsMap = new HashMap<>();
        for (Object[] row : listingRepository.countModerationStatsBySellerIds(userIds)) {
            listingStatsMap.put(
                    toLong(row[0]),
                    new long[]{toLong(row[1]), toLong(row[2]), toLong(row[3])}
            );
        }

        List<AdminUserPageResponse.AdminUserItem> items = users.stream()
                .map(user -> toItem(
                        user,
                        activeRestrictions.get(user.getId()),
                        totalRestrictionsMap.getOrDefault(user.getId(), 0L),
                        reportStatsMap.get(user.getId()),
                        listingStatsMap.get(user.getId())
                ))
                .toList();

        return new AdminUserPageResponse(
                items,
                result.getNumber(),
                result.getSize(),
                result.getTotalElements(),
                result.hasNext()
        );
    }

    private AdminUserPageResponse.AdminUserItem toItem(
            User user,
            AdminUserPageResponse.ActiveRestrictionSummary activeRestriction,
            long totalRestrictionsCount,
            long[] reportStats,
            long[] listingStats
    ) {
        long pendingUserReportsCount = reportStats == null ? 0L : reportStats[0];
        long pendingReportsCount = reportStats == null ? 0L : reportStats[1];
        long totalReportsAgainstCount = reportStats == null ? 0L : reportStats[2];

        long totalListingsCount = listingStats == null ? 0L : listingStats[0];
        long activeListingsCount = listingStats == null ? 0L : listingStats[1];
        long adminHiddenListingsCount = listingStats == null ? 0L : listingStats[2];

        // Khớp 1:1 với quy tắc E07 (chỉ hạn chế USER đã xác minh email đang ACTIVE và chưa có hạn chế hiệu lực).
        boolean canRestrict = user.getRole() == User.Role.USER
                && user.isEmailVerified()
                && user.getStatus() == User.Status.ACTIVE
                && activeRestriction == null;

        // Khớp 1:1 với quy tắc E08 (chỉ gỡ hạn chế khi USER đang RESTRICTED, có bản ghi hiệu lực và không còn USER_REPORT PENDING).
        boolean canReleaseRestriction = user.getRole() == User.Role.USER
                && user.getStatus() == User.Status.RESTRICTED
                && activeRestriction != null
                && pendingUserReportsCount == 0;

        return new AdminUserPageResponse.AdminUserItem(
                user.getId(),
                user.getRole(),
                user.getStatus(),
                user.getFullName(),
                user.getEmail(),
                user.getPhone(),
                user.isEmailVerified(),
                user.isPhoneVerified(),
                user.getAvatarUrl(),
                user.getProvince(),
                user.getWard(),
                utc(user.getCreatedAt()),
                utc(user.getUpdatedAt()),
                activeRestriction,
                new AdminUserPageResponse.ModerationSummary(
                        pendingUserReportsCount,
                        pendingReportsCount,
                        totalReportsAgainstCount,
                        totalRestrictionsCount,
                        totalListingsCount,
                        activeListingsCount,
                        adminHiddenListingsCount
                ),
                canRestrict,
                canReleaseRestriction
        );
    }

    private void requireActiveAdmin(Long adminId) {
        if (adminId == null) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
        User admin = userRepository.findById(adminId)
                .orElseThrow(() -> new BusinessException(ErrorCode.FORBIDDEN));
        if (admin.getRole() != User.Role.ADMIN || admin.getStatus() != User.Status.ACTIVE) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
    }

    private static String parseKeyword(String raw) {
        if (raw == null) {
            return null;
        }
        String normalized = Normalizer.normalize(raw.trim(), Normalizer.Form.NFC);
        if (normalized.isEmpty()) {
            return null;
        }
        if (normalized.length() > MAX_KEYWORD_LENGTH) {
            throw new BusinessException(ErrorCode.INVALID_FILTER);
        }
        return normalized;
    }

    private static Long parseExactPositiveIdOrNull(String keyword) {
        if (keyword == null || !keyword.matches("[0-9]+")) {
            return null;
        }
        try {
            long id = Long.parseLong(keyword);
            return id > 0 ? id : null;
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private static User.Status parseStatus(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String value = raw.trim().toUpperCase(Locale.ROOT);
        if ("ALL".equals(value)) {
            return null;
        }
        try {
            return User.Status.valueOf(value);
        } catch (IllegalArgumentException ex) {
            throw new BusinessException(ErrorCode.INVALID_STATUS_FILTER);
        }
    }

    private static User.Role parseRole(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String value = raw.trim().toUpperCase(Locale.ROOT);
        if ("ALL".equals(value)) {
            return null;
        }
        try {
            return User.Role.valueOf(value);
        } catch (IllegalArgumentException ex) {
            throw new BusinessException(ErrorCode.INVALID_FILTER);
        }
    }

    private static Boolean parseOptionalBoolean(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String value = raw.trim().toLowerCase(Locale.ROOT);
        return switch (value) {
            case "true" -> Boolean.TRUE;
            case "false" -> Boolean.FALSE;
            default -> throw new BusinessException(ErrorCode.INVALID_FILTER);
        };
    }

    private static long toLong(Object value) {
        return value == null ? 0L : ((Number) value).longValue();
    }

    private static OffsetDateTime utc(LocalDateTime value) {
        return value == null ? null : value.atOffset(ZoneOffset.UTC);
    }
}

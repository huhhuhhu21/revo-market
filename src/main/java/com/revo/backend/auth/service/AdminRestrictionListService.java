
package com.revo.backend.auth.service;

import com.revo.backend.auth.dto.AdminRestrictionPageResponse;
import com.revo.backend.auth.dto.RestrictionResponse;
import com.revo.backend.auth.entity.AccountRestriction;
import com.revo.backend.auth.entity.User;
import com.revo.backend.auth.repository.AccountRestrictionRepository;
import com.revo.backend.auth.repository.UserRepository;

import com.revo.backend.common.exception.BusinessException;
import com.revo.backend.common.exception.ErrorCode;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;

@Service
public class AdminRestrictionListService {

    private final AccountRestrictionRepository restrictionRepository;
    private final UserRepository userRepository;

    public AdminRestrictionListService(
            AccountRestrictionRepository restrictionRepository,
            UserRepository userRepository
    ) {
        this.restrictionRepository = restrictionRepository;
        this.userRepository = userRepository;
    }

    @Transactional(readOnly = true)
    public AdminRestrictionPageResponse getRestrictions(
            Long adminId,
            String rawUserId,
            String rawActiveOnly,
            int page,
            int size
    ) {
        // 1. Kiểm tra ADMIN hiện đang ACTIVE.
        User admin = userRepository.findById(adminId)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.FORBIDDEN
                ));

        if (admin.getRole() != User.Role.ADMIN
                || admin.getStatus() != User.Status.ACTIVE) {
            throw new BusinessException(
                    ErrorCode.FORBIDDEN
            );
        }

        // 2. Kiểm tra phân trang và chống tràn offset (đồng bộ trả INVALID_PAGINATION).
        if (page < 0 || size < 1 || size > 100 || (long) page * size > Integer.MAX_VALUE) {
            throw new BusinessException(
                    ErrorCode.INVALID_PAGINATION
            );
        }

        // 3. Chuẩn hóa bộ lọc.
        Long userId = parseUserId(rawUserId);

        boolean activeOnly = parseActiveOnly(
                rawActiveOnly
        );

        // 4. Tạo thông tin phân trang.
        PageRequest pageable = PageRequest.of(
                page,
                size
        );

        // 5. Truy vấn database.
        Page<AccountRestriction> result =
                restrictionRepository.findAdminRestrictions(
                        userId,
                        activeOnly,
                        pageable
                );

        // 6. Chuyển dữ liệu entity sang DTO.

        List<RestrictionResponse> items =
                result.getContent()
                        .stream()
                        .map(AdminRestrictionListService::toResponse)
                        .toList();

        // 7. Trả kết quả đúng cấu trúc E06.
        return new AdminRestrictionPageResponse(
                items,
                result.getNumber(),
                result.getSize(),
                result.getTotalElements(),
                result.hasNext()
        );
    }

    private static RestrictionResponse toResponse(
            AccountRestriction restriction
    ) {
        return new RestrictionResponse(
                restriction.getId(),
                restriction.getUser().getId(),
                restriction.getReportId(),
                restriction.getReason(),

                restriction.getRestrictedBy().getId(),
                utc(restriction.getRestrictedAt()),

                restriction.isActive(),

                restriction.getReleasedBy() == null
                        ? null
                        : restriction.getReleasedBy().getId(),

                utc(restriction.getReleasedAt()),
                restriction.getReleaseReason()
        );
    }

    private static Long parseUserId(String raw) {

        // Không truyền userId: xem tất cả tài khoản.
        if (raw == null) {
            return null;
        }

        String value = raw.trim();

        if (!value.matches("[0-9]+")) {
            throw new BusinessException(
                    ErrorCode.INVALID_FILTER
            );
        }

        try {
            long id = Long.parseLong(value);

            if (id > 0) {
                return id;
            }

        } catch (NumberFormatException ignored) {
            // Chuyển thành mã lỗi chuẩn.
        }

        throw new BusinessException(
                ErrorCode.INVALID_FILTER
        );
    }

    private static boolean parseActiveOnly(String raw) {

        // Không truyền: chỉ xem hạn chế đang hiệu lực.
        if (raw == null) {
            return true;
        }

        String value = raw.trim()
                .toLowerCase(Locale.ROOT);

        return switch (value) {
            case "true" -> true;
            case "false" -> false;
            default -> throw new BusinessException(
                    ErrorCode.INVALID_FILTER
            );
        };
    }

    private static OffsetDateTime utc(
            LocalDateTime value
    ) {
        return value == null
                ? null
                : value.atOffset(ZoneOffset.UTC);
    }
}

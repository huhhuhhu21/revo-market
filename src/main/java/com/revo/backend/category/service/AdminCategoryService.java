package com.revo.backend.category.service;

import com.revo.backend.auth.entity.User;
import com.revo.backend.auth.repository.UserRepository;
import com.revo.backend.category.CategoryStatus;
import com.revo.backend.category.dto.AdminCategoryPageResponse;
import com.revo.backend.category.dto.AdminCategoryResponse;
import com.revo.backend.category.dto.CreateCategoryRequest;
import com.revo.backend.category.entity.Category;
import com.revo.backend.category.repository.CategoryRepository;
import com.revo.backend.common.exception.BusinessException;
import com.revo.backend.common.exception.ErrorCode;
import jakarta.persistence.EntityManager;
import java.sql.SQLException;
import java.text.Normalizer;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

@Service
public class AdminCategoryService {

    private static final int MAX_NAME_LENGTH = 120;
    private static final Set<String> ALLOWED_PATCH_FIELDS = Set.of("name", "status");

    private final CategoryRepository categoryRepository;
    private final UserRepository userRepository;
    private final EntityManager entityManager;

    public AdminCategoryService(
            CategoryRepository categoryRepository,
            UserRepository userRepository,
            EntityManager entityManager
    ) {
        this.categoryRepository = categoryRepository;
        this.userRepository = userRepository;
        this.entityManager = entityManager;
    }

    // =========================================================================
    // G01 — GET /api/v1/admin/categories (Liệt kê cả ACTIVE và INACTIVE)
    // =========================================================================
    @Transactional(readOnly = true)
    public AdminCategoryPageResponse getCategories(
            Long adminId,
            int page,
            int size,
            String rawStatus,
            String rawKeyword
    ) {
        requireActiveAdmin(adminId);

        if (page < 0 || size < 1 || size > 100 || (long) page * size > Integer.MAX_VALUE) {
            throw new BusinessException(ErrorCode.INVALID_PAGINATION);
        }

        CategoryStatus statusFilter = parseStatusFilter(rawStatus);
        String keywordPattern = buildKeywordPattern(rawKeyword);

        // Sắp xếp cố định theo tên tăng dần, kèm id để thứ tự phân trang ổn định
        PageRequest pageable = PageRequest.of(
                page,
                size,
                Sort.by(
                        Sort.Order.asc("name"),
                        Sort.Order.asc("id")
                )
        );

        Page<Category> result = categoryRepository.findAdminCategories(
                statusFilter,
                keywordPattern,
                pageable
        );

        List<AdminCategoryResponse> items = result.getContent()
                .stream()
                .map(AdminCategoryService::toResponse)
                .toList();

        return new AdminCategoryPageResponse(
                items,
                result.getNumber(),
                result.getSize(),
                result.getTotalElements(),
                result.hasNext()
        );
    }

    // =========================================================================
    // G02 — POST /api/v1/admin/categories (Tạo danh mục mới mặc định ACTIVE)
    // =========================================================================
    @Transactional
    public AdminCategoryResponse createCategory(
            Long adminId,
            CreateCategoryRequest request
    ) {
        requireActiveAdmin(adminId);

        if (request == null || request.name() == null) {
            throw new BusinessException(ErrorCode.CATEGORY_INVALID_NAME);
        }

        String normalizedName = normalizeAndValidateName(request.name());

        // Kiểm tra sớm trước khi ghi DB để báo lỗi gọn
        if (categoryRepository.existsByNameIgnoreCase(normalizedName)) {
            throw new BusinessException(ErrorCode.CATEGORY_DUPLICATE_NAME);
        }

        Category category = Category.create(normalizedName);
        try {
            category = categoryRepository.saveAndFlush(category);
        } catch (DataIntegrityViolationException ex) {
            // Bắt trường hợp 2 ADMIN tạo cùng tên đồng thời vượt qua bước check trên
            if (isDuplicateNameViolation(ex)) {
                throw new BusinessException(ErrorCode.CATEGORY_DUPLICATE_NAME);
            }
            throw ex;
        }

        // Nạp lại createdAt và updatedAt do MySQL tự sinh
        entityManager.refresh(category);
        return toResponse(category);
    }

    // =========================================================================
    // G03 — PATCH /api/v1/admin/categories/{categoryId} (Đổi tên / trạng thái)
    // =========================================================================
    @Transactional
    public AdminCategoryResponse updateCategory(
            Long adminId,
            String rawCategoryId,
            JsonNode patch
    ) {
        requireActiveAdmin(adminId);
        Long categoryId = parseCategoryId(rawCategoryId);

        // 1. Validate cấu trúc JSON và từ chối trường lạ hoặc body rỗng
        validatePatchBody(patch);

        // 2. Parse và validate giá trị từng trường trước khi mở khóa dòng DB
        String newName = null;
        if (patch.has("name")) {
            JsonNode nameNode = patch.get("name");
            if (nameNode == null || !nameNode.isTextual()) {
                throw new BusinessException(ErrorCode.CATEGORY_INVALID_NAME);
            }
            newName = normalizeAndValidateName(nameNode.textValue());
        }

        CategoryStatus newStatus = null;
        if (patch.has("status")) {
            JsonNode statusNode = patch.get("status");
            if (statusNode == null || !statusNode.isTextual()) {
                throw new BusinessException(ErrorCode.CATEGORY_INVALID_STATUS);
            }
            newStatus = parseTargetStatus(statusNode.textValue());
        }

        // 3. Khóa bản ghi danh mục để cập nhật nguyên tử
        Category category = categoryRepository.findByIdForUpdate(categoryId)
                .orElseThrow(() -> new BusinessException(ErrorCode.CATEGORY_NOT_FOUND));

        boolean nameChanged = newName != null && !Objects.equals(category.getName(), newName);
        boolean statusChanged = newStatus != null && category.getStatus() != newStatus;

        // Nếu dữ liệu gửi lên trùng hệt dữ liệu hiện có, trả 200 ngay và giữ nguyên updatedAt
        if (!nameChanged && !statusChanged) {
            return toResponse(category);
        }

        // 4. Kiểm tra trùng tên với các danh mục KHÁC (cho phép sửa hoa/thường trên chính danh mục này)
        if (nameChanged
                && categoryRepository.existsByNameIgnoreCaseAndIdNot(newName, categoryId)) {
            throw new BusinessException(ErrorCode.CATEGORY_DUPLICATE_NAME);
        }

        // 5. Áp thay đổi đồng thời cho cả tên và trạng thái trong cùng transaction
        if (nameChanged) {
            category.rename(newName);
        }
        if (statusChanged) {
            category.changeStatus(newStatus);
        }

        try {
            categoryRepository.saveAndFlush(category);
        } catch (DataIntegrityViolationException ex) {
            if (isDuplicateNameViolation(ex)) {
                throw new BusinessException(ErrorCode.CATEGORY_DUPLICATE_NAME);
            }
            throw ex;
        }

        // Nạp lại updatedAt mới do MySQL ON UPDATE CURRENT_TIMESTAMP(3) cập nhật
        entityManager.refresh(category);
        return toResponse(category);
    }

    // =========================================================================
    // Helper methods
    // =========================================================================

    private void requireActiveAdmin(Long adminId) {
        User admin = userRepository.findById(adminId)
                .orElseThrow(() -> new BusinessException(ErrorCode.FORBIDDEN));
        if (admin.getRole() != User.Role.ADMIN
                || admin.getStatus() != User.Status.ACTIVE) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
    }

    private static void validatePatchBody(JsonNode patch) {
        if (patch == null || !patch.isObject()) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        }
        if (patch.isEmpty()) {
            throw new BusinessException(ErrorCode.CATEGORY_PATCH_EMPTY);
        }
        for (String field : patch.propertyNames()) {
            if (!ALLOWED_PATCH_FIELDS.contains(field)) {
                throw new BusinessException(ErrorCode.VALIDATION_ERROR);
            }
        }
    }

    /**
     * Chuẩn hóa tên danh mục: chuẩn Unicode NFC, cắt khoảng trắng Unicode đầu/cuối
     * và gom nhiều khoảng trắng liên tiếp thành một dấu cách.
     */
    private static String normalizeAndValidateName(String raw) {
        String normalized = Normalizer.normalize(raw, Normalizer.Form.NFC)
                .strip()
                .replaceAll("\\s+", " ");

        if (normalized.isEmpty() || normalized.length() > MAX_NAME_LENGTH) {
            throw new BusinessException(ErrorCode.CATEGORY_INVALID_NAME);
        }
        return normalized;
    }

    private static CategoryStatus parseStatusFilter(String raw) {
        if (raw == null || raw.isBlank() || raw.strip().equalsIgnoreCase("ALL")) {
            return null;
        }
        try {
            return CategoryStatus.valueOf(raw.strip().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new BusinessException(ErrorCode.INVALID_CATEGORY_STATUS_FILTER);
        }
    }

    private static CategoryStatus parseTargetStatus(String raw) {
        String value = raw.strip();
        if ("ACTIVE".equals(value)) {
            return CategoryStatus.ACTIVE;
        }
        if ("INACTIVE".equals(value)) {
            return CategoryStatus.INACTIVE;
        }
        throw new BusinessException(ErrorCode.CATEGORY_INVALID_STATUS);
    }

    private static String buildKeywordPattern(String rawKeyword) {
        if (rawKeyword == null) {
            return null;
        }
        String trimmed = Normalizer.normalize(rawKeyword, Normalizer.Form.NFC).strip();
        if (trimmed.isEmpty()) {
            return null;
        }
        if (trimmed.length() > MAX_NAME_LENGTH) {
            throw new BusinessException(ErrorCode.INVALID_FILTER);
        }
        // Escape các ký tự đặc biệt của toán tử LIKE trước khi ghép wildcard
        String escaped = trimmed.toLowerCase(Locale.ROOT)
                .replace("!", "!!")
                .replace("%", "!%")
                .replace("_", "!_");
        return "%" + escaped + "%";
    }

    private static Long parseCategoryId(String raw) {
        if (raw == null || !raw.matches("[0-9]+")) {
            throw new BusinessException(ErrorCode.INVALID_CATEGORY_ID);
        }
        try {
            long id = Long.parseLong(raw);
            if (id > 0) {
                return id;
            }
        } catch (NumberFormatException ignored) {
        }
        throw new BusinessException(ErrorCode.INVALID_CATEGORY_ID);
    }

    private static boolean isDuplicateNameViolation(DataIntegrityViolationException ex) {
        Throwable cause = ex;
        while (cause != null) {
            if (cause instanceof SQLException sql
                    && sql.getErrorCode() == 1062
                    && sql.getMessage() != null
                    && sql.getMessage().contains("uq_categories_name")) {
                return true;
            }
            cause = cause.getCause();
        }
        return false;
    }

    private static AdminCategoryResponse toResponse(Category category) {
        return new AdminCategoryResponse(
                category.getId(),
                category.getName(),
                category.getStatus(),
                utc(category.getCreatedAt()),
                utc(category.getUpdatedAt())
        );
    }

    private static OffsetDateTime utc(LocalDateTime value) {
        return value == null ? null : value.atOffset(ZoneOffset.UTC);
    }
}
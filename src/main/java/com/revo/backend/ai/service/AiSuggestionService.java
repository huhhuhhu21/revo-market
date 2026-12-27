package com.revo.backend.ai.service;

import com.revo.backend.ai.dto.ListingSuggestionRequest;
import com.revo.backend.ai.dto.ListingSuggestionResponse;
import com.revo.backend.auth.entity.User;
import com.revo.backend.auth.repository.UserRepository;
import com.revo.backend.category.entity.CategoryStatus;
import com.revo.backend.category.entity.Category;
import com.revo.backend.category.repository.CategoryRepository;
import com.revo.backend.common.exception.BusinessException;
import com.revo.backend.common.exception.ErrorCode;
import com.revo.backend.common.validation.ContactLeakFilter;
import com.revo.backend.listing.entity.ConditionGrade;
import com.revo.backend.listing.entity.ItemCondition;
import com.revo.backend.listing.entity.ListingImage;
import com.revo.backend.listing.entity.ListingStatus;
import com.revo.backend.listing.entity.ProductListing;
import com.revo.backend.listing.entity.WarrantyType;
import com.revo.backend.listing.repository.ListingImageRepository;
import com.revo.backend.listing.repository.ListingRepository;
import com.revo.backend.media.service.MediaService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

@Service
public class AiSuggestionService {

    private static final long MAX_LISTED_PRICE = 100_000_000_000L;
    private static final int MAX_TITLE_LENGTH = 100;
    private static final int MAX_BRAND_LENGTH = 80;
    private static final int MAX_ACCESSORIES_LENGTH = 500;
    private static final int MAX_KNOWN_DEFECTS_LENGTH = 500;

    private final UserRepository userRepository;
    private final CategoryRepository categoryRepository;
    private final ListingRepository listingRepository;
    private final ListingImageRepository imageRepository;
    private final MediaService mediaService;
    private final DeepSeekSuggestionClient aiClient;
    private final ContactLeakFilter contactLeakFilter;
    private static final Logger log =
            LoggerFactory.getLogger(AiSuggestionService.class);

    public AiSuggestionService(
            UserRepository userRepository,
            CategoryRepository categoryRepository,
            ListingRepository listingRepository,
            ListingImageRepository imageRepository,
            MediaService mediaService,
            DeepSeekSuggestionClient aiClient
    ) {
        this(
                userRepository,
                categoryRepository,
                listingRepository,
                imageRepository,
                mediaService,
                aiClient,
                new ContactLeakFilter()
        );
    }

    @Autowired
    public AiSuggestionService(
            UserRepository userRepository,
            CategoryRepository categoryRepository,
            ListingRepository listingRepository,
            ListingImageRepository imageRepository,
            MediaService mediaService,
            DeepSeekSuggestionClient aiClient,
            ContactLeakFilter contactLeakFilter
    ) {
        this.userRepository = userRepository;
        this.categoryRepository = categoryRepository;
        this.listingRepository = listingRepository;
        this.imageRepository = imageRepository;
        this.mediaService = mediaService;
        this.aiClient = aiClient;
        this.contactLeakFilter = contactLeakFilter;
    }

    public ListingSuggestionResponse suggest(
            Long userId,
            ListingSuggestionRequest request
    ) {
        // 1. Kiểm tra người dùng.
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHORIZED));

        if (user.getRole() != User.Role.USER) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }

        if (!user.isEmailVerified()
                || user.getStatus() == User.Status.PENDING_VERIFICATION) {
            throw new BusinessException(ErrorCode.ACCOUNT_NOT_VERIFIED);
        }

        if (user.getStatus() != User.Status.ACTIVE) {
            throw new BusinessException(ErrorCode.ACCOUNT_RESTRICTED);
        }

        if (!user.hasVerifiedPhone()) {
            throw new BusinessException(ErrorCode.CONTACT_PHONE_REQUIRED);
        }

        // 2. Chuẩn hóa mô tả.
        String description = request.descriptionInput() == null
                ? ""
                : request.descriptionInput().trim();

        if (description.length() > 2000) {
            throw new BusinessException(ErrorCode.INVALID_AI_INPUT);
        }

        // LinkedHashSet giữ thứ tự ảnh và chống trùng.
        Set<String> objectKeys = new LinkedHashSet<>();

        // 3. Nếu đang sửa bài, lấy ảnh cũ của đúng chủ bài.
        if (request.listingId() != null) {
            ProductListing listing = listingRepository
                    .findById(request.listingId())
                    .orElseThrow(() -> new BusinessException(ErrorCode.LISTING_NOT_FOUND));

            if (listing.isDeleted()
                    || !listing.getSeller().getId().equals(userId)) {
                throw new BusinessException(ErrorCode.LISTING_NOT_FOUND);
            }

            if (listing.isAdminHidden()) {
                throw new BusinessException(ErrorCode.LISTING_ADMIN_HIDDEN);
            }

            boolean editable =
                    listing.getStatus() == ListingStatus.AVAILABLE
                            || (listing.getStatus() == ListingStatus.HIDDEN
                            && ("SELLER".equals(listing.getHiddenReasonType())
                            || "RETURNED".equals(listing.getHiddenReasonType())));

            if (!editable) {
                throw new BusinessException(ErrorCode.LISTING_NOT_EDITABLE);
            }

            if (listingRepository.countPendingRequests(listing.getId()) > 0
                    || listingRepository.countActiveOrders(listing.getId()) > 0) {
                throw new BusinessException(ErrorCode.LISTING_LOCKED);
            }

            for (ListingImage image :
                    imageRepository.findByListing_IdOrderBySortOrderAsc(listing.getId())) {
                objectKeys.add(image.getImageUrl());
            }
        }

        // 4. Kiểm tra ảnh mới upload từ B06.
        List<String> tokens = request.imageUploadTokens() == null
                ? List.of()
                : request.imageUploadTokens();

        if (tokens.size() > 8) {
            throw new BusinessException(ErrorCode.INVALID_AI_INPUT);
        }

        Set<String> uniqueTokens = new HashSet<>();

        for (String token : tokens) {
            if (token == null
                    || token.isBlank()
                    || !uniqueTokens.add(token)) {
                throw new BusinessException(ErrorCode.INVALID_AI_INPUT);
            }

            MediaService.ListingTicket ticket =
                    mediaService.validateListingTicket(token, userId);

            if (!objectKeys.add(ticket.sourceKey())) {
                throw new BusinessException(ErrorCode.INVALID_AI_INPUT);
            }
        }

        // 5. Có mô tả hoặc ảnh, tối đa 8 ảnh.
        if (objectKeys.size() > 8
                || (description.isBlank() && objectKeys.isEmpty())) {
            throw new BusinessException(ErrorCode.INVALID_AI_INPUT);
        }

        // 6. Chỉ đưa danh mục ACTIVE cho AI.
        List<Category> categories =
                categoryRepository.findByStatusOrderByNameAsc(CategoryStatus.ACTIVE);

        if (categories.isEmpty()) {
            throw new BusinessException(ErrorCode.AI_UNAVAILABLE);
        }

        Map<Long, Category> allowedCategories = new HashMap<>();
        StringBuilder categoryCatalog = new StringBuilder();

        for (Category category : categories) {
            allowedCategories.put(category.getId(), category);

            categoryCatalog
                    .append(category.getId())
                    .append(" - ")
                    .append(category.getName()
                            .replace('\n', ' ')
                            .replace('\r', ' '))
                    .append('\n');
        }

        // 7. Fail-fast trước khi tải ảnh từ R2 nếu chưa cấu hình DeepSeek API key.
        aiClient.ensureConfigured();

        // Đọc ảnh từ R2 private (không gửi video lên AI).
        List<MediaService.AiImage> aiImages = new ArrayList<>();
        for (String objectKey : objectKeys) {
            aiImages.add(mediaService.readImageForAi(objectKey));
        }
        log.info(
                "B13 calling DeepSeek: imageCount={}, categoryCount={}",
                aiImages.size(),
                categories.size()
        );

        // 8. Gọi AI. Không ghi MySQL.
        DeepSeekSuggestionClient.RawSuggestion raw =
                aiClient.suggest(description, aiImages, categoryCatalog.toString());

        // 9. Hậu kiểm toàn bộ 12 trường để đảm bảo tương thích tuyệt đối với luật ListingService.create.
        return postProcessSuggestion(raw, allowedCategories);
    }

    private ListingSuggestionResponse postProcessSuggestion(
            DeepSeekSuggestionClient.RawSuggestion raw,
            Map<Long, Category> allowedCategories
    ) {
        List<String> warnings = new ArrayList<>();

        // 9.1. title (bắt buộc không rỗng, cắt <= 100 ký tự, cảnh báo nếu dính ContactLeakFilter).
        if (raw == null || raw.title() == null) {
            throw new BusinessException(ErrorCode.AI_UNAVAILABLE);
        }

        String title = normalizeSpaces(raw.title());
        if (title == null) {
            throw new BusinessException(ErrorCode.AI_UNAVAILABLE);
        }

        if (title.length() > MAX_TITLE_LENGTH) {
            title = truncateSurrogateSafe(title, MAX_TITLE_LENGTH);
            if (title.isEmpty()) {
                throw new BusinessException(ErrorCode.AI_UNAVAILABLE);
            }
            warnings.add("Tiêu đề gợi ý đã được rút gọn.");
        }

        if (hasContactLeak(title)) {
            warnings.add("Tiêu đề gợi ý có thể chứa thông tin liên hệ hoặc địa chỉ chi tiết, vui lòng chỉnh sửa trước khi đăng.");
        }

        // 9.2. categoryId (chỉ chấp nhận danh mục ACTIVE).
        ListingSuggestionResponse.SuggestedCategory suggestedCategory = null;
        if (raw.categoryId() != null) {
            Category category = allowedCategories.get(raw.categoryId());
            if (category != null) {
                suggestedCategory = new ListingSuggestionResponse.SuggestedCategory(
                        category.getId(),
                        category.getName()
                );
            } else {
                warnings.add("AI không chọn được danh mục hợp lệ.");
            }
        } else if (raw.invalidCategoryId()) {
            warnings.add("AI không chọn được danh mục hợp lệ.");
        } else {
            warnings.add("AI chưa xác định được danh mục phù hợp.");
        }

        // 9.3. listedPrice (1 <= price <= 100_000_000_000L).
        Long listedPrice = raw.listedPrice();
        boolean invalidListedPrice = raw.invalidListedPrice();
        if (listedPrice != null && (listedPrice < 1L || listedPrice > MAX_LISTED_PRICE)) {
            listedPrice = null;
            invalidListedPrice = true;
        }
        if (invalidListedPrice) {
            warnings.add("AI trả về giá niêm yết không hợp lệ nên đã được bỏ qua.");
        }

        // 9.4. itemCondition & conditionGrade (đồng bộ quy tắc tương thích của B07).
        ItemCondition itemCondition = null;
        if (raw.invalidItemCondition()) {
            warnings.add("AI trả về tình trạng sản phẩm không hợp lệ nên đã được bỏ qua.");
        } else {
            String condStr = normalizeSpaces(raw.itemCondition());
            if (condStr != null) {
                try {
                    itemCondition = ItemCondition.valueOf(condStr.toUpperCase(Locale.ROOT));
                } catch (IllegalArgumentException ex) {
                    warnings.add("AI trả về tình trạng sản phẩm không hợp lệ nên đã được bỏ qua.");
                }
            }
        }

        ConditionGrade conditionGrade = null;
        if (raw.invalidConditionGrade()) {
            warnings.add("AI trả về mức độ mới/cũ không hợp lệ nên đã được bỏ qua.");
        } else {
            String gradeStr = normalizeSpaces(raw.conditionGrade());
            if (gradeStr != null) {
                try {
                    conditionGrade = ConditionGrade.valueOf(gradeStr.toUpperCase(Locale.ROOT));
                } catch (IllegalArgumentException ex) {
                    warnings.add("AI trả về mức độ mới/cũ không hợp lệ nên đã được bỏ qua.");
                }
            }
        }

        if (itemCondition == null) {
            if (conditionGrade != null) {
                conditionGrade = null;
                warnings.add("Mức độ mới/cũ đã được bỏ qua do chưa xác định được tình trạng sản phẩm.");
            }
        } else if (itemCondition == ItemCondition.NEW
                && conditionGrade != null
                && conditionGrade != ConditionGrade.UNOPENED) {
            conditionGrade = null;
            warnings.add("Mức độ mới/cũ không khớp với tình trạng NEW nên đã được bỏ qua.");
        } else if (itemCondition == ItemCondition.USED
                && conditionGrade == ConditionGrade.UNOPENED) {
            conditionGrade = null;
            warnings.add("Mức độ mới/cũ không khớp với tình trạng USED nên đã được bỏ qua.");
        }

        // 9.5. brand (<= 80 ký tự, lọc ContactLeakFilter).
        String brand = sanitizeOptionalTextField(
                raw.brand(),
                raw.invalidBrand(),
                MAX_BRAND_LENGTH,
                "Thương hiệu",
                warnings
        );

        // 9.6. warrantyType & warrantyUntil (cấm đi kèm NONE/null, cấm ngày quá khứ theo UTC).
        WarrantyType warrantyType = null;
        if (raw.invalidWarrantyType()) {
            warnings.add("AI trả về loại bảo hành không hợp lệ nên đã được bỏ qua.");
        } else {
            String warrantyStr = normalizeSpaces(raw.warrantyType());
            if (warrantyStr != null) {
                try {
                    warrantyType = WarrantyType.valueOf(warrantyStr.toUpperCase(Locale.ROOT));
                } catch (IllegalArgumentException ex) {
                    warnings.add("AI trả về loại bảo hành không hợp lệ nên đã được bỏ qua.");
                }
            }
        }

        LocalDate warrantyUntil = null;
        String rawWarrantyUntil = normalizeSpaces(raw.warrantyUntil());
        if (warrantyType == null || warrantyType == WarrantyType.NONE) {
            if (raw.invalidWarrantyUntil() || rawWarrantyUntil != null) {
                warnings.add("Ngày hết hạn bảo hành đã được bỏ qua do không khớp với loại bảo hành.");
            }
        } else if (raw.invalidWarrantyUntil()) {
            warnings.add("AI trả về ngày hết hạn bảo hành không hợp lệ nên đã được bỏ qua.");
        } else if (rawWarrantyUntil != null) {
            try {
                LocalDate parsedDate = LocalDate.parse(rawWarrantyUntil);
                if (parsedDate.isBefore(LocalDate.now(ZoneOffset.UTC))) {
                    warnings.add("Ngày hết hạn bảo hành gợi ý đã qua nên đã được bỏ qua.");
                } else {
                    warrantyUntil = parsedDate;
                }
            } catch (DateTimeParseException ex) {
                warnings.add("AI trả về ngày hết hạn bảo hành sai định dạng nên đã được bỏ qua.");
            }
        }

        // 9.7. includedAccessories (<= 500 ký tự, lọc ContactLeakFilter).
        String includedAccessories = sanitizeOptionalTextField(
                raw.includedAccessories(),
                raw.invalidIncludedAccessories(),
                MAX_ACCESSORIES_LENGTH,
                "Phụ kiện đi kèm",
                warnings
        );

        // 9.8. hasDefects & knownDefects (đồng bộ ràng buộc hasDefects <-> knownDefects của B07).
        Boolean hasDefects = raw.hasDefects();
        if (raw.invalidHasDefects()) {
            hasDefects = null;
            warnings.add("AI trả về trạng thái lỗi sản phẩm không hợp lệ nên đã được bỏ qua.");
        }

        String knownDefects = sanitizeOptionalTextField(
                raw.knownDefects(),
                raw.invalidKnownDefects(),
                MAX_KNOWN_DEFECTS_LENGTH,
                "Mô tả lỗi",
                warnings
        );

        if (Boolean.TRUE.equals(hasDefects)) {
            if (knownDefects == null) {
                hasDefects = null;
                warnings.add("AI đánh dấu sản phẩm có lỗi nhưng thiếu mô tả lỗi hợp lệ nên đã được bỏ qua.");
            }
        } else {
            knownDefects = null;
        }

        // 9.9. allowNegotiation (true / false / null).
        Boolean allowNegotiation = raw.allowNegotiation();
        if (raw.invalidAllowNegotiation()) {
            allowNegotiation = null;
            warnings.add("AI trả về tùy chọn thương lượng giá không hợp lệ nên đã được bỏ qua.");
        }

        return new ListingSuggestionResponse(
                title,
                suggestedCategory,
                listedPrice,
                itemCondition,
                conditionGrade,
                brand,
                warrantyType,
                warrantyUntil,
                includedAccessories,
                hasDefects,
                knownDefects,
                allowNegotiation,
                warnings
        );
    }

    private String sanitizeOptionalTextField(
            String rawValue,
            boolean invalidType,
            int maxLength,
            String fieldLabel,
            List<String> warnings
    ) {
        if (invalidType) {
            warnings.add("AI trả về " + fieldLabel.toLowerCase(Locale.ROOT) + " không hợp lệ nên đã được bỏ qua.");
            return null;
        }
        String normalized = normalizeSpaces(rawValue);
        if (normalized == null) {
            return null;
        }
        if (normalized.length() > maxLength) {
            normalized = truncateSurrogateSafe(normalized, maxLength);
            if (normalized.isEmpty()) {
                return null;
            }
            warnings.add(fieldLabel + " gợi ý đã được rút gọn.");
        }
        if (hasContactLeak(normalized)) {
            warnings.add(fieldLabel + " gợi ý bị lọc bỏ vì chứa thông tin liên hệ hoặc địa chỉ chi tiết.");
            return null;
        }
        return normalized;
    }

    private boolean hasContactLeak(String value) {
        try {
            contactLeakFilter.validate(value);
            return false;
        } catch (BusinessException ex) {
            return ex.getErrorCode() == ErrorCode.CONTACT_INFO_NOT_ALLOWED;
        }
    }

    private static String normalizeSpaces(String raw) {
        if (raw == null) {
            return null;
        }
        String cleaned = raw
                .replaceAll("\\p{Cntrl}+", " ")
                .replaceAll("\\s+", " ")
                .trim();
        return cleaned.isEmpty() ? null : cleaned;
    }

    private static String truncateSurrogateSafe(String text, int maxLength) {
        int cut = Math.min(maxLength, text.length());
        if (cut > 0 && Character.isHighSurrogate(text.charAt(cut - 1))) {
            cut--;
        }
        return text.substring(0, cut).trim();
    }
}

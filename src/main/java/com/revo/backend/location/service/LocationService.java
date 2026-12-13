package com.revo.backend.location.service;

import com.revo.backend.common.exception.BusinessException;
import com.revo.backend.common.exception.ErrorCode;
import com.revo.backend.location.dto.ServiceWardListResponse;
import com.revo.backend.location.entity.ServiceWard;
import com.revo.backend.location.repository.ServiceWardRepository;
import java.text.Normalizer;
import java.util.List;
import java.util.Locale;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Dịch vụ tra cứu và chuẩn hóa địa giới hành chính TP.HCM (102 phường/xã).
 */
@Service
public class LocationService {

    public static final String DEFAULT_PROVINCE = "Thành phố Hồ Chí Minh";
    private static final int MAX_KEYWORD_LENGTH = 100;

    private final ServiceWardRepository serviceWardRepository;

    public LocationService(ServiceWardRepository serviceWardRepository) {
        this.serviceWardRepository = serviceWardRepository;
    }

    /**
     * Xác thực cặp (province, ward) thuộc danh sách phường/xã đang active.
     * Trả về entity chuẩn để các service ghi lưu đúng tên chuẩn hóa trong DB.
     */
    @Transactional(readOnly = true)
    public ServiceWard requireActiveWard(String rawProvince, String rawWard) {
        String province = normalizeLocationName(rawProvince);
        String ward = normalizeLocationName(rawWard);

        if (province == null || province.isEmpty() || ward == null || ward.isEmpty()) {
            throw new BusinessException(ErrorCode.LOCATION_NOT_SUPPORTED);
        }

        return serviceWardRepository.findActiveByProvinceAndName(province, ward)
                .orElseThrow(() -> new BusinessException(ErrorCode.LOCATION_NOT_SUPPORTED));
    }

    /**
     * Tra cứu địa giới để tính phí giao hàng, không lọc is_active để bài đăng cũ
     * vẫn tính được phí ngay cả khi phường/xã đó bị tắt phục vụ sau này.
     */
    @Transactional(readOnly = true)
    public ServiceWard resolveWardForShipping(String rawProvince, String rawWard) {
        String province = normalizeLocationName(rawProvince);
        String ward = normalizeLocationName(rawWard);

        if (province == null || province.isEmpty() || ward == null || ward.isEmpty()) {
            throw new BusinessException(ErrorCode.LOCATION_NOT_SUPPORTED);
        }

        return serviceWardRepository.findByProvinceAndName(province, ward)
                .orElseThrow(() -> new BusinessException(ErrorCode.LOCATION_NOT_SUPPORTED));
    }

    /**
     * L01: Liệt kê phường/xã đang hoạt động theo bộ lọc vùng và từ khóa tên.
     */
    @Transactional(readOnly = true)
    public ServiceWardListResponse listActiveWards(String rawZone, String rawKeyword) {
        ServiceWard.ShippingZone zone = parseZoneFilter(rawZone);
        String keywordPattern = buildKeywordPattern(rawKeyword);

        List<ServiceWardListResponse.WardItem> items = serviceWardRepository
                .findActiveWards(zone, keywordPattern)
                .stream()
                .map(ward -> new ServiceWardListResponse.WardItem(
                        ward.getId(),
                        ward.getCode(),
                        ward.getName(),
                        ward.getUnitType(),
                        ward.getZone()
                ))
                .toList();

        return new ServiceWardListResponse(DEFAULT_PROVINCE, items.size(), items);
    }

    /**
     * Chuẩn hóa Unicode NFC, cắt khoảng trắng đầu/cuối và gom nhiều khoảng trắng liên tiếp thành 1 dấu cách.
     */
    public static String normalizeLocationName(String raw) {
        if (raw == null) {
            return null;
        }
        return Normalizer.normalize(raw, Normalizer.Form.NFC)
                .strip()
                .replaceAll("\\s+", " ");
    }

    private static ServiceWard.ShippingZone parseZoneFilter(String rawZone) {
        if (rawZone == null || rawZone.isBlank()) {
            return null;
        }
        try {
            return ServiceWard.ShippingZone.valueOf(
                    rawZone.strip().toUpperCase(Locale.ROOT)
            );
        } catch (IllegalArgumentException ex) {
            throw new BusinessException(ErrorCode.INVALID_FILTER);
        }
    }

    private static String buildKeywordPattern(String rawKeyword) {
        if (rawKeyword == null) {
            return null;
        }
        String normalized = normalizeLocationName(rawKeyword);
        if (normalized.isEmpty()) {
            return null;
        }
        if (normalized.length() > MAX_KEYWORD_LENGTH) {
            throw new BusinessException(ErrorCode.INVALID_FILTER);
        }
        // Escape ký tự đặc biệt của LIKE bằng '!' để tránh wildcard injection.
        String escaped = normalized.toLowerCase(Locale.ROOT)
                .replace("!", "!!")
                .replace("%", "!%")
                .replace("_", "!_");
        return "%" + escaped + "%";
    }
}

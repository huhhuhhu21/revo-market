package com.revo.backend.location.dto;

import com.revo.backend.location.entity.ServiceWard;
import java.util.List;

/**
 * L01: Phản hồi danh sách phường/xã TP.HCM đang phục vụ.
 */
public record ServiceWardListResponse(
        String province,
        int totalWards,
        List<WardItem> items
) {
    public record WardItem(
            Long id,
            String code,
            String name,
            ServiceWard.UnitType unitType,
            ServiceWard.ShippingZone zone
    ) {}
}

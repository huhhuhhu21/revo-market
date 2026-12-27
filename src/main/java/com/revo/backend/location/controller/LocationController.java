package com.revo.backend.location.controller;

import com.revo.backend.location.dto.ServiceWardListResponse;
import com.revo.backend.location.dto.ShippingFeeQuoteResponse;
import com.revo.backend.location.service.LocationService;
import com.revo.backend.location.service.ShippingFeeService;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * API công khai tra cứu địa giới hành chính TP.HCM (L01) và tính phí giao hàng (L02).
 */
@RestController
@RequestMapping("/api/v1/locations")
public class LocationController {

    private final LocationService locationService;
    private final ShippingFeeService shippingFeeService;

    public LocationController(
            LocationService locationService,
            ShippingFeeService shippingFeeService
    ) {
        this.locationService = locationService;
        this.shippingFeeService = shippingFeeService;
    }

    /**
     * L01: Danh sách phường/xã đang phục vụ, hỗ trợ lọc theo zone (INNER/OUTER) và từ khóa q.
     */
    @GetMapping("/wards")
    public ServiceWardListResponse listWards(
            @RequestParam(required = false) String zone,
            @RequestParam(required = false) String q
    ) {
        return locationService.listActiveWards(zone, q);
    }

    /**
     * L02: Ước tính phí giao hàng theo (listingId + deliveryWard) hoặc (fromWard + toWard).
     */
    @GetMapping("/shipping-fee")
    public ShippingFeeQuoteResponse quoteShippingFee(
            @RequestParam(required = false) String listingId,
            @RequestParam(required = false) String fromWard,
            @RequestParam(required = false) String toWard,
            @RequestParam(required = false) String deliveryWard,
            @AuthenticationPrincipal Jwt jwt
    ) {
        Long viewerId = jwt == null ? null : Long.parseLong(jwt.getSubject());
        return shippingFeeService.quote(listingId, fromWard, toWard, deliveryWard, viewerId);
    }
}

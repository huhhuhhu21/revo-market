package com.revo.backend.listing.controller;

import com.revo.backend.listing.dto.AdminHideListingRequest;
import com.revo.backend.listing.dto.AdminHideListingResponse;
import com.revo.backend.listing.dto.AdminListingDetailResponse;
import com.revo.backend.listing.dto.AdminListingPageResponse;
import com.revo.backend.listing.dto.AdminUnhideListingRequest;
import com.revo.backend.listing.dto.AdminUnhideListingResponse;
import com.revo.backend.listing.service.AdminListingModerationService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin/listings")
public class AdminListingModerationController {

    private final AdminListingModerationService service;

    public AdminListingModerationController(
            AdminListingModerationService service
    ) {
        this.service = service;
    }

    /**
     * E09: Danh sách bài đăng phục vụ kiểm duyệt.
     */
    @GetMapping
    public AdminListingPageResponse getListings(
            @RequestParam(required = false) String sellerId,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String adminHidden,
            @RequestParam(defaultValue = "false") String includeDeleted,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @AuthenticationPrincipal Jwt jwt
    ) {
        Long adminId = Long.parseLong(jwt.getSubject());
        return service.getAdminListings(
                adminId,
                sellerId,
                status,
                adminHidden,
                includeDeleted,
                page,
                size
        );
    }

    /**
     * E10: Chi tiết bài đăng kèm lịch sử kiểm duyệt (xem được cả bài ẩn/đã xóa).
     */
    @GetMapping("/{listingId}")
    public AdminListingDetailResponse getDetail(
            @PathVariable String listingId,
            @AuthenticationPrincipal Jwt jwt
    ) {
        Long adminId = Long.parseLong(jwt.getSubject());
        return service.getAdminListingDetail(adminId, listingId);
    }

    /**
     * E11: ADMIN ẩn bài vì vi phạm.
     */
    @PostMapping("/{listingId}/hide")
    public ResponseEntity<AdminHideListingResponse> hide(
            @PathVariable String listingId,
            @RequestBody(required = false) AdminHideListingRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        Long adminId = Long.parseLong(jwt.getSubject());
        return ResponseEntity.ok(
                service.hide(adminId, listingId, request)
        );
    }

    /**
     * E12: ADMIN bỏ ẩn bài vi phạm (không làm thay đổi trạng thái nghiệp vụ của bài).
     */
    @PostMapping("/{listingId}/unhide")
    public ResponseEntity<AdminUnhideListingResponse> unhide(
            @PathVariable String listingId,
            @RequestBody(required = false) AdminUnhideListingRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        Long adminId = Long.parseLong(jwt.getSubject());
        return ResponseEntity.ok(
                service.unhide(adminId, listingId, request)
        );
    }
}
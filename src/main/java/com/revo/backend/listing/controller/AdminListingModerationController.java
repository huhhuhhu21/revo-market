
package com.revo.backend.listing.controller;

import com.revo.backend.listing.dto.AdminHideListingRequest;
import com.revo.backend.listing.dto.AdminHideListingResponse;
import com.revo.backend.listing.service.AdminListingModerationService;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/admin/listings")
public class AdminListingModerationController {

    private final AdminListingModerationService service;

    public AdminListingModerationController(
            AdminListingModerationService service
    ) {
        this.service = service;
    }

    @PostMapping("/{listingId}/hide")
    public ResponseEntity<AdminHideListingResponse> hide(
            @PathVariable String listingId,
            @RequestBody AdminHideListingRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        Long adminId = Long.parseLong(jwt.getSubject());

        return ResponseEntity.ok(
                service.hide(adminId, listingId, request)
        );
    }
}

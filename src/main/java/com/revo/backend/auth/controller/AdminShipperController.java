package com.revo.backend.auth.controller;

import com.revo.backend.auth.dto.AdminUserPageResponse;
import com.revo.backend.auth.dto.CreateShipperRequest;
import com.revo.backend.auth.dto.UpdateShipperStatusRequest;
import com.revo.backend.auth.service.AdminShipperService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/admin/users/shippers")
public class AdminShipperController {

    private final AdminShipperService adminShipperService;

    public AdminShipperController(AdminShipperService adminShipperService) {
        this.adminShipperService = adminShipperService;
    }

    @PostMapping
    public ResponseEntity<AdminUserPageResponse.AdminUserItem> createShipper(
            @Valid @RequestBody CreateShipperRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        Long adminId = Long.parseLong(jwt.getSubject());
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(adminShipperService.createShipper(adminId, request));
    }

    @PatchMapping("/{userId}/status")
    public ResponseEntity<AdminUserPageResponse.AdminUserItem> updateShipperStatus(
            @PathVariable String userId,
            @Valid @RequestBody UpdateShipperStatusRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        Long adminId = Long.parseLong(jwt.getSubject());
        return ResponseEntity.ok(
                adminShipperService.updateShipperStatus(adminId, userId, request)
        );
    }
}

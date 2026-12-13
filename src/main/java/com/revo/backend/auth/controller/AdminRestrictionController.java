
package com.revo.backend.auth.controller;

import com.revo.backend.auth.dto.CreateRestrictionRequest;
import com.revo.backend.auth.dto.ReleaseRestrictionRequest;
import com.revo.backend.auth.dto.RestrictionResponse;
import com.revo.backend.auth.service.AdminRestrictionService;
import jakarta.validation.Valid;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/admin")
public class AdminRestrictionController {

    private final AdminRestrictionService service;

    public AdminRestrictionController(
            AdminRestrictionService service
    ) {
        this.service = service;
    }

    // E07 — ADMIN hạn chế USER.
    @PostMapping("/users/{userId}/restrictions")
    public ResponseEntity<RestrictionResponse> restrict(
            @PathVariable String userId,
            @Valid @RequestBody CreateRestrictionRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        Long adminId = Long.parseLong(
                jwt.getSubject()
        );

        RestrictionResponse response = service.restrict(
                adminId,
                userId,
                request
        );

        return ResponseEntity
                .status(HttpStatus.CREATED)
                .body(response);
    }

    // E08 — ADMIN gỡ hạn chế.
    @PostMapping("/restrictions/{restrictionId}/release")
    public ResponseEntity<RestrictionResponse> release(
            @PathVariable String restrictionId,
            @RequestBody ReleaseRestrictionRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        Long adminId = Long.parseLong(
                jwt.getSubject()
        );

        RestrictionResponse response = service.release(
                adminId,
                restrictionId,
                request
        );

        return ResponseEntity.ok(response);
    }
}

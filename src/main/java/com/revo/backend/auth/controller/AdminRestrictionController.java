
package com.revo.backend.auth.controller;

import com.revo.backend.auth.dto.CreateRestrictionRequest;
import com.revo.backend.auth.dto.RestrictionResponse;
import com.revo.backend.auth.service.AdminRestrictionService;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/admin/users")
public class AdminRestrictionController {

    private final AdminRestrictionService service;

    public AdminRestrictionController(
            AdminRestrictionService service
    ) {
        this.service = service;
    }

    @PostMapping("/{userId}/restrictions")
    public ResponseEntity<RestrictionResponse> restrict(
            @PathVariable String userId,
            @RequestBody CreateRestrictionRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        Long adminId = Long.parseLong(jwt.getSubject());

        RestrictionResponse response = service.restrict(
                adminId,
                userId,
                request
        );

        return ResponseEntity
                .status(HttpStatus.CREATED)
                .body(response);
    }
}

package com.revo.backend.order.controller;

import com.revo.backend.order.dto.AdminSettleCodRequest;
import com.revo.backend.order.dto.AdminSettleCodResponse;
import com.revo.backend.order.service.AdminCodSettlementService;

import jakarta.validation.Valid;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin/orders")
public class AdminCodSettlementController {

    private final AdminCodSettlementService service;

    public AdminCodSettlementController(AdminCodSettlementService service) {
        this.service = service;
    }

    @PostMapping("/{orderId}/settle-cod")
    public ResponseEntity<AdminSettleCodResponse> settleCod(
            @PathVariable String orderId,
            @Valid @RequestBody(required = false) AdminSettleCodRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        Long adminId = Long.parseLong(jwt.getSubject());
        return ResponseEntity.ok(service.settleCod(adminId, orderId, request));
    }
}

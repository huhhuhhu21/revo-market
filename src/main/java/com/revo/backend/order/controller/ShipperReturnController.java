package com.revo.backend.order.controller;

import com.revo.backend.order.dto.AdminReturnHandoverFailedRequest;
import com.revo.backend.order.dto.AdminReturnHandoverRequest;
import com.revo.backend.order.dto.AdminReturnReceiptRequest;
import com.revo.backend.order.dto.AdminReturnReceiptResponse;
import com.revo.backend.order.dto.ReturnRequestResponse;
import com.revo.backend.order.dto.ShipperReturnPageResponse;
import com.revo.backend.order.service.ReturnRequestService;
import com.revo.backend.order.service.ShipperReturnListService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/shipper/returns")
public class ShipperReturnController {

    private final ShipperReturnListService returnListService;
    private final ReturnRequestService returnRequestService;

    public ShipperReturnController(
            ShipperReturnListService returnListService,
            ReturnRequestService returnRequestService
    ) {
        this.returnListService = returnListService;
        this.returnRequestService = returnRequestService;
    }

    @GetMapping
    public ResponseEntity<ShipperReturnPageResponse> listReturns(
            @RequestParam(defaultValue = "AVAILABLE") String scope,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String orderId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @AuthenticationPrincipal Jwt jwt
    ) {
        Long shipperId = Long.parseLong(jwt.getSubject());
        return ResponseEntity.ok(
                returnListService.getReturns(shipperId, scope, status, orderId, page, size)
        );
    }

    @PostMapping("/{returnId}/handover")
    public ResponseEntity<ReturnRequestResponse> handover(
            @PathVariable String returnId,
            @Valid @RequestBody AdminReturnHandoverRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        Long shipperId = Long.parseLong(jwt.getSubject());
        return ResponseEntity.ok(
                returnRequestService.recordReturnHandover(shipperId, returnId, request)
        );
    }

    @PostMapping("/{returnId}/handover-failed")
    public ResponseEntity<ReturnRequestResponse> handoverFailed(
            @PathVariable String returnId,
            @Valid @RequestBody AdminReturnHandoverFailedRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        Long shipperId = Long.parseLong(jwt.getSubject());
        return ResponseEntity.ok(
                returnRequestService.recordReturnHandoverFailed(shipperId, returnId, request)
        );
    }

    @PostMapping("/{returnId}/receipt")
    public ResponseEntity<AdminReturnReceiptResponse> receipt(
            @PathVariable String returnId,
            @Valid @RequestBody AdminReturnReceiptRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        Long shipperId = Long.parseLong(jwt.getSubject());
        return ResponseEntity.ok(
                returnRequestService.recordReturnReceipt(shipperId, returnId, request)
        );
    }
}

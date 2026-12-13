package com.revo.backend.purchase.controller;

import com.revo.backend.purchase.dto.CreatePurchaseRequestRequest;
import com.revo.backend.purchase.dto.PurchaseRequestResponse;
import com.revo.backend.purchase.entity.PurchaseRequestStatus;
import com.revo.backend.purchase.service.PurchaseRequestService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.net.URI;
import com.revo.backend.purchase.dto.SentPurchaseRequestPage;
import com.revo.backend.purchase.dto.ReceivedPurchaseRequestPage;
import com.revo.backend.purchase.dto.AcceptPurchaseRequestResponse;
import com.revo.backend.common.exception.BusinessException;
import com.revo.backend.common.exception.ErrorCode;

import java.net.URI;
import java.util.Map;
@RestController
@RequestMapping("/api/v1/purchase-requests")
public class PurchaseRequestController {

    private final PurchaseRequestService service;

    public PurchaseRequestController(PurchaseRequestService service) {
        this.service = service;
    }

    @PostMapping
    public ResponseEntity<PurchaseRequestResponse> create(
            @Valid @RequestBody CreatePurchaseRequestRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        Long buyerId = Long.parseLong(jwt.getSubject());
        PurchaseRequestResponse result = service.create(buyerId, request);
        return ResponseEntity
                .created(URI.create("/api/v1/purchase-requests/" + result.id()))
                .body(result);
    }

    @GetMapping("/sent")
    public SentPurchaseRequestPage getSentRequests(
            @RequestParam(defaultValue = "ALL") String status,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @AuthenticationPrincipal Jwt jwt
    ) {
        Long buyerId = Long.parseLong(jwt.getSubject());

        return service.getSentRequests(buyerId, status, page, size);
    }

    @GetMapping("/received")
    public ReceivedPurchaseRequestPage getReceivedRequests(
            @RequestParam(defaultValue = "ALL") String status,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @AuthenticationPrincipal Jwt jwt
    ) {
        Long sellerId = Long.parseLong(jwt.getSubject());

        return service.getReceivedRequests(sellerId, status, page, size);
    }

    @GetMapping("/{requestId}")
    public PurchaseRequestResponse getDetail(
            @PathVariable String requestId,
            @AuthenticationPrincipal Jwt jwt
    ) {
        Long currentUserId = Long.parseLong(jwt.getSubject());

        return service.getDetail(
                currentUserId,
                requestId
        );
    }

    @PostMapping("/{requestId}/accept")
    public ResponseEntity<AcceptPurchaseRequestResponse> accept(
            @PathVariable String requestId,
            @RequestBody(required = false) Map<String, Object> body,
            @AuthenticationPrincipal Jwt jwt
    ) {
        // Không cho phép Flutter tự gửi giá, sellerId,
        // buyerId hoặc địa chỉ mới.
        if (body != null && !body.isEmpty()) {
            throw new BusinessException(
                    ErrorCode.INVALID_REQUEST_BODY
            );
        }

        Long sellerId = Long.parseLong(jwt.getSubject());

        PurchaseRequestService.AcceptResult result =
                service.accept(sellerId, requestId);

        if (result.created()) {
            return ResponseEntity
                    .created(
                            URI.create(
                                    "/api/v1/orders/"
                                            + result.body().order().id()
                            )
                    )
                    .body(result.body());
        }

        // Retry: trả cùng đơn, HTTP 200.
        return ResponseEntity.ok(result.body());
    }

    @PostMapping("/{requestId}/reject")
    public ResponseEntity<PurchaseRequestResponse> reject(
            @PathVariable String requestId,
            @RequestBody(required = false) Map<String, Object> body,
            @AuthenticationPrincipal Jwt jwt
    ) {
        // C06 không nhận lý do hay dữ liệu bổ sung.
        if (body != null && !body.isEmpty()) {
            throw new BusinessException(
                    ErrorCode.INVALID_REQUEST_BODY
            );
        }

        Long sellerId = Long.parseLong(jwt.getSubject());

        PurchaseRequestResponse result = service.reject(
                sellerId,
                requestId
        );

        return ResponseEntity.ok(result);
    }


    @PostMapping("/{requestId}/withdraw")
    public ResponseEntity<PurchaseRequestResponse> withdraw(
            @PathVariable String requestId,
            @RequestBody(required = false) Map<String, Object> body,
            @AuthenticationPrincipal Jwt jwt
    ) {
        // C07 không chấp nhận dữ liệu bổ sung.
        if (body != null && !body.isEmpty()) {
            throw new BusinessException(
                    ErrorCode.INVALID_REQUEST_BODY
            );
        }

        Long buyerId = Long.parseLong(jwt.getSubject());

        PurchaseRequestResponse result = service.withdraw(
                buyerId,
                requestId
        );

        // Service đã commit trạng thái EXPIRED.
        if (result.status() == PurchaseRequestStatus.EXPIRED) {
            throw new BusinessException(
                    ErrorCode.PURCHASE_REQUEST_EXPIRED
            );
        }

        return ResponseEntity.ok(result);
    }

}

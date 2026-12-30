package com.revo.backend.order.controller;

import com.revo.backend.order.dto.CreateOrderRequest;
import com.revo.backend.order.dto.OrderDetailResponse;
import com.revo.backend.order.dto.OrderPageResponse;
import com.revo.backend.order.service.OrderService;
import jakarta.validation.Valid;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import com.revo.backend.common.exception.BusinessException;
import com.revo.backend.common.exception.ErrorCode;
import com.revo.backend.order.service.OrderService.CancelResult;
import org.springframework.http.HttpStatus;
import tools.jackson.databind.JsonNode;

@RestController
@RequestMapping("/api/v1/orders")
public class OrderController {

    private final OrderService orderService;

    public OrderController(OrderService orderService) {
        this.orderService = orderService;
    }

    @PostMapping
    public ResponseEntity<OrderDetailResponse> createOrder(
            @Valid @RequestBody CreateOrderRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        Long currentUserId = Long.parseLong(jwt.getSubject());
        OrderDetailResponse created = orderService.createOrder(currentUserId, request);
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @GetMapping
    public ResponseEntity<OrderPageResponse> getOrders(
            @RequestParam(defaultValue = "ALL") String role,
            @RequestParam(defaultValue = "ALL") String status,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @AuthenticationPrincipal Jwt jwt
    ) {
        Long currentUserId = Long.parseLong(
                jwt.getSubject()
        );

        OrderPageResponse result =
                orderService.getOrders(
                        currentUserId,
                        role,
                        status,
                        page,
                        size
                );

        return ResponseEntity.ok(result);
    }

    @GetMapping("/{orderId}")
    public ResponseEntity<OrderDetailResponse> getOrderDetail(
            @PathVariable String orderId,
            @AuthenticationPrincipal Jwt jwt
    ) {
        Long currentUserId = Long.parseLong(
                jwt.getSubject()
        );

        OrderDetailResponse result =
                orderService.getOrderDetail(
                        currentUserId,
                        orderId
                );

        return ResponseEntity.ok(result);
    }


    // C11 - Không nhận body, hoặc chấp nhận object JSON rỗng {}.
    @PostMapping("/{orderId}/confirm-completion")
    public ResponseEntity<OrderDetailResponse> confirmCompletion(
            @PathVariable String orderId,
            @RequestBody(required = false) JsonNode body,
            @AuthenticationPrincipal Jwt jwt
    ) {
        if (body != null && (!body.isObject() || body.size() != 0)) {
            throw new BusinessException(
                    ErrorCode.INVALID_REQUEST_BODY
            );
        }
        Long currentUserId = Long.parseLong(jwt.getSubject());
        return ResponseEntity.ok(
                orderService.confirmCompletion(currentUserId, orderId)
        );
    }

    @PostMapping("/{orderId}/cancel")
    public ResponseEntity<?> cancelOrder(
            @PathVariable String orderId,
            @RequestBody JsonNode body,
            @AuthenticationPrincipal Jwt jwt
    ) {
        // Chỉ chấp nhận JSON object có duy nhất trường reason.
        if (body == null
                || !body.isObject()
                || body.size() != 1
                || !body.has("reason")
                || !body.get("reason").isTextual()) {
            throw new BusinessException(
                    ErrorCode.VALIDATION_ERROR
            );
        }

        Long currentUserId = Long.parseLong(
                jwt.getSubject()
        );

        CancelResult result = orderService.cancelOrder(
                currentUserId,
                orderId,
                body.get("reason").asText()
        );

        if (result.pending() != null) {
            return ResponseEntity
                    .status(HttpStatus.ACCEPTED)
                    .body(result.pending());
        }

        return ResponseEntity.ok(result.detail());
    }

}
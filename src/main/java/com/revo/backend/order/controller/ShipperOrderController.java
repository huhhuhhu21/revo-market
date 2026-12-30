package com.revo.backend.order.controller;

import com.revo.backend.order.dto.AdminDeliveryFailedRequest;
import com.revo.backend.order.dto.AdminDeliveryRequest;
import com.revo.backend.order.dto.AdminDeliveryResponse;
import com.revo.backend.order.dto.AdminPickupFailedRequest;
import com.revo.backend.order.dto.AdminPickupRequest;
import com.revo.backend.order.dto.AdminPickupResponse;
import com.revo.backend.order.dto.AdminReturnShippingRequest;
import com.revo.backend.order.dto.AdminReturnShippingResponse;
import com.revo.backend.order.dto.ShipperOrderPageResponse;
import com.revo.backend.order.service.ShipperDeliveryService;
import com.revo.backend.order.service.ShipperOrderService;
import com.revo.backend.order.service.ShipperPickupService;
import com.revo.backend.order.service.ShipperReturnShippingService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/shipper/orders")
public class ShipperOrderController {

    private final ShipperOrderService orderService;
    private final ShipperPickupService pickupService;
    private final ShipperDeliveryService deliveryService;
    private final ShipperReturnShippingService returnShippingService;

    public ShipperOrderController(
            ShipperOrderService orderService,
            ShipperPickupService pickupService,
            ShipperDeliveryService deliveryService,
            ShipperReturnShippingService returnShippingService
    ) {
        this.orderService = orderService;
        this.pickupService = pickupService;
        this.deliveryService = deliveryService;
        this.returnShippingService = returnShippingService;
    }

    @GetMapping
    public ResponseEntity<ShipperOrderPageResponse> listOrders(
            @RequestParam(defaultValue = "AVAILABLE") String scope,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String orderId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @AuthenticationPrincipal Jwt jwt
    ) {
        Long shipperId = Long.parseLong(jwt.getSubject());
        return ResponseEntity.ok(
                orderService.getShipperOrders(shipperId, scope, status, orderId, page, size)
        );
    }

    @PostMapping("/{orderId}/pickup")
    public ResponseEntity<AdminPickupResponse> pickup(
            @PathVariable String orderId,
            @Valid @RequestBody AdminPickupRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        Long shipperId = Long.parseLong(jwt.getSubject());
        return ResponseEntity.ok(pickupService.pickupOrder(shipperId, orderId, request));
    }

    @PostMapping("/{orderId}/pickup-failed")
    public ResponseEntity<AdminPickupResponse> markPickupFailed(
            @PathVariable String orderId,
            @Valid @RequestBody AdminPickupFailedRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        Long shipperId = Long.parseLong(jwt.getSubject());
        return ResponseEntity.ok(pickupService.markPickupFailed(shipperId, orderId, request));
    }

    @PostMapping("/{orderId}/deliver")
    public ResponseEntity<AdminDeliveryResponse> deliver(
            @PathVariable String orderId,
            @Valid @RequestBody AdminDeliveryRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        Long shipperId = Long.parseLong(jwt.getSubject());
        return ResponseEntity.ok(deliveryService.deliver(shipperId, orderId, request));
    }

    @PostMapping("/{orderId}/delivery-failed")
    public ResponseEntity<AdminDeliveryResponse> markDeliveryFailed(
            @PathVariable String orderId,
            @Valid @RequestBody AdminDeliveryFailedRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        Long shipperId = Long.parseLong(jwt.getSubject());
        return ResponseEntity.ok(deliveryService.markDeliveryFailed(shipperId, orderId, request));
    }

    @PostMapping("/{orderId}/return-shipping/complete")
    public ResponseEntity<AdminReturnShippingResponse> completeReturnShipping(
            @PathVariable String orderId,
            @Valid @RequestBody AdminReturnShippingRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        Long shipperId = Long.parseLong(jwt.getSubject());
        return ResponseEntity.ok(returnShippingService.complete(shipperId, orderId, request));
    }
}

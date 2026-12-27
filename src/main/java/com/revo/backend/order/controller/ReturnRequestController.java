
package com.revo.backend.order.controller;

import com.revo.backend.order.dto.CreateReturnRequest;
import com.revo.backend.order.dto.ReturnRequestLookupResponse;
import com.revo.backend.order.dto.ReturnRequestResponse;
import com.revo.backend.order.dto.SellerReturnResponseRequest;
import com.revo.backend.order.service.ReturnRequestService;
import com.revo.backend.order.service.ReturnRequestService.CreateResult;

import jakarta.validation.Valid;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
@RestController
@RequestMapping("/api/v1/orders")
public class ReturnRequestController {

    private final ReturnRequestService returnRequestService;

    public ReturnRequestController(
            ReturnRequestService returnRequestService
    ) {
        this.returnRequestService = returnRequestService;
    }

    @PostMapping("/{orderId}/returns")
    public ResponseEntity<ReturnRequestResponse> create(
            @PathVariable String orderId,
            @Valid @RequestBody CreateReturnRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        Long currentUserId =
                Long.parseLong(jwt.getSubject());

        CreateResult result = returnRequestService.create(
                currentUserId,
                orderId,
                request
        );

        return ResponseEntity
                .status(
                        result.created()
                                ? HttpStatus.CREATED
                                : HttpStatus.OK
                )
                .body(result.response());
    }


    @GetMapping("/{orderId}/returns")
    public ResponseEntity<ReturnRequestLookupResponse> getReturn(
            @PathVariable String orderId,
            @AuthenticationPrincipal Jwt jwt
    ) {
        Long currentUserId =
                Long.parseLong(jwt.getSubject());

        ReturnRequestLookupResponse result =
                returnRequestService.getForOrder(
                        currentUserId,
                        orderId
                );

        return ResponseEntity.ok(result);
    }

    /**
     * D01b - Người bán phản hồi yêu cầu trả hàng (AGREE hoặc DISPUTE).
     */
    @PostMapping("/{orderId}/returns/seller-response")
    public ResponseEntity<ReturnRequestResponse> respondBySeller(
            @PathVariable String orderId,
            @Valid @RequestBody SellerReturnResponseRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        Long currentUserId = Long.parseLong(jwt.getSubject());
        ReturnRequestResponse response = returnRequestService.respondBySeller(
                currentUserId,
                orderId,
                request
        );
        return ResponseEntity.ok(response);
    }

}

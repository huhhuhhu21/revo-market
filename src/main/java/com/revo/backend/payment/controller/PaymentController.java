package com.revo.backend.payment.controller;

import com.revo.backend.payment.dto.CreatePaymentResponse;
import com.revo.backend.payment.service.VnpayService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/v1")
public class PaymentController {
    private final VnpayService vnpayService;

    public PaymentController(VnpayService vnpayService) {
        this.vnpayService = vnpayService;
    }

    @PostMapping("/orders/{orderId}/payments/create")
    public ResponseEntity<CreatePaymentResponse> createPayment(
            @PathVariable Long orderId,
            HttpServletRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        Long userId = Long.parseLong(jwt.getSubject());
        String ip = request.getHeader("X-Forwarded-For");
        if (ip == null || ip.isBlank()) {
            ip = request.getRemoteAddr();
        } else {
            ip = ip.split(",")[0].trim();
        }
        return ResponseEntity.ok(
                vnpayService.createPaymentUrl(userId, orderId, ip)
        );
    }

    @GetMapping("/payments/vnpay-ipn")
    public ResponseEntity vnpayIpn(
            @RequestParam Map<String, String> params
    ) {
        return ResponseEntity.ok(vnpayService.handleVnpayCallback(params));
    }

    @GetMapping("/payments/vnpay-return")
    public ResponseEntity vnpayReturn(
            @RequestParam Map<String, String> params
    ) {
        Map<String, String> result = vnpayService.handleVnpayCallback(params);
        return ResponseEntity.ok(Map.of(
                "rspCode", result.getOrDefault("RspCode", "99"),
                "message", result.getOrDefault("Message", "Unknown"),
                "txnRef", params.getOrDefault("vnp_TxnRef", ""),
                "responseCode", params.getOrDefault("vnp_ResponseCode", "")
        ));
    }
}
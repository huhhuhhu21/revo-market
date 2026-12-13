package com.revo.backend.payment.controller;

import com.revo.backend.payment.dto.CreatePaymentResponse;
import com.revo.backend.payment.service.VnpayService;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.Map;

@RestController
@RequestMapping("/api/v1")
public class PaymentController {
    private static final Logger log = LoggerFactory.getLogger(PaymentController.class);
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
        if ("0:0:0:0:0:0:0:1".equals(ip) || "::1".equals(ip)) {
            ip = "127.0.0.1";
        }
        return ResponseEntity.ok(
                vnpayService.createPaymentUrl(userId, orderId, ip)
        );
    }

    @GetMapping("/payments/vnpay-ipn")
    public ResponseEntity<Map<String, String>> vnpayIpn(
            @RequestParam Map<String, String> params
    ) {
        try {
            return ResponseEntity.ok(vnpayService.handleVnpayCallback(params));
        } catch (Exception ex) {
            // Bắt lỗi khóa DB hoặc lỗi bất ngờ để luôn trả chuẩn VNPay RspCode=99 cho cổng retry
            log.error("VNPay IPN failed for txnRef={}", params.get("vnp_TxnRef"), ex);
            return ResponseEntity.ok(Map.of(
                    "RspCode", "99",
                    "Message", "Unknown error"
            ));
        }
    }

    @GetMapping("/payments/vnpay-return")
    public ResponseEntity<Map<String, Object>> vnpayReturn(
            @RequestParam Map<String, String> params
    ) {
        VnpayService.VnpayCallbackResult result = vnpayService.handleVnpayReturn(params);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("rspCode", result.rspCode() == null ? "99" : result.rspCode());
        body.put("message", result.message() == null ? "Unknown" : result.message());
        body.put("txnRef", params.getOrDefault("vnp_TxnRef", ""));
        body.put("responseCode", params.getOrDefault("vnp_ResponseCode", ""));
        body.put("paymentStatus", result.paymentStatus());
        body.put("orderStatus", result.orderStatus());
        return ResponseEntity.ok(body);
    }
}
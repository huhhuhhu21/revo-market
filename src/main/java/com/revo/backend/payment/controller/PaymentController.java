package com.revo.backend.payment.controller;

import com.revo.backend.payment.dto.CreatePaymentResponse;
import com.revo.backend.payment.service.VnpayService;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.util.HtmlUtils;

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
        String requestOrigin = buildRequestOrigin(request);
        return ResponseEntity.ok(
                vnpayService.createPaymentUrl(userId, orderId, ip, requestOrigin)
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
    public ResponseEntity<?> vnpayReturn(
            @RequestParam Map<String, String> params,
            @RequestHeader(value = "Accept", required = false) String acceptHeader
    ) {
        VnpayService.VnpayCallbackResult result = vnpayService.handleVnpayReturn(params);
        String rspCode = result.rspCode() == null ? "99" : result.rspCode();
        String message = result.message() == null ? "Unknown" : result.message();
        String txnRef = params.getOrDefault("vnp_TxnRef", "");
        String responseCode = params.getOrDefault("vnp_ResponseCode", "");

        if (acceptHeader != null && acceptHeader.contains(MediaType.TEXT_HTML_VALUE)) {
            String html = buildReturnHtml(rspCode, responseCode, txnRef, result.paymentStatus(), result.orderStatus());
            return ResponseEntity.ok()
                    .contentType(MediaType.parseMediaType("text/html;charset=UTF-8"))
                    .body(html);
        }

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("rspCode", rspCode);
        body.put("message", message);
        body.put("txnRef", txnRef);
        body.put("responseCode", responseCode);
        body.put("paymentStatus", result.paymentStatus());
        body.put("orderStatus", result.orderStatus());
        return ResponseEntity.ok(body);
    }

    private static String buildRequestOrigin(HttpServletRequest request) {
        String forwardedProto = request.getHeader("X-Forwarded-Proto");
        String scheme = (forwardedProto != null && !forwardedProto.isBlank())
                ? forwardedProto.split(",")[0].trim()
                : request.getScheme();

        String forwardedHost = request.getHeader("X-Forwarded-Host");
        if (forwardedHost != null && !forwardedHost.isBlank()) {
            return scheme + "://" + forwardedHost.split(",")[0].trim();
        }

        String hostHeader = request.getHeader("Host");
        if (hostHeader != null && !hostHeader.isBlank()) {
            return scheme + "://" + hostHeader.trim();
        }

        String serverName = request.getServerName();
        int port = request.getServerPort();
        boolean defaultPort = ("http".equalsIgnoreCase(scheme) && port == 80)
                || ("https".equalsIgnoreCase(scheme) && port == 443);
        return scheme + "://" + serverName + (defaultPort ? "" : ":" + port);
    }

    private static String buildReturnHtml(
            String rspCode,
            String responseCode,
            String txnRef,
            String paymentStatus,
            String orderStatus
    ) {
        boolean isSuccess = "00".equals(responseCode)
                && ("SUCCESS".equals(paymentStatus) || "00".equals(rspCode));
        boolean isRefundRequired = "REFUND_REQUIRED".equals(paymentStatus);

        String title;
        String desc;
        String accent;
        String icon;
        if (isSuccess) {
            title = "Thanh toán VNPay thành công";
            desc = "Đơn hàng của bạn đã được xác nhận thanh toán. Hãy quay lại ứng dụng Revo để theo dõi trạng thái đơn hàng.";
            accent = "#16A34A";
            icon = "&#10003;";
        } else if (isRefundRequired) {
            title = "Giao dịch cần đối soát hoàn tiền";
            desc = "Thanh toán đã hoàn tất sau khi đơn hàng hết hạn/hủy. Hệ thống đã ghi nhận để hỗ trợ đối soát hoàn tiền. Hãy quay lại ứng dụng Revo để xem chi tiết.";
            accent = "#D97706";
            icon = "!";
        } else {
            title = "Thanh toán chưa hoàn tất";
            desc = "Giao dịch VNPay đã bị hủy hoặc không thành công (mã: " + HtmlUtils.htmlEscape(responseCode) + "). Hãy quay lại ứng dụng Revo để thử lại.";
            accent = "#DC2626";
            icon = "&#10005;";
        }

        String safeTxnRef = HtmlUtils.htmlEscape(txnRef);
        String safeStatus = HtmlUtils.htmlEscape(orderStatus == null ? "—" : orderStatus);

        return """
                <!DOCTYPE html>
                <html lang="vi">
                <head>
                  <meta charset="UTF-8" />
                  <meta name="viewport" content="width=device-width, initial-scale=1.0" />
                  <title>%s - Revo</title>
                  <style>
                    body { font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif; background: #F8FAFC; color: #0F172A; margin: 0; padding: 24px; display: flex; min-height: 100vh; align-items: center; justify-content: center; box-sizing: border-box; }
                    .card { background: #FFFFFF; border-radius: 16px; padding: 28px 22px; max-width: 420px; width: 100%%; box-shadow: 0 8px 30px rgba(15, 23, 42, 0.08); text-align: center; }
                    .icon { width: 64px; height: 64px; border-radius: 50%%; background: %s; color: #FFF; font-size: 32px; font-weight: 700; display: flex; align-items: center; justify-content: center; margin: 0 auto 16px; }
                    h1 { font-size: 20px; margin: 0 0 10px; }
                    p { font-size: 14px; line-height: 1.55; color: #475569; margin: 0 0 18px; }
                    .meta { background: #F1F5F9; border-radius: 10px; padding: 12px 14px; text-align: left; font-size: 13px; color: #334155; }
                    .meta div { margin: 4px 0; word-break: break-all; }
                    .hint { margin-top: 16px; font-size: 13px; font-weight: 600; color: #0F172A; }
                  </style>
                </head>
                <body>
                  <div class="card">
                    <div class="icon">%s</div>
                    <h1>%s</h1>
                    <p>%s</p>
                    <div class="meta">
                      <div><b>Mã giao dịch:</b> %s</div>
                      <div><b>Trạng thái đơn:</b> %s</div>
                    </div>
                    <div class="hint">Bạn có thể đóng tab này và quay lại ứng dụng Revo.</div>
                  </div>
                </body>
                </html>
                """.formatted(title, accent, icon, title, desc, safeTxnRef, safeStatus);
    }
}
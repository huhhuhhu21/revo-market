package com.revo.backend.auth.service;

import com.revo.backend.common.exception.BusinessException;
import com.revo.backend.common.exception.ErrorCode;
import com.revo.backend.common.util.ContactMaskingUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Gửi SMS OTP thật thông qua ứng dụng SMS Gateway for Android (sms-gate.app),
 * sử dụng trực tiếp SIM trên điện thoại Android (chế độ Cloud hoặc Local Server).
 */
@Service
@ConditionalOnProperty(name = "app.sms.provider", havingValue = "android-gateway")
public class AndroidGatewaySmsOtpSender implements SmsOtpSender {

    private static final Logger log = LoggerFactory.getLogger(AndroidGatewaySmsOtpSender.class);

    private final HttpClient httpClient;
    private final JsonMapper jsonMapper;
    private final URI endpoint;
    private final String authorizationHeader;
    private final Integer simNumber;
    private final Duration readTimeout;

    @Autowired
    public AndroidGatewaySmsOtpSender(
            JsonMapper jsonMapper,
            @Value("${app.sms.android-gateway.url}") String url,
            @Value("${app.sms.android-gateway.username}") String username,
            @Value("${app.sms.android-gateway.password}") String password,
            @Value("${app.sms.android-gateway.sim-number:}") String simNumberRaw,
            @Value("${app.sms.connect-timeout-ms:5000}") long connectTimeoutMs,
            @Value("${app.sms.read-timeout-ms:10000}") long readTimeoutMs
    ) {
        this(
                HttpClient.newBuilder()
                        .connectTimeout(Duration.ofMillis(Math.max(1000L, connectTimeoutMs)))
                        .build(),
                jsonMapper,
                url,
                username,
                password,
                simNumberRaw,
                readTimeoutMs
        );
    }

    AndroidGatewaySmsOtpSender(
            HttpClient httpClient,
            JsonMapper jsonMapper,
            String url,
            String username,
            String password,
            String simNumberRaw,
            long readTimeoutMs
    ) {
        if (url == null || url.isBlank()) {
            throw new IllegalArgumentException("app.sms.android-gateway.url must not be blank");
        }
        if (username == null || username.isBlank()) {
            throw new IllegalArgumentException("app.sms.android-gateway.username must not be blank");
        }
        if (password == null || password.isBlank()) {
            throw new IllegalArgumentException("app.sms.android-gateway.password must not be blank");
        }
        URI parsedUri = URI.create(url.trim());
        String scheme = parsedUri.getScheme();
        if (scheme == null || (!scheme.equalsIgnoreCase("http") && !scheme.equalsIgnoreCase("https"))) {
            throw new IllegalArgumentException("app.sms.android-gateway.url must use http or https");
        }

        Integer parsedSim = null;
        if (simNumberRaw != null && !simNumberRaw.isBlank()) {
            try {
                int value = Integer.parseInt(simNumberRaw.trim());
                if (value <= 0) {
                    throw new IllegalArgumentException("app.sms.android-gateway.sim-number must be positive");
                }
                parsedSim = value;
            } catch (NumberFormatException ex) {
                throw new IllegalArgumentException("app.sms.android-gateway.sim-number must be an integer", ex);
            }
        }

        String credentials = username.trim() + ":" + password.trim();
        this.httpClient = httpClient;
        this.jsonMapper = jsonMapper;
        this.endpoint = parsedUri;
        this.authorizationHeader = "Basic "
                + Base64.getEncoder().encodeToString(credentials.getBytes(StandardCharsets.UTF_8));
        this.simNumber = parsedSim;
        this.readTimeout = Duration.ofMillis(Math.max(1000L, readTimeoutMs));
    }

    @Override
    public void sendPhoneVerification(String phone, String otp) {
        String e164Phone = PhoneFormatUtils.toE164Vietnam(phone);
        String maskedPhone = ContactMaskingUtils.maskPhone(e164Phone);

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("phoneNumbers", List.of(e164Phone));
        payload.put("textMessage", Map.of("text", PhoneFormatUtils.buildOtpMessage(otp)));
        if (simNumber != null) {
            payload.put("simNumber", simNumber);
        }

        try {
            String requestBody = jsonMapper.writeValueAsString(payload);
            HttpRequest request = HttpRequest.newBuilder(endpoint)
                    .timeout(readTimeout)
                    .header("Authorization", authorizationHeader)
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(requestBody, StandardCharsets.UTF_8))
                    .build();

            HttpResponse<String> response = httpClient.send(
                    request,
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8)
            );

            int status = response.statusCode();
            if (status < 200 || status >= 300) {
                // Không ghi log mã OTP thô hoặc thông tin xác thực.
                log.error("Android SMS Gateway delivery failed for recipient={} httpStatus={}", maskedPhone, status);
                throw new BusinessException(ErrorCode.OTP_DELIVERY_UNAVAILABLE);
            }
        } catch (BusinessException ex) {
            throw ex;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            log.error("Android SMS Gateway delivery interrupted for recipient={}", maskedPhone, ex);
            throw new BusinessException(ErrorCode.OTP_DELIVERY_UNAVAILABLE);
        } catch (IOException | JacksonException ex) {
            log.error("Android SMS Gateway delivery failed for recipient={}", maskedPhone, ex);
            throw new BusinessException(ErrorCode.OTP_DELIVERY_UNAVAILABLE);
        }
    }
}

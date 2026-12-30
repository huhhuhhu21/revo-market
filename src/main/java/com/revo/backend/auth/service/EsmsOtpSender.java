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
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Gửi SMS OTP thật qua cổng eSMS.vn (SendMultipleMessage_V4_post_json).
 */
@Service
@ConditionalOnProperty(name = "app.sms.provider", havingValue = "esms")
public class EsmsOtpSender implements SmsOtpSender {

    private static final Logger log = LoggerFactory.getLogger(EsmsOtpSender.class);

    private final HttpClient httpClient;
    private final JsonMapper jsonMapper;
    private final URI endpoint;
    private final String apiKey;
    private final String secretKey;
    private final String smsType;
    private final String brandname;
    private final String sandbox;
    private final Duration readTimeout;

    @Autowired
    public EsmsOtpSender(
            JsonMapper jsonMapper,
            @Value("${app.sms.esms.url:https://rest.esms.vn/MainService.svc/json/SendMultipleMessage_V4_post_json/}") String url,
            @Value("${app.sms.esms.api-key}") String apiKey,
            @Value("${app.sms.esms.secret-key}") String secretKey,
            @Value("${app.sms.esms.sms-type:2}") String smsType,
            @Value("${app.sms.esms.brandname:}") String brandname,
            @Value("${app.sms.esms.sandbox:0}") String sandbox,
            @Value("${app.sms.connect-timeout-ms:5000}") long connectTimeoutMs,
            @Value("${app.sms.read-timeout-ms:10000}") long readTimeoutMs
    ) {
        this(
                HttpClient.newBuilder()
                        .connectTimeout(Duration.ofMillis(Math.max(1000L, connectTimeoutMs)))
                        .build(),
                jsonMapper,
                url,
                apiKey,
                secretKey,
                smsType,
                brandname,
                sandbox,
                readTimeoutMs
        );
    }

    EsmsOtpSender(
            HttpClient httpClient,
            JsonMapper jsonMapper,
            String url,
            String apiKey,
            String secretKey,
            String smsType,
            String brandname,
            String sandbox,
            long readTimeoutMs
    ) {
        if (url == null || url.isBlank()) {
            throw new IllegalArgumentException("app.sms.esms.url must not be blank");
        }
        if (apiKey == null || apiKey.isBlank()) {
            throw new IllegalArgumentException("app.sms.esms.api-key must not be blank");
        }
        if (secretKey == null || secretKey.isBlank()) {
            throw new IllegalArgumentException("app.sms.esms.secret-key must not be blank");
        }
        if (smsType == null || smsType.isBlank()) {
            throw new IllegalArgumentException("app.sms.esms.sms-type must not be blank");
        }

        this.httpClient = httpClient;
        this.jsonMapper = jsonMapper;
        this.endpoint = URI.create(url.trim());
        this.apiKey = apiKey.trim();
        this.secretKey = secretKey.trim();
        this.smsType = smsType.trim();
        this.brandname = brandname == null ? "" : brandname.trim();
        this.sandbox = (sandbox == null || sandbox.isBlank()) ? "0" : sandbox.trim();
        this.readTimeout = Duration.ofMillis(Math.max(1000L, readTimeoutMs));
    }

    @Override
    public void sendPhoneVerification(String phone, String otp) {
        String localPhone = PhoneFormatUtils.toLocalVietnam(phone);
        String maskedPhone = ContactMaskingUtils.maskPhone(localPhone);

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("ApiKey", apiKey);
        payload.put("SecretKey", secretKey);
        payload.put("Phone", localPhone);
        payload.put("Content", PhoneFormatUtils.buildOtpMessage(otp));
        payload.put("SmsType", smsType);
        payload.put("IsUnicode", "0");
        payload.put("Sandbox", sandbox);
        payload.put("RequestId", UUID.randomUUID().toString());
        if (!brandname.isEmpty()) {
            payload.put("Brandname", brandname);
        }

        try {
            String requestBody = jsonMapper.writeValueAsString(payload);
            HttpRequest request = HttpRequest.newBuilder(endpoint)
                    .timeout(readTimeout)
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(requestBody, StandardCharsets.UTF_8))
                    .build();

            HttpResponse<String> response = httpClient.send(
                    request,
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8)
            );

            int status = response.statusCode();
            if (status < 200 || status >= 300) {
                log.error("eSMS delivery failed for recipient={} httpStatus={}", maskedPhone, status);
                throw new BusinessException(ErrorCode.OTP_DELIVERY_UNAVAILABLE);
            }

            JsonNode root = jsonMapper.readTree(response.body());
            JsonNode codeNode = root == null ? null : root.get("CodeResult");
            String codeResult = (codeNode == null || codeNode.isNull())
                    ? ""
                    : (codeNode.isTextual() ? codeNode.stringValue() : codeNode.toString());
            if (!"100".equals(codeResult)) {
                log.error("eSMS rejected message for recipient={} codeResult={}", maskedPhone, codeResult);
                throw new BusinessException(ErrorCode.OTP_DELIVERY_UNAVAILABLE);
            }
        } catch (BusinessException ex) {
            throw ex;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            log.error("eSMS delivery interrupted for recipient={}", maskedPhone, ex);
            throw new BusinessException(ErrorCode.OTP_DELIVERY_UNAVAILABLE);
        } catch (IOException | JacksonException ex) {
            log.error("eSMS delivery failed for recipient={}", maskedPhone, ex);
            throw new BusinessException(ErrorCode.OTP_DELIVERY_UNAVAILABLE);
        }
    }
}

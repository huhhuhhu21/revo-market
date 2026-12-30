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
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;

/**
 * Gửi SMS OTP thật qua Twilio Programmable SMS REST API (không cần thêm SDK ngoài).
 */
@Service
@ConditionalOnProperty(name = "app.sms.provider", havingValue = "twilio")
public class TwilioSmsOtpSender implements SmsOtpSender {

    private static final Logger log = LoggerFactory.getLogger(TwilioSmsOtpSender.class);

    private final HttpClient httpClient;
    private final JsonMapper jsonMapper;
    private final URI endpoint;
    private final String authorizationHeader;
    private final String from;
    private final String messagingServiceSid;
    private final Duration readTimeout;

    @Autowired
    public TwilioSmsOtpSender(
            JsonMapper jsonMapper,
            @Value("${app.sms.twilio.base-url:https://api.twilio.com}") String baseUrl,
            @Value("${app.sms.twilio.account-sid}") String accountSid,
            @Value("${app.sms.twilio.auth-token}") String authToken,
            @Value("${app.sms.twilio.from:}") String from,
            @Value("${app.sms.twilio.messaging-service-sid:}") String messagingServiceSid,
            @Value("${app.sms.connect-timeout-ms:5000}") long connectTimeoutMs,
            @Value("${app.sms.read-timeout-ms:10000}") long readTimeoutMs
    ) {
        this(
                HttpClient.newBuilder()
                        .connectTimeout(Duration.ofMillis(Math.max(1000L, connectTimeoutMs)))
                        .build(),
                jsonMapper,
                baseUrl,
                accountSid,
                authToken,
                from,
                messagingServiceSid,
                readTimeoutMs
        );
    }

    TwilioSmsOtpSender(
            HttpClient httpClient,
            JsonMapper jsonMapper,
            String baseUrl,
            String accountSid,
            String authToken,
            String from,
            String messagingServiceSid,
            long readTimeoutMs
    ) {
        if (baseUrl == null || baseUrl.isBlank()) {
            throw new IllegalArgumentException("app.sms.twilio.base-url must not be blank");
        }
        if (accountSid == null || accountSid.isBlank()) {
            throw new IllegalArgumentException("app.sms.twilio.account-sid must not be blank");
        }
        if (authToken == null || authToken.isBlank()) {
            throw new IllegalArgumentException("app.sms.twilio.auth-token must not be blank");
        }
        String trimmedFrom = from == null ? "" : from.trim();
        String trimmedServiceSid = messagingServiceSid == null ? "" : messagingServiceSid.trim();
        if (trimmedFrom.isEmpty() && trimmedServiceSid.isEmpty()) {
            throw new IllegalArgumentException(
                    "Either app.sms.twilio.from or app.sms.twilio.messaging-service-sid must be configured"
            );
        }

        String normalizedBase = baseUrl.trim().replaceAll("/+$", "");
        String sid = accountSid.trim();
        String credentials = sid + ":" + authToken.trim();

        this.httpClient = httpClient;
        this.jsonMapper = jsonMapper;
        this.endpoint = URI.create(normalizedBase + "/2010-04-01/Accounts/" + sid + "/Messages.json");
        this.authorizationHeader = "Basic "
                + Base64.getEncoder().encodeToString(credentials.getBytes(StandardCharsets.UTF_8));
        this.from = trimmedFrom;
        this.messagingServiceSid = trimmedServiceSid;
        this.readTimeout = Duration.ofMillis(Math.max(1000L, readTimeoutMs));
    }

    @Override
    public void sendPhoneVerification(String phone, String otp) {
        String e164Phone = PhoneFormatUtils.toE164Vietnam(phone);
        String maskedPhone = ContactMaskingUtils.maskPhone(e164Phone);

        StringBuilder form = new StringBuilder();
        appendFormField(form, "To", e164Phone);
        if (!messagingServiceSid.isEmpty()) {
            appendFormField(form, "MessagingServiceSid", messagingServiceSid);
        } else {
            appendFormField(form, "From", from);
        }
        appendFormField(form, "Body", PhoneFormatUtils.buildOtpMessage(otp));

        try {
            HttpRequest request = HttpRequest.newBuilder(endpoint)
                    .timeout(readTimeout)
                    .header("Authorization", authorizationHeader)
                    .header("Content-Type", "application/x-www-form-urlencoded")
                    .POST(HttpRequest.BodyPublishers.ofString(form.toString(), StandardCharsets.UTF_8))
                    .build();

            HttpResponse<String> response = httpClient.send(
                    request,
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8)
            );

            int status = response.statusCode();
            if (status < 200 || status >= 300) {
                String twilioCode = extractTwilioErrorCode(response.body());
                log.error(
                        "Twilio SMS delivery failed for recipient={} httpStatus={} twilioCode={}",
                        maskedPhone,
                        status,
                        twilioCode
                );
                throw new BusinessException(ErrorCode.OTP_DELIVERY_UNAVAILABLE);
            }
        } catch (BusinessException ex) {
            throw ex;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            log.error("Twilio SMS delivery interrupted for recipient={}", maskedPhone, ex);
            throw new BusinessException(ErrorCode.OTP_DELIVERY_UNAVAILABLE);
        } catch (IOException ex) {
            log.error("Twilio SMS delivery failed for recipient={}", maskedPhone, ex);
            throw new BusinessException(ErrorCode.OTP_DELIVERY_UNAVAILABLE);
        }
    }

    private String extractTwilioErrorCode(String body) {
        if (body == null || body.isBlank()) {
            return "unknown";
        }
        try {
            JsonNode root = jsonMapper.readTree(body);
            JsonNode codeNode = root == null ? null : root.get("code");
            if (codeNode == null || codeNode.isNull()) {
                return "unknown";
            }
            return codeNode.isTextual() ? codeNode.stringValue() : codeNode.toString();
        } catch (Exception ignored) {
            return "unknown";
        }
    }

    private static void appendFormField(StringBuilder form, String key, String value) {
        if (!form.isEmpty()) {
            form.append('&');
        }
        form.append(URLEncoder.encode(key, StandardCharsets.UTF_8));
        form.append('=');
        form.append(URLEncoder.encode(value, StandardCharsets.UTF_8));
    }
}

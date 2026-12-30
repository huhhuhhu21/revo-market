package com.revo.backend.auth.service;

import com.revo.backend.common.exception.BusinessException;
import com.revo.backend.common.exception.ErrorCode;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.mail.javamail.JavaMailSender;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.concurrent.Flow;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class RealSmsOtpSendersTest {

    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    @Test
    void phoneFormatUtilsConvertsBetweenLocalAndE164Vietnam() {
        assertEquals("+84912345678", PhoneFormatUtils.toE164Vietnam("0912345678"));
        assertEquals("+84912345678", PhoneFormatUtils.toE164Vietnam(" +84912345678 "));
        assertEquals("+84912345678", PhoneFormatUtils.toE164Vietnam("84912345678"));

        assertEquals("0912345678", PhoneFormatUtils.toLocalVietnam("+84912345678"));
        assertEquals("0912345678", PhoneFormatUtils.toLocalVietnam("0912345678"));
        assertEquals("0912345678", PhoneFormatUtils.toLocalVietnam("84912345678"));

        assertThrows(IllegalArgumentException.class, () -> PhoneFormatUtils.toE164Vietnam("  "));
        assertThrows(IllegalArgumentException.class, () -> PhoneFormatUtils.toLocalVietnam(null));
    }

    @Test
    @SuppressWarnings("unchecked")
    void androidGatewaySenderBuildsValidJsonAndBasicAuthAndHandlesErrors() throws Exception {
        assertThrows(IllegalArgumentException.class, () -> new AndroidGatewaySmsOtpSender(
                mock(HttpClient.class), jsonMapper, "", "user", "pass", "", 5000));
        assertThrows(IllegalArgumentException.class, () -> new AndroidGatewaySmsOtpSender(
                mock(HttpClient.class), jsonMapper, "https://api.sms-gate.app/3rdparty/v1/messages", "", "pass", "", 5000));
        assertThrows(IllegalArgumentException.class, () -> new AndroidGatewaySmsOtpSender(
                mock(HttpClient.class), jsonMapper, "https://api.sms-gate.app/3rdparty/v1/messages", "user", "pass", "abc", 5000));

        HttpClient httpClient = mock(HttpClient.class);
        HttpResponse<String> okResp = mock(HttpResponse.class);
        when(okResp.statusCode()).thenReturn(202);
        when(okResp.body()).thenReturn("{\"id\":\"msg-1\",\"state\":\"Pending\"}");
        when(httpClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(okResp);

        AndroidGatewaySmsOtpSender sender = new AndroidGatewaySmsOtpSender(
                httpClient,
                jsonMapper,
                "https://api.sms-gate.app/3rdparty/v1/messages",
                "demoUser",
                "demoPass",
                "2",
                5000
        );

        sender.sendPhoneVerification("0912345678", "654321");

        ArgumentCaptor<HttpRequest> captor = ArgumentCaptor.forClass(HttpRequest.class);
        verify(httpClient).send(captor.capture(), any(HttpResponse.BodyHandler.class));
        HttpRequest req = captor.getValue();

        assertEquals("https://api.sms-gate.app/3rdparty/v1/messages", req.uri().toString());
        String expectedAuth = "Basic " + Base64.getEncoder().encodeToString("demoUser:demoPass".getBytes(StandardCharsets.UTF_8));
        assertEquals(expectedAuth, req.headers().firstValue("Authorization").orElse(""));
        assertEquals("application/json", req.headers().firstValue("Content-Type").orElse(""));

        JsonNode body = jsonMapper.readTree(readRequestBody(req));
        assertEquals("+84912345678", body.get("phoneNumbers").get(0).stringValue());
        assertEquals(
                "Revo: Ma OTP xac minh so dien thoai cua ban la 654321. Ma co hieu luc trong 5 phut.",
                body.get("textMessage").get("text").stringValue()
        );
        assertEquals(2, body.get("simNumber").intValue());

        // Non-2xx -> OTP_DELIVERY_UNAVAILABLE
        when(okResp.statusCode()).thenReturn(401);
        BusinessException ex = assertThrows(
                BusinessException.class,
                () -> sender.sendPhoneVerification("0912345678", "654321")
        );
        assertEquals(ErrorCode.OTP_DELIVERY_UNAVAILABLE, ex.getErrorCode());

        // Network error -> OTP_DELIVERY_UNAVAILABLE
        when(httpClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class)))
                .thenThrow(new IOException("Connection refused"));
        BusinessException ioEx = assertThrows(
                BusinessException.class,
                () -> sender.sendPhoneVerification("0912345678", "654321")
        );
        assertEquals(ErrorCode.OTP_DELIVERY_UNAVAILABLE, ioEx.getErrorCode());
    }

    @Test
    @SuppressWarnings("unchecked")
    void twilioSenderSendsFormUrlEncodedWithE164AndHandlesErrors() throws Exception {
        assertThrows(IllegalArgumentException.class, () -> new TwilioSmsOtpSender(
                mock(HttpClient.class), jsonMapper, "https://api.twilio.com", "AC123", "tok", "", "", 5000));

        HttpClient httpClient = mock(HttpClient.class);
        HttpResponse<String> createdResp = mock(HttpResponse.class);
        when(createdResp.statusCode()).thenReturn(201);
        when(createdResp.body()).thenReturn("{\"sid\":\"SM123\"}");
        when(httpClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(createdResp);

        TwilioSmsOtpSender sender = new TwilioSmsOtpSender(
                httpClient,
                jsonMapper,
                "https://api.twilio.com/",
                "AC123456",
                "secretTok",
                "+15005550006",
                "",
                5000
        );

        sender.sendPhoneVerification("0987654321", "112233");

        ArgumentCaptor<HttpRequest> captor = ArgumentCaptor.forClass(HttpRequest.class);
        verify(httpClient).send(captor.capture(), any(HttpResponse.BodyHandler.class));
        HttpRequest req = captor.getValue();

        assertEquals("https://api.twilio.com/2010-04-01/Accounts/AC123456/Messages.json", req.uri().toString());
        String expectedAuth = "Basic " + Base64.getEncoder().encodeToString("AC123456:secretTok".getBytes(StandardCharsets.UTF_8));
        assertEquals(expectedAuth, req.headers().firstValue("Authorization").orElse(""));
        assertEquals("application/x-www-form-urlencoded", req.headers().firstValue("Content-Type").orElse(""));

        String formBody = readRequestBody(req);
        assertTrue(formBody.contains("To=%2B84987654321"));
        assertTrue(formBody.contains("From=%2B15005550006"));
        assertTrue(formBody.contains("112233"));

        // Non-2xx -> OTP_DELIVERY_UNAVAILABLE
        when(createdResp.statusCode()).thenReturn(400);
        when(createdResp.body()).thenReturn("{\"code\":21608,\"message\":\"Unverified\"}");
        BusinessException ex = assertThrows(
                BusinessException.class,
                () -> sender.sendPhoneVerification("0987654321", "112233")
        );
        assertEquals(ErrorCode.OTP_DELIVERY_UNAVAILABLE, ex.getErrorCode());
    }

    @Test
    @SuppressWarnings("unchecked")
    void esmsSenderChecksCodeResult100AndUsesLocalVietnamPhone() throws Exception {
        assertThrows(IllegalArgumentException.class, () -> new EsmsOtpSender(
                mock(HttpClient.class), jsonMapper, "https://rest.esms.vn/api", "", "sec", "2", "", "0", 5000));

        HttpClient httpClient = mock(HttpClient.class);
        HttpResponse<String> okResp = mock(HttpResponse.class);
        when(okResp.statusCode()).thenReturn(200);
        when(okResp.body()).thenReturn("{\"CodeResult\":\"100\",\"SMSID\":\"abc\"}");
        when(httpClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(okResp);

        EsmsOtpSender sender = new EsmsOtpSender(
                httpClient,
                jsonMapper,
                "https://rest.esms.vn/MainService.svc/json/SendMultipleMessage_V4_post_json/",
                "myApiKey",
                "mySecretKey",
                "2",
                "RevoBrand",
                "0",
                5000
        );

        sender.sendPhoneVerification("+84901234567", "998877");

        ArgumentCaptor<HttpRequest> captor = ArgumentCaptor.forClass(HttpRequest.class);
        verify(httpClient).send(captor.capture(), any(HttpResponse.BodyHandler.class));
        JsonNode body = jsonMapper.readTree(readRequestBody(captor.getValue()));

        assertEquals("myApiKey", body.get("ApiKey").stringValue());
        assertEquals("mySecretKey", body.get("SecretKey").stringValue());
        assertEquals("0901234567", body.get("Phone").stringValue());
        assertEquals("2", body.get("SmsType").stringValue());
        assertEquals("RevoBrand", body.get("Brandname").stringValue());
        assertEquals("0", body.get("Sandbox").stringValue());
        assertTrue(body.get("Content").stringValue().contains("998877"));

        // CodeResult != 100 -> OTP_DELIVERY_UNAVAILABLE
        when(okResp.body()).thenReturn("{\"CodeResult\":\"103\",\"ErrorMessage\":\"Insufficient balance\"}");
        BusinessException ex = assertThrows(
                BusinessException.class,
                () -> sender.sendPhoneVerification("+84901234567", "998877")
        );
        assertEquals(ErrorCode.OTP_DELIVERY_UNAVAILABLE, ex.getErrorCode());
    }

    @Test
    void springConditionalWiringActivatesExactlyOneSmsOtpSenderPerProvider() {
        ApplicationContextRunner baseRunner = new ApplicationContextRunner()
                .withBean(JavaMailSender.class, () -> mock(JavaMailSender.class))
                .withBean(JsonMapper.class, () -> jsonMapper)
                .withUserConfiguration(
                        MailpitSmsOtpSender.class,
                        AndroidGatewaySmsOtpSender.class,
                        TwilioSmsOtpSender.class,
                        EsmsOtpSender.class
                );

        // Default (missing property) -> MailpitSmsOtpSender
        baseRunner.withPropertyValues("app.mail.from=noreply@revo.local")
                .run(ctx -> {
                    assertEquals(1, ctx.getBeansOfType(SmsOtpSender.class).size());
                    assertInstanceOf(MailpitSmsOtpSender.class, ctx.getBean(SmsOtpSender.class));
                });

        // android-gateway -> AndroidGatewaySmsOtpSender
        baseRunner.withPropertyValues(
                        "app.sms.provider=android-gateway",
                        "app.sms.android-gateway.url=https://api.sms-gate.app/3rdparty/v1/messages",
                        "app.sms.android-gateway.username=u",
                        "app.sms.android-gateway.password=p"
                )
                .run(ctx -> {
                    assertEquals(1, ctx.getBeansOfType(SmsOtpSender.class).size());
                    assertInstanceOf(AndroidGatewaySmsOtpSender.class, ctx.getBean(SmsOtpSender.class));
                });

        // twilio -> TwilioSmsOtpSender
        baseRunner.withPropertyValues(
                        "app.sms.provider=twilio",
                        "app.sms.twilio.account-sid=AC123",
                        "app.sms.twilio.auth-token=tok",
                        "app.sms.twilio.from=+15005550006"
                )
                .run(ctx -> {
                    assertEquals(1, ctx.getBeansOfType(SmsOtpSender.class).size());
                    assertInstanceOf(TwilioSmsOtpSender.class, ctx.getBean(SmsOtpSender.class));
                });

        // esms -> EsmsOtpSender
        baseRunner.withPropertyValues(
                        "app.sms.provider=esms",
                        "app.sms.esms.api-key=k",
                        "app.sms.esms.secret-key=s"
                )
                .run(ctx -> {
                    assertEquals(1, ctx.getBeansOfType(SmsOtpSender.class).size());
                    assertInstanceOf(EsmsOtpSender.class, ctx.getBean(SmsOtpSender.class));
                });
    }

    private static String readRequestBody(HttpRequest request) {
        HttpRequest.BodyPublisher publisher = request.bodyPublisher().orElseThrow();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        publisher.subscribe(new Flow.Subscriber<>() {
            @Override
            public void onSubscribe(Flow.Subscription subscription) {
                subscription.request(Long.MAX_VALUE);
            }

            @Override
            public void onNext(ByteBuffer item) {
                byte[] bytes = new byte[item.remaining()];
                item.get(bytes);
                out.writeBytes(bytes);
            }

            @Override
            public void onError(Throwable throwable) {
                throw new RuntimeException(throwable);
            }

            @Override
            public void onComplete() {
            }
        });
        return out.toString(StandardCharsets.UTF_8);
    }
}

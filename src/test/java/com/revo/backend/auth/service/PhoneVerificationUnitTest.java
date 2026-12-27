package com.revo.backend.auth.service;

import com.revo.backend.ai.dto.ListingSuggestionRequest;
import com.revo.backend.ai.service.AiSuggestionService;
import com.revo.backend.ai.service.DeepSeekSuggestionClient;
import com.revo.backend.auth.controller.UserController;
import com.revo.backend.auth.dto.*;
import com.revo.backend.auth.entity.User;
import com.revo.backend.auth.repository.UserRepository;
import com.revo.backend.category.repository.CategoryRepository;
import com.revo.backend.common.exception.BusinessException;
import com.revo.backend.common.exception.ErrorCode;
import com.revo.backend.common.exception.GlobalExceptionHandler;
import com.revo.backend.common.web.RequestIdFilter;
import com.revo.backend.listing.dto.ListingDetailResponse;
import com.revo.backend.listing.repository.ListingImageRepository;
import com.revo.backend.listing.repository.ListingRepository;
import com.revo.backend.media.service.MediaService;
import com.revo.backend.purchase.dto.PurchaseRequestResponse;
import com.revo.backend.purchase.dto.ReceivedPurchaseRequestItem;
import org.junit.jupiter.api.Test;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;

import java.lang.reflect.Constructor;
import java.lang.reflect.RecordComponent;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class PhoneVerificationUnitTest {

    @Test
    void shouldExposePhoneVerifiedOnlyInPrivateAndSessionDtosNotPublicDtos() {
        List<String> privateFields = recordFieldNames(PrivateUserResponse.class);
        int emailIdx = privateFields.indexOf("emailVerified");
        assertTrue(emailIdx >= 0);
        assertEquals("phoneVerified", privateFields.get(emailIdx + 1));

        List<String> sessionFields = recordFieldNames(AuthSessionResponse.UserInfo.class);
        int sessionEmailIdx = sessionFields.indexOf("emailVerified");
        assertTrue(sessionEmailIdx >= 0);
        assertEquals("phoneVerified", sessionFields.get(sessionEmailIdx + 1));

        // Tuyệt đối không lộ phoneVerified ra các DTO công khai/bài đăng/yêu cầu mua
        assertFalse(recordFieldNames(PublicUserProfileResponse.class).contains("phoneVerified"));
        assertFalse(recordFieldNames(ListingDetailResponse.SellerInfo.class).contains("phoneVerified"));
        assertFalse(recordFieldNames(ReceivedPurchaseRequestItem.class).contains("phoneVerified"));
        assertFalse(recordFieldNames(PurchaseRequestResponse.class).contains("phoneVerified"));
    }

    @Test
    void shouldHaveExpectedErrorCodesAndUserVerifyHelper() {
        assertEquals(HttpStatus.FORBIDDEN, ErrorCode.CONTACT_PHONE_REQUIRED.getHttpStatus());
        assertEquals(
                "Cần xác minh số điện thoại liên hệ để giao dịch.",
                ErrorCode.CONTACT_PHONE_REQUIRED.getDefaultMessage()
        );
        assertEquals(HttpStatus.CONFLICT, ErrorCode.PHONE_ALREADY_VERIFIED.getHttpStatus());

        User user = new User("Nguyen Van A", "a@test.local", "0912345678", "hash");
        assertFalse(user.isPhoneVerified());
        assertFalse(user.hasVerifiedPhone());

        user.verifyPhone("0912345678");
        assertTrue(user.isPhoneVerified());
        assertTrue(user.hasVerifiedPhone());
        assertEquals("0912345678", user.getPhone());

        // Đảm bảo updatePhone đã bị gỡ bỏ khỏi User
        boolean hasUpdatePhone = Arrays.stream(User.class.getDeclaredMethods())
                .anyMatch(m -> m.getName().equals("updatePhone"));
        assertFalse(hasUpdatePhone);
    }

    @Test
    void shouldRequireVerifiedPhoneInAiSuggestionB13() {
        UserRepository userRepository = mock(UserRepository.class);
        User unverifiedPhoneUser = makeUser(5L, "0912345678", false);
        when(userRepository.findById(5L)).thenReturn(Optional.of(unverifiedPhoneUser));

        AiSuggestionService aiService = new AiSuggestionService(
                userRepository,
                mock(CategoryRepository.class),
                mock(ListingRepository.class),
                mock(ListingImageRepository.class),
                mock(MediaService.class),
                mock(DeepSeekSuggestionClient.class)
        );

        BusinessException ex = assertThrows(
                BusinessException.class,
                () -> aiService.suggest(5L, new ListingSuggestionRequest("Mô tả máy", List.of(), null))
        );
        assertEquals(ErrorCode.CONTACT_PHONE_REQUIRED, ex.getErrorCode());
    }

    @Test
    void shouldExposeA12AndA13EndpointsAndValidateOtpFormat() throws Exception {
        AuthService authService = mock(AuthService.class);
        Jwt userJwt = new Jwt(
                "mock-token",
                Instant.now(),
                Instant.now().plusSeconds(3600),
                Map.of("alg", "HS256"),
                Map.of("sub", "42", "sid", "1")
        );

        MockMvc mockMvc = MockMvcBuilders
                .standaloneSetup(new UserController(authService))
                .setControllerAdvice(new GlobalExceptionHandler())
                .addFilters(new RequestIdFilter())
                .setCustomArgumentResolvers(new HandlerMethodArgumentResolver() {
                    @Override
                    public boolean supportsParameter(MethodParameter parameter) {
                        return Jwt.class.isAssignableFrom(parameter.getParameterType());
                    }

                    @Override
                    public Object resolveArgument(
                            MethodParameter parameter,
                            ModelAndViewContainer mavContainer,
                            NativeWebRequest webRequest,
                            WebDataBinderFactory binderFactory
                    ) {
                        return userJwt;
                    }
                })
                .build();

        when(authService.sendPhoneOtp(eq(42L), any(SendPhoneOtpRequest.class)))
                .thenReturn(new SendPhoneOtpResponse(
                        new RegisterResponse.Verification("SMS", "09******78", 300, 60)
                ));

        mockMvc.perform(post("/api/v1/users/me/phone/send-otp")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"phone\":\"0912345678\"}"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.verification.channel").value("SMS"))
                .andExpect(jsonPath("$.verification.maskedTarget").value("09******78"))
                .andExpect(jsonPath("$.verification.expiresInSeconds").value(300))
                .andExpect(jsonPath("$.verification.resendAfterSeconds").value(60));

        OffsetDateTime now = OffsetDateTime.of(2026, 12, 23, 7, 0, 0, 0, ZoneOffset.UTC);
        when(authService.verifyPhoneOtp(eq(42L), any(VerifyPhoneOtpRequest.class)))
                .thenReturn(new PrivateUserResponse(
                        42L, "USER", "ACTIVE", "Test User", "u@test.local",
                        "0912345678", true, true, null, null, null, null, now, now
                ));

        mockMvc.perform(post("/api/v1/users/me/phone/verify-otp")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"phone\":\"0912345678\",\"otp\":\"123456\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.phone").value("0912345678"))
                .andExpect(jsonPath("$.phoneVerified").value(true));

        // OTP không đúng 6 chữ số bị @Valid chặn với 400 VALIDATION_ERROR
        mockMvc.perform(post("/api/v1/users/me/phone/verify-otp")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"phone\":\"0912345678\",\"otp\":\"12345\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("VALIDATION_ERROR"));

        when(authService.updateMyProfile(eq(42L), any()))
                .thenThrow(new BusinessException(ErrorCode.VALIDATION_ERROR));

        mockMvc.perform(patch("/api/v1/users/me")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"phone\":\"0912345678\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("VALIDATION_ERROR"));
    }

    private static List<String> recordFieldNames(Class<?> recordClass) {
        return Arrays.stream(recordClass.getRecordComponents())
                .map(RecordComponent::getName)
                .toList();
    }

    private static User makeUser(Long id, String phone, boolean phoneVerified) {
        try {
            Constructor<User> ctor = User.class.getDeclaredConstructor();
            ctor.setAccessible(true);
            User user = ctor.newInstance();
            ReflectionTestUtils.setField(user, "id", id);
            ReflectionTestUtils.setField(user, "role", User.Role.USER);
            ReflectionTestUtils.setField(user, "status", User.Status.ACTIVE);
            ReflectionTestUtils.setField(user, "emailVerified", true);
            ReflectionTestUtils.setField(user, "phone", phone);
            ReflectionTestUtils.setField(user, "phoneVerified", phoneVerified);
            ReflectionTestUtils.setField(user, "fullName", "User " + id);
            return user;
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }
}

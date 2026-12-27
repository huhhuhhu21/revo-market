package com.revo.backend.auth.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record VerifyPhoneOtpRequest(
        @NotBlank @Size(max = 20) String phone,
        @NotBlank @Pattern(regexp = "\\d{6}", message = "OTP phải gồm đúng 6 chữ số.") String otp
) {}

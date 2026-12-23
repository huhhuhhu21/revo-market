package com.revo.backend.auth.dto;

public record SendPhoneOtpResponse(
        RegisterResponse.Verification verification
) {}

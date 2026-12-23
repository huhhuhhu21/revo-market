package com.revo.backend.auth.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record SendPhoneOtpRequest(
        @NotBlank @Size(max = 20) String phone
) {}

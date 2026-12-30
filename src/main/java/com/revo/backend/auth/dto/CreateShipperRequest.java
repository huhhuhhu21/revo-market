package com.revo.backend.auth.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CreateShipperRequest(
        @NotBlank @Size(max = 120) String fullName,
        @NotBlank @Size(max = 254) String email,
        @NotBlank @Size(max = 20) String phone,
        @NotBlank @Size(min = 8, max = 72) String password
) {}

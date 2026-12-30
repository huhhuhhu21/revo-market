package com.revo.backend.auth.dto;

import jakarta.validation.constraints.NotBlank;

public record UpdateShipperStatusRequest(
        @NotBlank String status
) {}

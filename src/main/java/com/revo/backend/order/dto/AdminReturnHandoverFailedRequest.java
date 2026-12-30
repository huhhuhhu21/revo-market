package com.revo.backend.order.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.OffsetDateTime;

public record AdminReturnHandoverFailedRequest(
        @NotNull OffsetDateTime actualAt,
        @NotBlank @Size(max = 2000) String reason
) {}

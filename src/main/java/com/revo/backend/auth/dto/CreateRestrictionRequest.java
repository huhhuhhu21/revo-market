
package com.revo.backend.auth.dto;

import jakarta.validation.constraints.NotBlank;

public record CreateRestrictionRequest(
        @NotBlank String reason
) {}

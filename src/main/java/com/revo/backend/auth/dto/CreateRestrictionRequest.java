
package com.revo.backend.auth.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CreateRestrictionRequest(
        @NotBlank @Size(max = 2000) String reason
) {}

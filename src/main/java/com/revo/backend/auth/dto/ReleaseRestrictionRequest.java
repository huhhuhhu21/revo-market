
package com.revo.backend.auth.dto;

import jakarta.validation.constraints.Size;

public record ReleaseRestrictionRequest(
        @Size(max = 2000) String releaseReason
) {}


package com.revo.backend.auth.dto;

import java.time.OffsetDateTime;

public record RestrictionResponse(
        Long id,
        Long userId,
        Long reportId,
        String reason,
        Long restrictedBy,
        OffsetDateTime restrictedAt,
        boolean active,
        Long releasedBy,
        OffsetDateTime releasedAt,
        String releaseReason
) {}

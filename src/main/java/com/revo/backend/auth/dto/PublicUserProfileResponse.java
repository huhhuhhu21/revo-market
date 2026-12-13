
package com.revo.backend.auth.dto;

import java.time.OffsetDateTime;

public record PublicUserProfileResponse(
        Long id,
        String fullName,
        String avatarUrl,
        OffsetDateTime joinedAt
) {}

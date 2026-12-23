
package com.revo.backend.auth.dto;

import java.time.OffsetDateTime;

public record PrivateUserResponse(
        Long id,
        String role,
        String status,
        String fullName,
        String email,
        String phone,
        boolean emailVerified,
        boolean phoneVerified,
        String avatarUrl,
        String addressLine,
        String province,
        String ward,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt
) {}

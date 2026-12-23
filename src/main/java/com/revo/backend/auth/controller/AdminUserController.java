package com.revo.backend.auth.controller;

import com.revo.backend.auth.dto.AdminUserPageResponse;
import com.revo.backend.auth.service.AdminUserService;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * E13: Endpoint quản trị liệt kê và tìm kiếm toàn bộ người dùng phục vụ kiểm duyệt.
 */
@RestController
@RequestMapping("/api/v1/admin/users")
public class AdminUserController {

    private final AdminUserService service;

    public AdminUserController(AdminUserService service) {
        this.service = service;
    }

    @GetMapping
    public AdminUserPageResponse getUsers(
            @RequestParam(required = false) String q,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String role,
            @RequestParam(required = false) String emailVerified,
            @RequestParam(required = false) String phoneVerified,
            @RequestParam(required = false) String hasPendingReports,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @AuthenticationPrincipal Jwt jwt
    ) {
        Long adminId = Long.parseLong(jwt.getSubject());
        return service.getUsers(
                adminId,
                q,
                status,
                role,
                emailVerified,
                phoneVerified,
                hasPendingReports,
                page,
                size
        );
    }
}

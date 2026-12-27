
package com.revo.backend.auth.controller;

import com.revo.backend.auth.dto.AdminRestrictionPageResponse;
import com.revo.backend.auth.service.AdminRestrictionListService;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/admin/restrictions")
public class AdminRestrictionListController {

    private final AdminRestrictionListService service;

    public AdminRestrictionListController(
            AdminRestrictionListService service
    ) {
        this.service = service;
    }

    @GetMapping
    public AdminRestrictionPageResponse getRestrictions(
            @RequestParam(required = false)
            String userId,

            @RequestParam(required = false)
            String activeOnly,

            @RequestParam(defaultValue = "0")
            int page,

            @RequestParam(defaultValue = "20")
            int size,

            @AuthenticationPrincipal Jwt jwt
    ) {
        Long adminId = Long.parseLong(
                jwt.getSubject()
        );

        return service.getRestrictions(
                adminId,
                userId,
                activeOnly,
                page,
                size
        );
    }
}

package com.revo.backend.category.controller;

import com.revo.backend.category.dto.AdminCategoryPageResponse;
import com.revo.backend.category.dto.AdminCategoryResponse;
import com.revo.backend.category.dto.CreateCategoryRequest;
import com.revo.backend.category.service.AdminCategoryService;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

@RestController
@RequestMapping("/api/v1/admin/categories")
public class AdminCategoryController {

    private final AdminCategoryService adminCategoryService;

    public AdminCategoryController(AdminCategoryService adminCategoryService) {
        this.adminCategoryService = adminCategoryService;
    }

    /**
     * G01: Liệt kê toàn bộ danh mục (ACTIVE và INACTIVE) phục vụ quản trị.
     */
    @GetMapping
    public AdminCategoryPageResponse getCategories(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(defaultValue = "ALL") String status,
            @RequestParam(required = false) String q,
            @AuthenticationPrincipal Jwt jwt
    ) {
        Long adminId = Long.parseLong(jwt.getSubject());
        return adminCategoryService.getCategories(
                adminId,
                page,
                size,
                status,
                q
        );
    }

    /**
     * G02: Tạo danh mục mới (mặc định ACTIVE).
     */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public AdminCategoryResponse createCategory(
            @RequestBody(required = false) CreateCategoryRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        Long adminId = Long.parseLong(jwt.getSubject());
        return adminCategoryService.createCategory(adminId, request);
    }

    /**
     * G03: Đổi tên và/hoặc trạng thái ACTIVE/INACTIVE của danh mục.
     */
    @PatchMapping("/{categoryId}")
    public AdminCategoryResponse updateCategory(
            @PathVariable String categoryId,
            @RequestBody(required = false) JsonNode patch,
            @AuthenticationPrincipal Jwt jwt
    ) {
        Long adminId = Long.parseLong(jwt.getSubject());
        return adminCategoryService.updateCategory(adminId, categoryId, patch);
    }
}
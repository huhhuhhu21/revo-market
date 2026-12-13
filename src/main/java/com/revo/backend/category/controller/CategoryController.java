package com.revo.backend.category.controller;

import com.revo.backend.category.CategoryStatus;
import com.revo.backend.category.dto.CategoryListResponse;
import com.revo.backend.category.repository.CategoryRepository;
import java.util.List;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * B01: API công khai trả danh sách danh mục ACTIVE sắp theo tên tăng dần.
 */
@RestController
@RequestMapping("/api/v1/categories")
public class CategoryController {

    private final CategoryRepository categoryRepository;

    public CategoryController(CategoryRepository categoryRepository) {
        this.categoryRepository = categoryRepository;
    }

    @GetMapping
    @Transactional(readOnly = true)
    public CategoryListResponse getActiveCategories() {
        List<CategoryListResponse.CategoryItem> items = categoryRepository
                .findByStatusOrderByNameAsc(CategoryStatus.ACTIVE)
                .stream()
                .map(category -> new CategoryListResponse.CategoryItem(
                        category.getId(),
                        category.getName()
                ))
                .toList();

        return new CategoryListResponse(items);
    }
}

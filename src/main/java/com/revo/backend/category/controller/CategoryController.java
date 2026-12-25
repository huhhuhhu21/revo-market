package com.revo.backend.category.controller;

import com.revo.backend.category.entity.CategoryStatus;
import com.revo.backend.category.dto.CategoryListResponse;
import com.revo.backend.category.entity.Category;
import com.revo.backend.category.repository.CategoryRepository;
import java.text.Collator;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * B01: API công khai trả danh sách danh mục ACTIVE sắp theo tên tiếng Việt tăng dần,
 * luôn ghim danh mục "Khác" ở vị trí cuối cùng.
 */
@RestController
@RequestMapping("/api/v1/categories")
public class CategoryController {

    private static final String OTHER_CATEGORY_NAME = "Khác";

    private final CategoryRepository categoryRepository;

    public CategoryController(CategoryRepository categoryRepository) {
        this.categoryRepository = categoryRepository;
    }

    @GetMapping
    @Transactional(readOnly = true)
    public CategoryListResponse getActiveCategories() {
        Collator viCollator = Collator.getInstance(Locale.forLanguageTag("vi-VN"));
        viCollator.setStrength(Collator.PRIMARY);

        Comparator<Category> comparator = Comparator
                .comparing((Category c) -> isOtherCategory(c.getName()))
                .thenComparing(Category::getName, viCollator)
                .thenComparing(Category::getId);

        List<CategoryListResponse.CategoryItem> items = categoryRepository
                .findByStatusOrderByNameAsc(CategoryStatus.ACTIVE)
                .stream()
                .sorted(comparator)
                .map(category -> new CategoryListResponse.CategoryItem(
                        category.getId(),
                        category.getName()
                ))
                .toList();

        return new CategoryListResponse(items);
    }

    private static boolean isOtherCategory(String name) {
        return name != null && OTHER_CATEGORY_NAME.equalsIgnoreCase(name.strip());
    }
}

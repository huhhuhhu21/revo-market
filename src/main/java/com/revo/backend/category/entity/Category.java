
package com.revo.backend.category.entity;

import com.revo.backend.category.CategoryStatus;
import jakarta.persistence.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "categories")
public class Category {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    @Column(name = "name", nullable = false, length = 120)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 16)
    private CategoryStatus status = CategoryStatus.ACTIVE;

    @Column(
            name = "created_at",
            nullable = false,
            insertable = false,
            updatable = false
    )
    private LocalDateTime createdAt;

    @Column(
            name = "updated_at",
            nullable = false,
            insertable = false,
            updatable = false
    )
    private LocalDateTime updatedAt;

    protected Category() {
    }

    public Long getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public CategoryStatus getStatus() {
        return status;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public LocalDateTime getUpdatedAt() {
        return updatedAt;
    }

    /**
     * Tạo danh mục mới, mặc định trạng thái ACTIVE theo quy tắc nghiệp vụ.
     */
    public static Category create(String normalizedName) {
        Category category = new Category();
        category.name = normalizedName;
        category.status = CategoryStatus.ACTIVE;
        return category;
    }

    /**
     * Đổi tên danh mục (đầu vào đã được chuẩn hóa ở tầng Service).
     */
    public void rename(String normalizedName) {
        this.name = normalizedName;
    }

    /**
     * Đổi trạng thái sử dụng giữa ACTIVE và INACTIVE.
     */
    public void changeStatus(CategoryStatus newStatus) {
        this.status = newStatus;
    }
}

package com.revo.backend.category.repository;

import com.revo.backend.category.entity.CategoryStatus;
import com.revo.backend.category.entity.Category;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface CategoryRepository
        extends JpaRepository<Category, Long> {

    List<Category> findByStatusOrderByNameAsc(
            CategoryStatus status
    );

    @Lock(LockModeType.PESSIMISTIC_READ)
    @Query("SELECT c FROM Category c WHERE c.id = :id")
    Optional<Category> findByIdForListing(
            @Param("id") Long id
    );

    /**
     * Khóa bản ghi danh mục khi ADMIN sửa tên/trạng thái để tránh ghi đè đồng thời.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT c FROM Category c WHERE c.id = :id")
    Optional<Category> findByIdForUpdate(
            @Param("id") Long id
    );

    /**
     * Kiểm tra nhanh trùng tên trên cả danh mục ACTIVE và INACTIVE (DB vẫn có UNIQUE chốt cuối).
     */
    boolean existsByNameIgnoreCase(String name);

    boolean existsByNameIgnoreCaseAndIdNot(String name, Long id);

    /**
     * Liệt kê danh mục cho ADMIN, hỗ trợ lọc trạng thái và tìm theo tên có escape ký tự đặc biệt.
     * Ghim danh mục "Khác" xuống cuối danh sách.
     */
    @Query("""
  SELECT c
  FROM Category c
  WHERE (:status IS NULL OR c.status = :status)
  AND (:keywordPattern IS NULL OR LOWER(c.name) LIKE :keywordPattern ESCAPE '!')
  ORDER BY CASE WHEN LOWER(TRIM(c.name)) = 'khác' THEN 1 ELSE 0 END ASC, c.name ASC, c.id ASC
  """)
    Page<Category> findAdminCategories(
            @Param("status") CategoryStatus status,
            @Param("keywordPattern") String keywordPattern,
            Pageable pageable
    );
}
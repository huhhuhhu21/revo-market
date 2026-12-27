package com.revo.backend.location.repository;

import com.revo.backend.location.entity.ServiceWard;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ServiceWardRepository extends JpaRepository<ServiceWard, Long> {

    /**
     * Liệt kê các phường/xã đang phục vụ, hỗ trợ lọc tùy chọn theo vùng và từ khóa đã escape '!'.
     */
    @Query("""
            SELECT w
            FROM ServiceWard w
            WHERE w.active = true
              AND (:zone IS NULL OR w.zone = :zone)
              AND (:keywordPattern IS NULL OR LOWER(w.name) LIKE :keywordPattern ESCAPE '!')
            ORDER BY w.name ASC, w.id ASC
            """)
    List<ServiceWard> findActiveWards(
            @Param("zone") ServiceWard.ShippingZone zone,
            @Param("keywordPattern") String keywordPattern
    );

    /**
     * Tìm bản ghi đang active theo (province, name), tận dụng collation utf8mb4_0900_as_ci và unique index.
     */
    @Query("""
            SELECT w
            FROM ServiceWard w
            WHERE w.province = :province
              AND w.name = :name
              AND w.active = true
            """)
    Optional<ServiceWard> findActiveByProvinceAndName(
            @Param("province") String province,
            @Param("name") String name
    );

    /**
     * Tìm bản ghi theo (province, name) bất kể trạng thái active để không làm lỗi tính phí bài đăng cũ.
     */
    @Query("""
            SELECT w
            FROM ServiceWard w
            WHERE w.province = :province
              AND w.name = :name
            """)
    Optional<ServiceWard> findByProvinceAndName(
            @Param("province") String province,
            @Param("name") String name
    );
}

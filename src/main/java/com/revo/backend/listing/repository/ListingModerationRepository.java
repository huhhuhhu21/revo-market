package com.revo.backend.listing.repository;

import com.revo.backend.listing.entity.ListingModeration;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ListingModerationRepository
        extends JpaRepository<ListingModeration, Long> {

    Optional<ListingModeration>
    findTopByListing_IdOrderByCreatedAtDescIdDesc(
            Long listingId
    );

//     * Lấy toàn bộ lịch sử kiểm duyệt của một bài mới nhất trước
    @EntityGraph(attributePaths = "admin")
    List<ListingModeration> findByListing_IdOrderByCreatedAtDescIdDesc(
            Long listingId
    );

     // Lấy bản ghi kiểm duyệt mới nhất cho từng bài trong danh sách
    @Query("""
      SELECT m
      FROM ListingModeration m
      JOIN FETCH m.admin
      WHERE m.id IN (
       SELECT MAX(m2.id)
       FROM ListingModeration m2
       WHERE m2.listing.id IN :listingIds
       GROUP BY m2.listing.id
      )
      """)
    List<ListingModeration> findLatestByListingIds(
            @Param("listingIds") Collection<Long> listingIds
    );
}
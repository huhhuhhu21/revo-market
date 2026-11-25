
package com.revo.backend.listing.repository;

import com.revo.backend.listing.entity.ListingModeration;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface ListingModerationRepository
        extends JpaRepository<ListingModeration, Long> {

    Optional<ListingModeration>
    findTopByListing_IdOrderByCreatedAtDescIdDesc(
            Long listingId
    );
}

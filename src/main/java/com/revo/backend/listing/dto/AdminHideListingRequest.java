
package com.revo.backend.listing.dto;

import jakarta.validation.constraints.Size;

public record AdminHideListingRequest(
        @Size(max = 2000) String reason
) {}

package com.revo.backend.listing.dto;

import jakarta.validation.constraints.Size;

public record AdminUnhideListingRequest(
        @Size(max = 2000) String reason
) {}
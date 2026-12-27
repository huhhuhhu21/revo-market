package com.revo.backend.ai.dto;

import com.revo.backend.listing.entity.ConditionGrade;
import com.revo.backend.listing.entity.ItemCondition;
import com.revo.backend.listing.entity.WarrantyType;

import java.time.LocalDate;
import java.util.List;

public record ListingSuggestionResponse(
        String suggestedTitle,
        SuggestedCategory suggestedCategory,
        Long listedPrice,
        ItemCondition itemCondition,
        ConditionGrade conditionGrade,
        String brand,
        WarrantyType warrantyType,
        LocalDate warrantyUntil,
        String includedAccessories,
        Boolean hasDefects,
        String knownDefects,
        Boolean allowNegotiation,
        List<String> warnings
) {
    public record SuggestedCategory(
            Long id,
            String name
    ) {}
}

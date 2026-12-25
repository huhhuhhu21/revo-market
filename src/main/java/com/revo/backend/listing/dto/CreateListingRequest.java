package com.revo.backend.listing.dto;

import com.revo.backend.listing.entity.ConditionGrade;
import com.revo.backend.listing.entity.ItemCondition;
import com.revo.backend.listing.entity.WarrantyType;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

public record CreateListingRequest(

        @NotBlank
        @Size(max = 100)
        String title,

        @NotBlank
        @Size(max = 2000)
        String description,

        @NotNull
        @Positive
        Long categoryId,

        @NotNull
        @DecimalMin("1")
        @DecimalMax("100000000000")
        @Digits(integer = 12, fraction = 0)
        BigDecimal listedPrice,

        @NotNull
        ItemCondition itemCondition,

        @NotNull
        ConditionGrade conditionGrade,

        @Size(max = 80)
        String brand,

        WarrantyType warrantyType,

        LocalDate warrantyUntil,

        @Size(max = 500)
        String includedAccessories,

        @NotNull
        Boolean hasDefects,

        @Size(max = 500)
        String knownDefects,

        Boolean allowNegotiation,

        @NotBlank
        @Size(max = 100)
        String province,

        @NotBlank
        @Size(max = 100)
        String ward,

        @NotBlank
        @Size(max = 255)
        String pickupAddressLine,

        @NotNull
        @Size(min = 1, max = 8)
        List<@NotNull @Valid ImageInput> images,

        String videoUploadToken

) {

    public CreateListingRequest(
            String title,
            String description,
            Long categoryId,
            BigDecimal listedPrice,
            ItemCondition itemCondition,
            ConditionGrade conditionGrade,
            String brand,
            WarrantyType warrantyType,
            LocalDate warrantyUntil,
            String includedAccessories,
            Boolean hasDefects,
            String knownDefects,
            Boolean allowNegotiation,
            String province,
            String ward,
            List<ImageInput> images
    ) {
        this(
                title,
                description,
                categoryId,
                listedPrice,
                itemCondition,
                conditionGrade,
                brand,
                warrantyType,
                warrantyUntil,
                includedAccessories,
                hasDefects,
                knownDefects,
                allowNegotiation,
                province,
                ward,
                "100 Lê Lợi",
                images,
                null
        );
    }

    public CreateListingRequest(
            String title,
            String description,
            Long categoryId,
            BigDecimal listedPrice,
            ItemCondition itemCondition,
            ConditionGrade conditionGrade,
            String brand,
            WarrantyType warrantyType,
            LocalDate warrantyUntil,
            String includedAccessories,
            Boolean hasDefects,
            String knownDefects,
            Boolean allowNegotiation,
            String province,
            String ward,
            List<ImageInput> images,
            String videoUploadToken
    ) {
        this(
                title,
                description,
                categoryId,
                listedPrice,
                itemCondition,
                conditionGrade,
                brand,
                warrantyType,
                warrantyUntil,
                includedAccessories,
                hasDefects,
                knownDefects,
                allowNegotiation,
                province,
                ward,
                "100 Lê Lợi",
                images,
                videoUploadToken
        );
    }

    public record ImageInput(

            @NotBlank
            String uploadToken,

            @NotNull
            @Min(1)
            @Max(8)
            Integer sortOrder

    ) {}
}
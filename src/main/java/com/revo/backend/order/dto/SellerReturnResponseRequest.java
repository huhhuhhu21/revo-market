package com.revo.backend.order.dto;

import com.revo.backend.order.dto.CreateReturnRequest.EvidenceImage;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * D01b: Payload phản hồi yêu cầu trả hàng từ người bán (AGREE hoặc DISPUTE).
 */
public record SellerReturnResponseRequest(
        @NotBlank String action,
        @Size(max = 2000) String response,
        @Size(max = 5) List<@NotNull @Valid EvidenceImage> evidenceImages,
        String evidenceVideoUploadToken
) {
    public SellerReturnResponseRequest(
            String action,
            String response,
            List<EvidenceImage> evidenceImages
    ) {
        this(action, response, evidenceImages, null);
    }
}

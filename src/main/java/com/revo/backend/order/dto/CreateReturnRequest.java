
package com.revo.backend.order.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import java.util.List;

/**
 * D01: Payload tạo yêu cầu trả hàng.
 * Lưu ý hợp đồng JSON cho client: {@code evidenceImages} là mảng object {@code [{"uploadToken": "..."}]}
 * (khác với mảng chuỗi token ở E01 Report và F03 Chat).
 */
public record CreateReturnRequest(

        @NotBlank
        @Size(max = 2000)
        String reason,

        @Size(max = 5)
        List<@NotNull @Valid EvidenceImage> evidenceImages,

        String evidenceVideoUploadToken

) {
    public CreateReturnRequest(
            String reason,
            List<EvidenceImage> evidenceImages
    ) {
        this(reason, evidenceImages, null);
    }

    public record EvidenceImage(
            @NotBlank String uploadToken
    ) {}
}


package com.revo.backend.order.dto;

import com.revo.backend.order.entity.ReturnStatus;
import com.revo.backend.order.entity.SellerReturnAction;

import java.time.OffsetDateTime;
import java.util.List;

public record ReturnRequestResponse(
        Long id,
        Long orderId,
        Long buyerId,

        String reason,
        List<String> evidenceImages,
        String evidenceVideoUrl,
        ReturnStatus status,

        OffsetDateTime createdAt,
        Long processedBy,
        Long returnShipperId,
        OffsetDateTime processedAt,
        String adminReason,

        OffsetDateTime returnDeadline,
        OffsetDateTime handedOverAt,
        OffsetDateTime returnedAt,

        SellerReturnAction sellerResponseAction,
        String sellerResponse,
        List<String> sellerEvidenceImages,
        String sellerEvidenceVideoUrl,
        OffsetDateTime sellerRespondedAt,
        OffsetDateTime sellerResponseDeadline,

        boolean canSellerRespond,
        boolean canApprove,
        boolean canReject,
        boolean canRecordHandover,
        boolean canRecordReceipt
) {}

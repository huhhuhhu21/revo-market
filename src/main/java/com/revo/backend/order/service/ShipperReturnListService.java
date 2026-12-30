package com.revo.backend.order.service;

import com.revo.backend.auth.entity.User;
import com.revo.backend.auth.repository.UserRepository;
import com.revo.backend.common.exception.BusinessException;
import com.revo.backend.common.exception.ErrorCode;
import com.revo.backend.listing.entity.ProductListing;
import com.revo.backend.order.dto.ShipperReturnPageResponse;
import com.revo.backend.order.dto.ShipperReturnPageResponse.ShipperReturnItem;
import com.revo.backend.order.entity.Order;
import com.revo.backend.order.entity.ReturnRequest;
import com.revo.backend.order.entity.ReturnStatus;
import com.revo.backend.order.repository.ReturnRequestRepository;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

@Service
public class ShipperReturnListService {

    private final ReturnRequestRepository returnRepository;
    private final UserRepository userRepository;

    public ShipperReturnListService(
            ReturnRequestRepository returnRepository,
            UserRepository userRepository
    ) {
        this.returnRepository = returnRepository;
        this.userRepository = userRepository;
    }

    @Transactional(readOnly = true)
    public ShipperReturnPageResponse getReturns(
            Long shipperId,
            String rawScope,
            String rawStatus,
            String rawOrderId,
            int page,
            int size
    ) {
        requireActiveShipper(shipperId);

        if (page < 0 || size < 1 || size > 100 || (long) page * size > Integer.MAX_VALUE) {
            throw new BusinessException(ErrorCode.INVALID_PAGINATION);
        }

        String scope = rawScope == null || rawScope.isBlank()
                ? "AVAILABLE"
                : rawScope.trim().toUpperCase(Locale.ROOT);
        if (!"AVAILABLE".equals(scope) && !"MINE".equals(scope)) {
            throw new BusinessException(ErrorCode.INVALID_FILTER);
        }

        Long orderId = parseOrderId(rawOrderId);
        PageRequest pageable = PageRequest.of(page, size);

        Page<ReturnRequest> result;
        if ("AVAILABLE".equals(scope)) {
            result = returnRepository.findShipperAvailableHandoverReturns(orderId, pageable);
        } else {
            ReturnStatus statusFilter = parseStatus(rawStatus);
            result = returnRepository.findShipperAssignedReturns(shipperId, orderId, statusFilter, pageable);
        }

        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);

        List<ShipperReturnItem> items = result.getContent().stream()
                .map(rr -> toItem(rr, shipperId, now))
                .toList();

        return new ShipperReturnPageResponse(
                items,
                result.getNumber(),
                result.getSize(),
                result.getTotalElements(),
                result.hasNext()
        );
    }

    private ShipperReturnItem toItem(
            ReturnRequest rr,
            Long currentShipperId,
            LocalDateTime now
    ) {
        Order order = rr.getOrder();
        ProductListing listing = order.getListing();
        User buyer = order.getBuyer();
        User seller = order.getSeller();
        Long assignedShipperId = rr.getReturnShipper() == null ? null : rr.getReturnShipper().getId();

        boolean awaitingUnassigned = rr.getStatus() == ReturnStatus.AWAITING_HANDOVER
                && assignedShipperId == null;

        boolean canRecordHandover = awaitingUnassigned
                && rr.getReturnDeadline() != null
                && !now.isAfter(rr.getReturnDeadline());

        boolean canRecordHandoverFailed = awaitingUnassigned;

        boolean canRecordReceipt = rr.getStatus() == ReturnStatus.RETURNING
                && Objects.equals(assignedShipperId, currentShipperId);

        return new ShipperReturnItem(
                rr.getId(),
                order.getId(),
                listing.getId(),
                listing.getTitle(),
                buyer.getId(),
                buyer.getFullName(),
                order.getRecipientPhone(),
                order.getDeliveryAddressLine(),
                order.getDeliveryProvince(),
                order.getDeliveryWard(),
                seller.getId(),
                seller.getFullName(),
                seller.getPhone(),
                listing.getPickupAddressLine(),
                listing.getProvince(),
                listing.getWard(),
                assignedShipperId,
                rr.getStatus(),
                rr.getReason(),
                utc(rr.getReturnDeadline()),
                utc(rr.getHandedOverAt()),
                utc(rr.getReturnedAt()),
                canRecordHandover,
                canRecordHandoverFailed,
                canRecordReceipt,
                utc(rr.getCreatedAt())
        );
    }

    private void requireActiveShipper(Long shipperId) {
        if (shipperId == null) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
        User shipper = userRepository.findById(shipperId)
                .orElseThrow(() -> new BusinessException(ErrorCode.FORBIDDEN));
        if (shipper.getRole() != User.Role.SHIPPER
                || shipper.getStatus() != User.Status.ACTIVE) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
    }

    private static ReturnStatus parseStatus(String raw) {
        if (raw == null || raw.isBlank() || raw.trim().equalsIgnoreCase("ALL")) {
            return null;
        }
        try {
            return ReturnStatus.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new BusinessException(ErrorCode.INVALID_FILTER);
        }
    }

    private static Long parseOrderId(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            long id = Long.parseLong(raw.trim());
            if (id > 0) {
                return id;
            }
        } catch (NumberFormatException ignored) {
            // Chuyển sang mã lỗi chuẩn bên dưới.
        }
        throw new BusinessException(ErrorCode.INVALID_ORDER_ID);
    }

    private static OffsetDateTime utc(LocalDateTime value) {
        return value == null ? null : value.atOffset(ZoneOffset.UTC);
    }
}


package com.revo.backend.purchase.service;

import com.revo.backend.listing.entity.ProductListing;
import com.revo.backend.listing.repository.ListingRepository;

import com.revo.backend.order.repository.OrderRepository;

import com.revo.backend.purchase.entity.PurchaseRequest;
import com.revo.backend.purchase.entity.PurchaseRequestStatus;
import com.revo.backend.purchase.repository.PurchaseRequestRepository;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;

@Service
public class PurchaseRequestExpirationService {

    private final PurchaseRequestRepository requestRepository;
    private final ListingRepository listingRepository;
    private final OrderRepository orderRepository;

    public PurchaseRequestExpirationService(
            PurchaseRequestRepository requestRepository,
            ListingRepository listingRepository,
            OrderRepository orderRepository
    ) {
        this.requestRepository = requestRepository;
        this.listingRepository = listingRepository;
        this.orderRepository = orderRepository;
    }

    @Transactional
    public boolean expireIfNeeded(Long requestId) {

        // 1. Tìm listingId của yêu cầu.
        // Chưa khóa dữ liệu ở bước này.
        Long listingId = requestRepository
                .findListingIdByRequestId(requestId)
                .orElse(null);

        if (listingId == null) {
            return false;
        }

        // 2. Khóa Listing trước.
        // Cùng thứ tự với C01, C05, C06, C07.
        ProductListing listing = listingRepository
                .findByIdForUpdate(listingId)
                .orElseThrow(() -> new IllegalStateException(
                        "Listing not found: " + listingId
                ));

        // 3. Sau đó khóa PurchaseRequest.
        PurchaseRequest request = requestRepository
                .findByIdForUpdate(requestId)
                .orElse(null);

        if (request == null) {
            return false;
        }

        // 4. Kiểm tra yêu cầu vẫn liên kết đúng bài.
        if (!listing.getId().equals(
                request.getListing().getId()
        )) {
            throw new IllegalStateException(
                    "Purchase request listing mismatch: "
                            + requestId
            );
        }

        // 5. Nếu trạng thái đã thay đổi,
        // không xử lý lần nữa.
        if (request.getStatus()
                != PurchaseRequestStatus.PENDING) {
            return false;
        }

        // 6. Lấy thời gian sau khi đã khóa.
        LocalDateTime now =
                LocalDateTime.now(ZoneOffset.UTC)
                        .truncatedTo(ChronoUnit.MILLIS);

        // Tại đúng expiresAt vẫn được phản hồi.
        if (!now.isAfter(request.getExpiresAt())) {
            return false;
        }

        // 7. Kiểm tra tính nhất quán dữ liệu.
        // PENDING không được có respondedAt.
        if (request.getRespondedAt() != null) {
            throw new IllegalStateException(
                    "Pending request has respondedAt: "
                            + requestId
            );
        }

        // PENDING cũng không được có đơn hàng.
        if (orderRepository
                .findByPurchaseRequest_Id(requestId)
                .isPresent()) {
            throw new IllegalStateException(
                    "Pending request already has order: "
                            + requestId
            );
        }

        // 8. Chuyển PENDING -> EXPIRED.
        request.expire();

        // 9. Lưu trong transaction.
        requestRepository.saveAndFlush(request);

        // Giữ nguyên:
        // - respondedAt = null
        // - createdAt
        // - expiresAt
        // - trạng thái Listing
        // - thông tin người mua/giá đề xuất

        return true;
    }
}

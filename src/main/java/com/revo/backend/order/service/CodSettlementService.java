
package com.revo.backend.order.service;

import com.revo.backend.config.OrderTimeoutConfig;
import com.revo.backend.notification.entity.Notification;
import com.revo.backend.notification.repository.NotificationRepository;

import com.revo.backend.order.entity.CodStatus;
import com.revo.backend.order.entity.Order;
import com.revo.backend.order.entity.OrderStatus;
import com.revo.backend.order.entity.ReturnRequest;
import com.revo.backend.order.entity.ReturnStatus;

import com.revo.backend.order.repository.OrderRepository;
import com.revo.backend.order.repository.ReturnRequestRepository;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Optional;

@Service
public class CodSettlementService {

    private final OrderRepository orderRepository;
    private final ReturnRequestRepository returnRepository;
    private final NotificationRepository notificationRepository;
    private final OrderTimeoutConfig timeoutConfig;

    public CodSettlementService(
            OrderRepository orderRepository,
            ReturnRequestRepository returnRepository,
            NotificationRepository notificationRepository,
            OrderTimeoutConfig timeoutConfig
    ) {
        this.orderRepository = orderRepository;
        this.returnRepository = returnRepository;
        this.notificationRepository = notificationRepository;
        this.timeoutConfig = timeoutConfig;
    }

    @Transactional
    public boolean settleIfEligible(Long orderId) {

        // 1. Khóa Order trước.
        // D11 cũng sử dụng findByIdForUpdate().
        Order order = orderRepository
                .findByIdForUpdate(orderId)
                .orElse(null);

        if (order == null) {
            return false;
        }

        // 2. Chỉ xử lý Order COMPLETED / COD HELD.
        // Nếu đã SETTLED hoặc REFUNDED, bỏ qua.
        if (order.getStatus() != OrderStatus.COMPLETED
                || order.getCodStatus() != CodStatus.HELD) {
            return false;
        }

        // 3. Lấy thời điểm sau khi đã khóa.
        LocalDateTime now =
                LocalDateTime.now(ZoneOffset.UTC)
                        .truncatedTo(ChronoUnit.MILLIS);

        LocalDateTime deliveredAt =
                order.getDeliveredAt();

        if (deliveredAt == null) {
            throw new IllegalStateException(
                    "COMPLETED order has no deliveredAt: "
                            + orderId
            );
        }

        // 4. Chưa đủ 72 giờ kể từ thời điểm hệ thống ghi nhận giao hàng (fallback deliveredAt) thì không quyết toán.
        LocalDateTime windowBase = order.getReturnWindowBaseTime();
        if (now.isBefore(windowBase.plusMinutes(timeoutConfig.getCodSettleMinutes()))) {
            return false;
        }

        // 5. Kiểm tra các dữ liệu bắt buộc.
        if (order.getCompletedAt() == null
                || order.getCompletedAt().isBefore(deliveredAt)
                || order.getCodCollectedAt() == null
                || order.getCodSettledAt() != null
                || order.getCodRefundedAt() != null
                || order.getCanceledAt() != null) {

            throw new IllegalStateException(
                    "Inconsistent COD/order data: "
                            + orderId
            );
        }

        // 6. Kiểm tra yêu cầu trả hàng.
        // Return D01 cũng khóa Order trước khi tạo.
        Optional<ReturnRequest> existingReturn =
                returnRepository.findByOrder_Id(orderId);

        if (existingReturn.isPresent()) {

            ReturnStatus returnStatus =
                    existingReturn.get().getStatus();

            switch (returnStatus) {

                case PENDING_SELLER_RESPONSE,
                     PENDING,
                     AWAITING_HANDOVER,
                     RETURNING -> {
                    // Return còn xử lý:
                    // không được quyết toán.
                    return false;
                }

                case REJECTED,
                     HANDOVER_EXPIRED -> {
                    // Return đã kết thúc,
                    // không phát sinh hoàn COD.
                }

                case RETURNED -> {
                    // Return đã hoàn nhưng Order
                    // vẫn COMPLETED / HELD là bất thường.
                    throw new IllegalStateException(
                            "Returned order has inconsistent COD: "
                                    + orderId
                    );
                }
            }
        }

        // 7. Kiểm tra nhất quán số tiền COD (giá giao dịch + phí giao hàng) và phân bổ phí sàn.
        if (order.getTransactionPrice() == null
                || order.getShippingFee() == null
                || order.getShippingFee() < 0L
                || order.getCodAmount() == null
                || order.getPlatformFeeAmount() == null
                || order.getPlatformFeeAmount() < 0L
                || order.getSellerPayoutAmount() == null
                || order.getSellerPayoutAmount() < 0L) {
            throw new IllegalStateException(
                    "Invalid COD amount: " + orderId
            );
        }

        long expectedCodAmount;
        try {
            expectedCodAmount = Math.addExact(
                    order.getTransactionPrice(),
                    order.getShippingFee()
            );
        } catch (ArithmeticException ex) {
            throw new IllegalStateException(
                    "COD amount overflow: " + orderId,
                    ex
            );
        }

        if (!order.getCodAmount().equals(expectedCodAmount)
                || !order.getSellerPayoutAmount().equals(
                        order.getTransactionPrice() - order.getPlatformFeeAmount()
                )) {
            throw new IllegalStateException(
                    "Invalid COD/fee breakdown: " + orderId
            );
        }

        // 8. Cập nhật Order:
        // COD HELD -> SETTLED.
        order.settleCod(now, timeoutConfig.getCodSettleMinutes());
        orderRepository.saveAndFlush(order);

        // 9. Ghi sự kiện COD_SETTLED kèm phí sàn và số tiền thực nhận của người bán.
        String isoAt =
                now.atOffset(ZoneOffset.UTC).toString();

        int updated = orderRepository.appendCodSettledEvent(
                orderId,
                order.getSeller().getId(),
                order.getCodAmount(),
                order.getPlatformFeeAmount(),
                order.getSellerPayoutAmount(),
                isoAt,
                now
        );

        if (updated != 1) {
            throw new IllegalStateException(
                    "Cannot append COD_SETTLED event: "
                            + orderId
            );
        }

        // 10. Chỉ thông báo cho người bán kèm số tiền thực nhận và phí sàn đã trừ.
        notificationRepository.save(
                Notification.codSettled(
                        order.getSeller(),
                        orderId,
                        order.getSellerPayoutAmount(),
                        order.getPlatformFeeAmount()
                )
        );

        // 11. Hoàn thành transaction.
        return true;
    }
}

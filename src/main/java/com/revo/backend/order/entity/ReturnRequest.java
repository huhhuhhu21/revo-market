
package com.revo.backend.order.entity;

import com.revo.backend.auth.entity.User;
import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.LocalDateTime;
import java.util.List;

@Entity
@Table(name = "return_requests")
public class ReturnRequest {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "order_id", nullable = false)
    private Order order;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "buyer_id", nullable = false)
    private User buyer;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "return_shipper_id")
    private User returnShipper;

    @Column(name = "reason", nullable = false,
            columnDefinition = "TEXT")
    private String reason;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "evidence_images", nullable = false,
            columnDefinition = "json")
    private List<String> evidenceImages;

    @Column(name = "evidence_video_url", length = 2048)
    private String evidenceVideoUrl;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 32)
    private ReturnStatus status;

    @Enumerated(EnumType.STRING)
    @Column(name = "seller_response_action", length = 16)
    private SellerReturnAction sellerResponseAction;

    @Column(name = "seller_response", columnDefinition = "TEXT")
    private String sellerResponse;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "seller_evidence_images", columnDefinition = "json")
    private List<String> sellerEvidenceImages;

    @Column(name = "seller_evidence_video_url", length = 2048)
    private String sellerEvidenceVideoUrl;

    @Column(name = "seller_responded_at")
    private LocalDateTime sellerRespondedAt;

    @Column(name = "seller_response_deadline", nullable = false)
    private LocalDateTime sellerResponseDeadline;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "processed_by")
    private User processedBy;

    @Column(name = "admin_reason", columnDefinition = "TEXT")
    private String adminReason;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @Column(name = "processed_at")
    private LocalDateTime processedAt;

    @Column(name = "return_deadline")
    private LocalDateTime returnDeadline;

    @Column(name = "handed_over_at")
    private LocalDateTime handedOverAt;

    @Column(name = "returned_at")
    private LocalDateTime returnedAt;

    protected ReturnRequest() {}

    public static ReturnRequest create(
            Order order,
            User buyer,
            String reason,
            List<String> evidenceImages,
            LocalDateTime now,
            long sellerResponseMinutes
    ) {
        return create(order, buyer, reason, evidenceImages, null, now, sellerResponseMinutes);
    }

    public static ReturnRequest create(
            Order order,
            User buyer,
            String reason,
            List<String> evidenceImages,
            String evidenceVideoUrl,
            LocalDateTime now,
            long sellerResponseMinutes
    ) {
        ReturnRequest result = new ReturnRequest();

        result.order = order;
        result.buyer = buyer;
        result.reason = reason;
        result.evidenceImages = evidenceImages == null ? List.of() : List.copyOf(evidenceImages);
        result.evidenceVideoUrl = evidenceVideoUrl;
        result.status = ReturnStatus.PENDING_SELLER_RESPONSE;
        result.createdAt = now;
        result.sellerResponseDeadline = now.plusMinutes(sellerResponseMinutes);

        return result;
    }

    public Long getId() {
        return id;
    }

    public Order getOrder() {
        return order;
    }

    public User getBuyer() {
        return buyer;
    }

    public User getReturnShipper() {
        return returnShipper;
    }

    public String getReason() {
        return reason;
    }

    public List<String> getEvidenceImages() {
        return evidenceImages;
    }

    public String getEvidenceVideoUrl() {
        return evidenceVideoUrl;
    }

    public ReturnStatus getStatus() {
        return status;
    }

    public User getProcessedBy() {
        return processedBy;
    }

    public String getAdminReason() {
        return adminReason;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public LocalDateTime getProcessedAt() {
        return processedAt;
    }

    public LocalDateTime getReturnDeadline() {
        return returnDeadline;
    }

    public LocalDateTime getHandedOverAt() {
        return handedOverAt;
    }

    public LocalDateTime getReturnedAt() {
        return returnedAt;
    }

    public SellerReturnAction getSellerResponseAction() {
        return sellerResponseAction;
    }

    public String getSellerResponse() {
        return sellerResponse;
    }

    public List<String> getSellerEvidenceImages() {
        return sellerEvidenceImages;
    }

    public String getSellerEvidenceVideoUrl() {
        return sellerEvidenceVideoUrl;
    }

    public LocalDateTime getSellerRespondedAt() {
        return sellerRespondedAt;
    }

    public LocalDateTime getSellerResponseDeadline() {
        return sellerResponseDeadline;
    }

    /**
     * Thời điểm chấp thuận yêu cầu trả hàng làm mốc bàn giao (D10 và Cron quá hạn):
     * dùng processedAt khi ADMIN duyệt, hoặc sellerRespondedAt khi người bán chủ động AGREE.
     */
    public LocalDateTime getApprovalTime() {
        return processedAt != null ? processedAt : sellerRespondedAt;
    }

    public void sellerAgree(
            String note,
            LocalDateTime now,
            long handoverMinutes
    ) {
        if (status != ReturnStatus.PENDING_SELLER_RESPONSE
                || sellerRespondedAt != null) {
            throw new IllegalStateException(
                    "Return request is not awaiting seller response"
            );
        }

        this.sellerResponseAction = SellerReturnAction.AGREE;
        this.sellerResponse = note;
        this.sellerEvidenceImages = null;
        this.sellerEvidenceVideoUrl = null;
        this.sellerRespondedAt = now;
        this.status = ReturnStatus.AWAITING_HANDOVER;
        this.returnDeadline = now.plusMinutes(handoverMinutes);
    }

    public void sellerDispute(
            String response,
            List<String> evidenceImages,
            LocalDateTime now
    ) {
        sellerDispute(response, evidenceImages, null, now);
    }

    public void sellerDispute(
            String response,
            List<String> evidenceImages,
            String evidenceVideoUrl,
            LocalDateTime now
    ) {
        if (status != ReturnStatus.PENDING_SELLER_RESPONSE
                || sellerRespondedAt != null) {
            throw new IllegalStateException(
                    "Return request is not awaiting seller response"
            );
        }

        this.sellerResponseAction = SellerReturnAction.DISPUTE;
        this.sellerResponse = response;
        this.sellerEvidenceImages = evidenceImages == null
                ? List.of()
                : List.copyOf(evidenceImages);
        this.sellerEvidenceVideoUrl = evidenceVideoUrl;
        this.sellerRespondedAt = now;
        this.status = ReturnStatus.PENDING;
    }

    public void escalateToAdmin(LocalDateTime now) {
        if (status != ReturnStatus.PENDING_SELLER_RESPONSE
                || sellerRespondedAt != null
                || sellerResponseDeadline == null
                || !now.isAfter(sellerResponseDeadline)) {
            throw new IllegalStateException(
                    "Return request cannot be escalated to admin"
            );
        }

        this.status = ReturnStatus.PENDING;
    }


    public void approve(
            User admin,
            String note,
            LocalDateTime now,
            long handoverMinutes
    ) {
        if (status != ReturnStatus.PENDING) {
            throw new IllegalStateException(
                    "Return request is not pending"
            );
        }

        this.status = ReturnStatus.AWAITING_HANDOVER;
        this.processedBy = admin;
        this.processedAt = now;
        this.returnDeadline = now.plusMinutes(handoverMinutes);
        this.adminReason = note;
    }

    public void recordHandover(User shipper, LocalDateTime actualAt) {
        if (shipper == null || shipper.getRole() != User.Role.SHIPPER) {
            throw new IllegalStateException("Return handover actor must have SHIPPER role");
        }
        if (status != ReturnStatus.AWAITING_HANDOVER
                || getApprovalTime() == null
                || returnDeadline == null
                || handedOverAt != null) {
            throw new IllegalStateException(
                    "Return request is not ready for handover"
            );
        }

        this.returnShipper = shipper;
        this.handedOverAt = actualAt;
        this.status = ReturnStatus.RETURNING;

        // Không cập nhật returnedAt.
        // returnedAt chỉ được ghi khi D11 hoàn tất.
    }

    public void completeReturn(LocalDateTime actualAt) {
        if (status != ReturnStatus.RETURNING
                || handedOverAt == null
                || returnedAt != null
                || actualAt.isBefore(handedOverAt)) {
            throw new IllegalStateException(
                    "Return request cannot be completed"
            );
        }

        this.status = ReturnStatus.RETURNED;
        this.returnedAt = actualAt;
    }

    public void reject(
            User admin,
            String reason,
            LocalDateTime now
    ) {
        if (status != ReturnStatus.PENDING) {
            throw new IllegalStateException(
                    "Return request is not pending"
            );
        }

        this.status = ReturnStatus.REJECTED;
        this.processedBy = admin;
        this.processedAt = now;
        this.adminReason = reason;

        // Không tạo returnDeadline.
        // Không sửa handedOverAt hoặc returnedAt.
    }

    public void expireHandover(LocalDateTime now) {
        LocalDateTime approvalTime = getApprovalTime();
        if (status != ReturnStatus.AWAITING_HANDOVER
                || approvalTime == null
                || returnDeadline == null
                || handedOverAt != null
                || returnedAt != null
                || !now.isAfter(returnDeadline)) {
            throw new IllegalStateException(
                    "Return handover cannot be expired"
            );
        }
        if (!returnDeadline.isAfter(approvalTime)) {
            throw new IllegalStateException(
                    "Invalid return handover deadline"
            );
        }
        this.status = ReturnStatus.HANDOVER_EXPIRED;
    }

    /**
     * D10b: SHIPPER ghi nhận thủ công việc người mua không bàn giao hàng trả (bàn giao thất bại).
     * Đóng yêu cầu về trạng thái kết thúc HANDOVER_EXPIRED để đơn hàng tiếp tục luồng hoàn thành/quyết toán.
     */
    public void failHandover(
            User shipper,
            String reason,
            LocalDateTime now
    ) {
        if (shipper == null || shipper.getRole() != User.Role.SHIPPER) {
            throw new IllegalStateException("Return handover failed actor must have SHIPPER role");
        }
        LocalDateTime approvalTime = getApprovalTime();
        if (status != ReturnStatus.AWAITING_HANDOVER
                || approvalTime == null
                || returnDeadline == null
                || handedOverAt != null
                || returnedAt != null) {
            throw new IllegalStateException(
                    "Return handover cannot be marked as failed"
            );
        }
        this.status = ReturnStatus.HANDOVER_EXPIRED;
        this.returnShipper = shipper;
        this.adminReason = reason;
    }

}

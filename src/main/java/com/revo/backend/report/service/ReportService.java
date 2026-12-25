package com.revo.backend.report.service;

import com.revo.backend.auth.entity.AccountRestriction;
import com.revo.backend.auth.entity.User;
import com.revo.backend.auth.repository.AccountRestrictionRepository;
import com.revo.backend.auth.repository.UserRepository;
import com.revo.backend.auth.service.AdminRestrictionService;
import com.revo.backend.common.exception.BusinessException;
import com.revo.backend.common.exception.ErrorCode;
import com.revo.backend.media.service.MediaService;
import com.revo.backend.notification.entity.Notification;
import com.revo.backend.notification.repository.NotificationRepository;
import com.revo.backend.order.entity.Order;
import com.revo.backend.order.repository.OrderRepository;
import com.revo.backend.report.dto.CreateReportRequest;
import com.revo.backend.report.dto.ReportPageResponse;
import com.revo.backend.report.dto.ReportResponse;
import com.revo.backend.report.dto.ResolveReportRequest;
import com.revo.backend.report.dto.ResolveReportResponse;
import com.revo.backend.report.entity.Report;
import com.revo.backend.report.entity.ReportResolutionAction;
import com.revo.backend.report.entity.ReportStatus;
import com.revo.backend.report.entity.ReportType;
import com.revo.backend.report.repository.ReportRepository;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ReportService {

    private static final int MAX_EVIDENCE_IMAGES = 5;
    private static final int MAX_CONTENT_LENGTH = 5000;

    private final ReportRepository reportRepository;
    private final UserRepository userRepository;
    private final OrderRepository orderRepository;
    private final AccountRestrictionRepository restrictionRepository;
    private final AdminRestrictionService restrictionService;
    private final MediaService mediaService;
    private final NotificationRepository notificationRepository;

    public ReportService(
            ReportRepository reportRepository,
            UserRepository userRepository,
            OrderRepository orderRepository,
            AccountRestrictionRepository restrictionRepository,
            AdminRestrictionService restrictionService,
            MediaService mediaService,
            NotificationRepository notificationRepository
    ) {
        this.reportRepository = reportRepository;
        this.userRepository = userRepository;
        this.orderRepository = orderRepository;
        this.restrictionRepository = restrictionRepository;
        this.restrictionService = restrictionService;
        this.mediaService = mediaService;
        this.notificationRepository = notificationRepository;
    }

    // =========================================================================
    // E01 — POST /api/v1/reports (Tạo báo cáo USER hoặc khiếu nại đơn hàng)
    // =========================================================================
    @Transactional
    public ReportResponse createReport(
            Long currentUserId,
            CreateReportRequest request
    ) {
        if (request == null) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        }

        ReportType type = parseRequiredReportType(request.type());

        // 1. Xác thực tài khoản người gửi
        User reporter = userRepository.findById(currentUserId)
                .orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHORIZED));
        if (reporter.getRole() != User.Role.USER) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
        if (!reporter.isEmailVerified()
                || reporter.getStatus() == User.Status.PENDING_VERIFICATION) {
            throw new BusinessException(ErrorCode.ACCOUNT_NOT_VERIFIED);
        }

        // 2. Chuẩn hóa nội dung, danh sách ảnh và token video tùy chọn
        String content = normalizeOptionalText(request.content(), MAX_CONTENT_LENGTH);
        List<String> rawTokens = request.evidenceUploadTokens() == null
                ? List.of()
                : request.evidenceUploadTokens();
        if (rawTokens.size() > MAX_EVIDENCE_IMAGES) {
            throw new BusinessException(ErrorCode.EVIDENCE_LIMIT_EXCEEDED);
        }
        String videoToken = trimToNull(request.evidenceVideoUploadToken());

        // 3. Kiểm tra toàn bộ nghiệp vụ cơ bản & đối tượng đích trong DB TRƯỚC khi gọi R2 headObject
        User targetUser;
        Order targetOrder = null;
        if (type == ReportType.USER_REPORT) {
            targetUser = validateAndResolveUserReportTarget(
                    reporter,
                    request,
                    content,
                    rawTokens,
                    videoToken
            );
        } else {
            OrderComplaintTarget target = validateAndResolveOrderComplaintTarget(
                    reporter,
                    request,
                    content
            );
            targetOrder = target.order();
            targetUser = target.reportedUser();
        }

        // 4. Chỉ gọi R2 xác thực token ảnh & video sau khi kiểm tra nghiệp vụ và đối tượng đích đã đạt
        List<MediaService.ReportEvidenceTicket> tickets =
                validateEvidenceTokens(rawTokens, currentUserId);
        List<String> evidenceKeys = tickets.stream()
                .map(MediaService.ReportEvidenceTicket::destinationKey)
                .toList();
        MediaService.ReportEvidenceTicket videoTicket = videoToken == null
                ? null
                : mediaService.validateReportEvidenceVideoTicket(videoToken, currentUserId);
        String evidenceVideoKey = videoTicket == null ? null : videoTicket.destinationKey();

        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC)
                .truncatedTo(ChronoUnit.MILLIS);

        Report report = type == ReportType.USER_REPORT
                ? Report.userReport(reporter, targetUser, content, evidenceKeys, evidenceVideoKey, now)
                : Report.orderComplaint(reporter, targetOrder, targetUser, content, evidenceKeys, evidenceVideoKey, now);

        // 5. Lưu vào DB (bắt lỗi UNIQUE generated column khi 2 request gửi đồng thời)
        try {
            report = reportRepository.saveAndFlush(report);
        } catch (DataIntegrityViolationException ex) {
            if (isPendingReportUniqueConflict(ex)) {
                throw new BusinessException(ErrorCode.REPORT_ALREADY_PENDING);
            }
            throw ex;
        }

        // 6. Đưa ảnh và video (nếu có) từ staging sang thư mục chính thức sau khi DB đã chấp nhận bản ghi
        for (MediaService.ReportEvidenceTicket ticket : tickets) {
            mediaService.promoteReportEvidence(ticket);
        }
        if (videoTicket != null) {
            mediaService.promoteReportEvidenceVideo(videoTicket);
        }

        // 7. Gửi thông báo trong ứng dụng tới tất cả ADMIN đang hoạt động
        boolean isOrderComplaint = type == ReportType.ORDER_COMPLAINT;
        List<User> activeAdmins = userRepository.findAllByRoleAndStatus(
                User.Role.ADMIN,
                User.Status.ACTIVE
        );
        if (!activeAdmins.isEmpty()) {
            Long reportId = report.getId();
            List<Notification> notifications = activeAdmins.stream()
                    .map(admin -> Notification.reportReceived(admin, reportId, isOrderComplaint))
                    .toList();
            notificationRepository.saveAll(notifications);
        }

        return toResponse(report, false);
    }

    private record OrderComplaintTarget(Order order, User reportedUser) {}

    private User validateAndResolveUserReportTarget(
            User reporter,
            CreateReportRequest request,
            String content,
            List<String> rawTokens,
            String videoToken
    ) {
        // Tài khoản bị hạn chế không được gửi tố cáo USER mới
        if (reporter.getStatus() != User.Status.ACTIVE) {
            throw new BusinessException(ErrorCode.ACCOUNT_RESTRICTED);
        }
        // USER_REPORT không được gắn orderId
        if (request.orderId() != null) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        }
        if (request.reportedUserId() == null || request.reportedUserId() <= 0) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        }
        if (reporter.getId().equals(request.reportedUserId())) {
            throw new BusinessException(ErrorCode.CANNOT_REPORT_SELF);
        }
        // Phải có nội dung mô tả HOẶC ít nhất 1 ảnh HOẶC 1 video chứng cứ
        if (content == null && rawTokens.isEmpty() && videoToken == null) {
            throw new BusinessException(ErrorCode.REPORT_EVIDENCE_REQUIRED);
        }

        // Khóa bản ghi người bị tố cáo để đồng bộ với luồng gỡ hạn chế E08
        User reportedUser = userRepository
                .findByIdForUpdate(request.reportedUserId())
                .orElseThrow(() -> new BusinessException(ErrorCode.REPORTED_USER_NOT_FOUND));

        // Không cho tố cáo tài khoản ADMIN hoặc tài khoản chưa xác minh email
        if (reportedUser.getRole() != User.Role.USER
                || !reportedUser.isEmailVerified()
                || reportedUser.getStatus() == User.Status.PENDING_VERIFICATION) {
            throw new BusinessException(ErrorCode.REPORTED_USER_NOT_FOUND);
        }

        if (reportRepository.existsByReporter_IdAndReportedUser_IdAndTypeAndStatus(
                reporter.getId(),
                reportedUser.getId(),
                ReportType.USER_REPORT,
                ReportStatus.PENDING
        )) {
            throw new BusinessException(ErrorCode.REPORT_ALREADY_PENDING);
        }

        return reportedUser;
    }

    private OrderComplaintTarget validateAndResolveOrderComplaintTarget(
            User reporter,
            CreateReportRequest request,
            String content
    ) {
        // ORDER_COMPLAINT bắt buộc có nội dung và orderId (cho phép cả tài khoản RESTRICTED)
        if (content == null) {
            throw new BusinessException(ErrorCode.COMPLAINT_CONTENT_REQUIRED);
        }
        if (request.orderId() == null || request.orderId() <= 0) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        }

        Order order = orderRepository.findById(request.orderId())
                .orElseThrow(() -> new BusinessException(ErrorCode.ORDER_NOT_FOUND));

        boolean isBuyer = order.getBuyer().getId().equals(reporter.getId());
        boolean isSeller = order.getSeller().getId().equals(reporter.getId());
        if (!isBuyer && !isSeller) {
            // Trả 404 để không làm lộ sự tồn tại đơn hàng của người khác
            throw new BusinessException(ErrorCode.ORDER_NOT_FOUND);
        }
        if (!isBuyer) {
            throw new BusinessException(
                    ErrorCode.FORBIDDEN,
                    "Chỉ người mua mới có quyền khiếu nại đơn hàng."
            );
        }

        // Nếu có truyền reportedUserId thì phải là bên còn lại của đơn hàng
        User reportedUser = null;
        if (request.reportedUserId() != null) {
            User counterparty = isBuyer ? order.getSeller() : order.getBuyer();
            if (!counterparty.getId().equals(request.reportedUserId())) {
                throw new BusinessException(ErrorCode.INVALID_REPORTED_USER);
            }
            reportedUser = counterparty;
        }

        if (reportRepository.existsByReporter_IdAndOrder_IdAndTypeAndStatus(
                reporter.getId(),
                order.getId(),
                ReportType.ORDER_COMPLAINT,
                ReportStatus.PENDING
        )) {
            throw new BusinessException(ErrorCode.REPORT_ALREADY_PENDING);
        }

        return new OrderComplaintTarget(order, reportedUser);
    }

    // =========================================================================
    // E02 — GET /api/v1/reports/mine (Danh sách phản ánh của chính mình)
    // =========================================================================
    @Transactional(readOnly = true)
    public ReportPageResponse getMyReports(
            Long currentUserId,
            String rawType,
            String rawStatus,
            int page,
            int size
    ) {
        User viewer = userRepository.findById(currentUserId)
                .orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHORIZED));
        if (viewer.getRole() != User.Role.USER) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }

        if (page < 0 || size < 1 || size > 100 || (long) page * size > Integer.MAX_VALUE) {
            throw new BusinessException(ErrorCode.INVALID_PAGINATION);
        }

        ReportType typeFilter = parseOptionalReportType(rawType);
        ReportStatus statusFilter = parseOptionalReportStatus(rawStatus);

        Page<Report> result = reportRepository.findMyReports(
                currentUserId,
                typeFilter,
                statusFilter,
                PageRequest.of(page, size)
        );

        List<ReportResponse> items = result.getContent()
                .stream()
                .map(r -> toResponse(r, false))
                .toList();

        return new ReportPageResponse(
                items,
                result.getNumber(),
                result.getSize(),
                result.getTotalElements(),
                result.hasNext()
        );
    }

    // =========================================================================
    // E03 — GET /api/v1/reports/{reportId} (Chi tiết phản ánh)
    // =========================================================================
    @Transactional(readOnly = true)
    public ReportResponse getReportDetail(
            Long currentUserId,
            String rawReportId
    ) {
        Long reportId = parseReportId(rawReportId);

        User viewer = userRepository.findById(currentUserId)
                .orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHORIZED));
        boolean isAdmin = viewer.getRole() == User.Role.ADMIN
                && viewer.getStatus() == User.Status.ACTIVE;

        Report report = reportRepository.findById(reportId)
                .orElseThrow(() -> new BusinessException(ErrorCode.REPORT_NOT_FOUND));

        boolean isReporter = report.getReporter().getId().equals(currentUserId);
        if (!isAdmin && !isReporter) {
            // Che sự tồn tại bản ghi đối với người không có quyền đọc
            throw new BusinessException(ErrorCode.REPORT_NOT_FOUND);
        }

        return toResponse(report, isAdmin);
    }

    // =========================================================================
    // E04 — GET /api/v1/admin/reports (Hàng đợi phản ánh của ADMIN)
    // =========================================================================
    @Transactional(readOnly = true)
    public ReportPageResponse getAdminReports(
            Long adminId,
            String rawType,
            String rawStatus,
            String rawReporterId,
            String rawReportedUserId,
            String rawOrderId,
            int page,
            int size
    ) {
        requireActiveAdmin(adminId);

        if (page < 0 || size < 1 || size > 100 || (long) page * size > Integer.MAX_VALUE) {
            throw new BusinessException(ErrorCode.INVALID_PAGINATION);
        }

        ReportType typeFilter = parseOptionalReportType(rawType);
        ReportStatus statusFilter = parseOptionalReportStatus(rawStatus);
        Long reporterId = parseOptionalPositiveId(rawReporterId);
        Long reportedUserId = parseOptionalPositiveId(rawReportedUserId);
        Long orderId = parseOptionalPositiveId(rawOrderId);

        Page<Report> result = reportRepository.findAdminReports(
                typeFilter == null ? null : typeFilter.name(),
                statusFilter == null ? null : statusFilter.name(),
                reporterId,
                reportedUserId,
                orderId,
                PageRequest.of(page, size)
        );

        List<ReportResponse> items = result.getContent()
                .stream()
                .map(r -> toResponse(r, true))
                .toList();

        return new ReportPageResponse(
                items,
                result.getNumber(),
                result.getSize(),
                result.getTotalElements(),
                result.hasNext()
        );
    }

    // =========================================================================
    // E05 — POST /api/v1/admin/reports/{reportId}/resolve (ADMIN giải quyết)
    // =========================================================================
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ResolveReportResponse resolveReport(
            Long adminId,
            String rawReportId,
            ResolveReportRequest request
    ) {
        Long reportId = parseReportId(rawReportId);
        User admin = requireActiveAdmin(adminId);

        if (request == null) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        }

        // 1. Validate kết quả (chỉ nhận IGNORE hoặc RESTRICT_USER) và lý do bắt buộc
        ReportResolutionAction action = parseResolutionAction(request.resolutionAction());
        String reason = normalizeOptionalText(request.resolutionReason(), MAX_CONTENT_LENGTH);
        if (reason == null) {
            throw new BusinessException(ErrorCode.RESOLUTION_REASON_REQUIRED);
        }

        // 2. Khóa bản ghi report để tránh 2 ADMIN giải quyết đồng thời
        Report report = reportRepository.findByIdForUpdate(reportId)
                .orElseThrow(() -> new BusinessException(ErrorCode.REPORT_NOT_FOUND));

        // 3. Xử lý idempotent nếu report đã được giải quyết trước đó
        if (report.getStatus() == ReportStatus.RESOLVED) {
            return handleAlreadyResolvedRetry(report, action, reason, request.targetUserId());
        }

        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC)
                .truncatedTo(ChronoUnit.MILLIS);

        String restrictionEffect = "NONE";
        Long restrictionId = null;

        if (action == ReportResolutionAction.RESTRICT_USER) {
            // 4. Xác định chính xác tài khoản bị hạn chế theo loại phản ánh
            Long targetUserId = resolveTargetUserIdForRestriction(
                    report,
                    request.targetUserId()
            );

            // 5. Áp dụng hạn chế + FR-040 dùng chung với E07 trong cùng transaction
            AdminRestrictionService.ReportRestrictionResult restrictionResult =
                    restrictionService.applyRestrictionFromReport(
                            admin,
                            targetUserId,
                            reportId,
                            reason,
                            now
                    );
            restrictionEffect = restrictionResult.effect();
            restrictionId = restrictionResult.restrictionId();

            // Ghi nhận dấu vết đối tượng bị hạn chế nếu khiếu nại ban đầu chưa gắn reportedUser
            if (report.getReportedUser() == null) {
                report.assignReportedUser(userRepository.getReferenceById(targetUserId));
            }
        }

        // 6. Chốt kết quả phản ánh và gửi thông báo cho người gửi
        report.resolve(action, reason, admin, now);
        reportRepository.saveAndFlush(report);

        notificationRepository.save(
                Notification.reportResolved(
                        report.getReporter(),
                        reportId,
                        report.getType() == ReportType.ORDER_COMPLAINT
                )
        );

        return new ResolveReportResponse(
                toResponse(report, true),
                restrictionEffect,
                restrictionId
        );
    }

    /**
     * Xác định ID tài khoản bị hạn chế khi ADMIN chọn RESTRICT_USER:
     * - USER_REPORT: bắt buộc khớp reportedUser đã khai báo.
     * - ORDER_COMPLAINT: bắt buộc là bên còn lại của đơn hàng.
     */
    private Long resolveTargetUserIdForRestriction(
            Report report,
            Long requestedTargetUserId
    ) {
        if (report.getType() == ReportType.USER_REPORT) {
            Long reportedId = report.getReportedUser().getId();
            if (requestedTargetUserId != null && !reportedId.equals(requestedTargetUserId)) {
                throw new BusinessException(ErrorCode.TARGET_USER_MISMATCH);
            }
            return reportedId;
        }

        // ORDER_COMPLAINT
        Order order = report.getOrder();
        Long reporterId = report.getReporter().getId();
        Long counterpartyId = order.getBuyer().getId().equals(reporterId)
                ? order.getSeller().getId()
                : order.getBuyer().getId();

        if (report.getReportedUser() != null) {
            Long reportedId = report.getReportedUser().getId();
            if (requestedTargetUserId != null && !reportedId.equals(requestedTargetUserId)) {
                throw new BusinessException(ErrorCode.TARGET_USER_MISMATCH);
            }
            if (!reportedId.equals(counterpartyId)) {
                throw new BusinessException(ErrorCode.TARGET_NOT_ORDER_PARTICIPANT);
            }
            return reportedId;
        }

        // Khiếu nại chưa chỉ định đối tượng: ADMIN bắt buộc cung cấp targetUserId là bên còn lại
        if (requestedTargetUserId == null) {
            throw new BusinessException(ErrorCode.TARGET_USER_REQUIRED);
        }
        if (!requestedTargetUserId.equals(counterpartyId)) {
            throw new BusinessException(ErrorCode.TARGET_NOT_ORDER_PARTICIPANT);
        }
        return requestedTargetUserId;
    }

    /**
     * Xử lý retry cùng payload trên report đã RESOLVED (idempotent, không nhân đôi hiệu ứng).
     */
    private ResolveReportResponse handleAlreadyResolvedRetry(
            Report report,
            ReportResolutionAction action,
            String reason,
            Long requestedTargetUserId
    ) {
        boolean sameAction = report.getResolutionAction() == action;
        boolean sameReason = Objects.equals(report.getResolutionReason(), reason);
        boolean sameTarget = true;
        if (action == ReportResolutionAction.RESTRICT_USER && requestedTargetUserId != null) {
            Long savedTargetId = report.getReportedUser() == null
                    ? null
                    : report.getReportedUser().getId();
            sameTarget = requestedTargetUserId.equals(savedTargetId);
        }

        if (!sameAction || !sameReason || !sameTarget) {
            throw new BusinessException(ErrorCode.REPORT_ALREADY_RESOLVED);
        }

        if (action == ReportResolutionAction.IGNORE) {
            return new ResolveReportResponse(toResponse(report, true), "NONE", null);
        }

        // Tra cứu lại dấu vết hạn chế đã tạo từ report này hoặc đang hiệu lực
        AccountRestriction createdFromReport =
                restrictionRepository.findByReportId(report.getId()).orElse(null);
        if (createdFromReport != null) {
            return new ResolveReportResponse(
                    toResponse(report, true),
                    "CREATED",
                    createdFromReport.getId()
            );
        }

        Long activeRestrictionId = report.getReportedUser() == null
                ? null
                : restrictionRepository
                .findByUser_IdAndReleasedAtIsNull(report.getReportedUser().getId())
                .map(AccountRestriction::getId)
                .orElse(null);

        return new ResolveReportResponse(
                toResponse(report, true),
                "ALREADY_ACTIVE",
                activeRestrictionId
        );
    }

    // =========================================================================
    // Helper methods
    // =========================================================================

    private User requireActiveAdmin(Long adminId) {
        User admin = userRepository.findById(adminId)
                .orElseThrow(() -> new BusinessException(ErrorCode.FORBIDDEN));
        if (admin.getRole() != User.Role.ADMIN
                || admin.getStatus() != User.Status.ACTIVE) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
        return admin;
    }

    private List<MediaService.ReportEvidenceTicket> validateEvidenceTokens(
            List<String> tokens,
            Long userId
    ) {
        if (tokens == null || tokens.isEmpty()) {
            return List.of();
        }
        if (tokens.size() > MAX_EVIDENCE_IMAGES) {
            throw new BusinessException(ErrorCode.EVIDENCE_LIMIT_EXCEEDED);
        }

        List<MediaService.ReportEvidenceTicket> tickets = new ArrayList<>();
        Set<String> seenDestinationKeys = new HashSet<>();

        for (String token : tokens) {
            MediaService.ReportEvidenceTicket ticket =
                    mediaService.validateReportEvidenceTicket(token, userId);
            if (!seenDestinationKeys.add(ticket.destinationKey())) {
                throw new BusinessException(ErrorCode.UPLOAD_TOKEN_INVALID);
            }
            tickets.add(ticket);
        }
        return tickets;
    }

    private ReportResponse toResponse(Report report, boolean isAdmin) {
        List<String> presignedImages = report.getEvidenceImages() == null
                ? List.of()
                : report.getEvidenceImages().stream()
                .map(mediaService::presignReportEvidenceUrl)
                .filter(Objects::nonNull)
                .toList();

        String presignedVideo = mediaService.presignReportEvidenceVideoUrl(
                report.getEvidenceVideoUrl()
        );

        // Chỉ lộ ID quản trị viên xử lý trong màn ADMIN (nhất quán với ReturnRequestService)
        Long resolvedBy = isAdmin && report.getResolvedBy() != null
                ? report.getResolvedBy().getId()
                : null;

        return new ReportResponse(
                report.getId(),
                report.getType(),
                report.getStatus(),
                report.getReporter().getId(),
                report.getReportedUser() == null ? null : report.getReportedUser().getId(),
                report.getOrder() == null ? null : report.getOrder().getId(),
                report.getContent(),
                presignedImages,
                presignedVideo,
                report.getResolutionAction(),
                report.getResolutionReason(),
                resolvedBy,
                utc(report.getCreatedAt()),
                utc(report.getResolvedAt())
        );
    }

    private static ReportType parseRequiredReportType(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new BusinessException(ErrorCode.REPORT_TYPE_INVALID);
        }
        try {
            return ReportType.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new BusinessException(ErrorCode.REPORT_TYPE_INVALID);
        }
    }

    private static ReportType parseOptionalReportType(String raw) {
        if (raw == null || raw.isBlank() || raw.trim().equalsIgnoreCase("ALL")) {
            return null;
        }
        try {
            return ReportType.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new BusinessException(ErrorCode.INVALID_FILTER);
        }
    }

    private static ReportStatus parseOptionalReportStatus(String raw) {
        if (raw == null || raw.isBlank() || raw.trim().equalsIgnoreCase("ALL")) {
            return null;
        }
        try {
            return ReportStatus.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new BusinessException(ErrorCode.INVALID_FILTER);
        }
    }

    private static ReportResolutionAction parseResolutionAction(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new BusinessException(ErrorCode.INVALID_RESOLUTION_ACTION);
        }
        try {
            return ReportResolutionAction.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new BusinessException(ErrorCode.INVALID_RESOLUTION_ACTION);
        }
    }

    private static String trimToNull(String raw) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static String normalizeOptionalText(String raw, int maxLength) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        if (trimmed.length() > maxLength) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        }
        return trimmed;
    }

    private static Long parseReportId(String raw) {
        if (raw == null || !raw.matches("[0-9]+")) {
            throw new BusinessException(ErrorCode.INVALID_REPORT_ID);
        }
        try {
            long id = Long.parseLong(raw);
            if (id > 0) {
                return id;
            }
        } catch (NumberFormatException ignored) {
        }
        throw new BusinessException(ErrorCode.INVALID_REPORT_ID);
    }

    private static Long parseOptionalPositiveId(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String value = raw.trim();
        if (!value.matches("[0-9]+")) {
            throw new BusinessException(ErrorCode.INVALID_FILTER);
        }
        try {
            long id = Long.parseLong(value);
            if (id > 0) {
                return id;
            }
        } catch (NumberFormatException ignored) {
        }
        throw new BusinessException(ErrorCode.INVALID_FILTER);
    }

    private static boolean isPendingReportUniqueConflict(
            DataIntegrityViolationException ex
    ) {
        Throwable cause = ex;
        while (cause != null) {
            if (cause instanceof SQLException sql
                    && sql.getErrorCode() == 1062
                    && sql.getMessage() != null) {
                String msg = sql.getMessage();
                if (msg.contains("uq_reports_open_user")
                        || msg.contains("uq_reports_open_order")) {
                    return true;
                }
            }
            cause = cause.getCause();
        }
        return false;
    }

    private static OffsetDateTime utc(LocalDateTime value) {
        return value == null ? null : value.atOffset(ZoneOffset.UTC);
    }
}
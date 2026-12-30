package com.revo.backend.auth.service;

import com.revo.backend.auth.dto.AdminUserPageResponse;
import com.revo.backend.auth.dto.CreateShipperRequest;
import com.revo.backend.auth.dto.UpdateShipperStatusRequest;
import com.revo.backend.auth.entity.User;
import com.revo.backend.auth.repository.RefreshTokenRepository;
import com.revo.backend.auth.repository.UserRepository;
import com.revo.backend.common.exception.BusinessException;
import com.revo.backend.common.exception.ErrorCode;
import com.revo.backend.order.entity.OrderStatus;
import com.revo.backend.order.entity.ReturnStatus;
import com.revo.backend.order.repository.OrderRepository;
import com.revo.backend.order.repository.ReturnRequestRepository;
import jakarta.mail.internet.AddressException;
import jakarta.mail.internet.InternetAddress;
import jakarta.persistence.EntityManager;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Quản lý tài khoản nhân viên vận chuyển (SHIPPER) bởi ADMIN ACTIVE.
 */
@Service
public class AdminShipperService {

    private static final Pattern EMAIL_PATTERN =
            Pattern.compile("^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$");
    private static final Pattern PHONE_PATTERN =
            Pattern.compile("^(?:0[0-9]{9}|\\+84[0-9]{9})$");

    private final UserRepository userRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final OrderRepository orderRepository;
    private final ReturnRequestRepository returnRequestRepository;
    private final PasswordEncoder passwordEncoder;
    private final EntityManager entityManager;

    public AdminShipperService(
            UserRepository userRepository,
            RefreshTokenRepository refreshTokenRepository,
            OrderRepository orderRepository,
            ReturnRequestRepository returnRequestRepository,
            PasswordEncoder passwordEncoder,
            EntityManager entityManager
    ) {
        this.userRepository = userRepository;
        this.refreshTokenRepository = refreshTokenRepository;
        this.orderRepository = orderRepository;
        this.returnRequestRepository = returnRequestRepository;
        this.passwordEncoder = passwordEncoder;
        this.entityManager = entityManager;
    }

    @Transactional
    public AdminUserPageResponse.AdminUserItem createShipper(
            Long adminId,
            CreateShipperRequest request
    ) {
        requireActiveAdmin(adminId);

        if (request == null
                || request.fullName() == null
                || request.email() == null
                || request.phone() == null
                || request.password() == null) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        }

        String fullName = request.fullName().strip();
        String email = request.email().strip().toLowerCase(Locale.ROOT);
        String phone = request.phone().strip();
        String password = request.password();

        if (fullName.isEmpty() || fullName.length() > 120
                || !isValidEmail(email)
                || !PHONE_PATTERN.matcher(phone).matches()
                || password.length() < 8
                || password.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        }

        if (userRepository.existsByEmail(email) || userRepository.existsByPhone(phone)) {
            throw new BusinessException(ErrorCode.CONTACT_ALREADY_USED);
        }

        User shipper = User.createShipper(
                fullName,
                email,
                phone,
                passwordEncoder.encode(password)
        );

        try {
            shipper = userRepository.saveAndFlush(shipper);
        } catch (DataIntegrityViolationException ex) {
            if (isContactConflict(ex)) {
                throw new BusinessException(ErrorCode.CONTACT_ALREADY_USED);
            }
            throw ex;
        }

        if (entityManager != null) {
            entityManager.refresh(shipper);
        }

        return toShipperItem(shipper);
    }

    @Transactional
    public AdminUserPageResponse.AdminUserItem updateShipperStatus(
            Long adminId,
            String rawUserId,
            UpdateShipperStatusRequest request
    ) {
        requireActiveAdmin(adminId);

        Long shipperId = parseUserId(rawUserId);
        if (request == null || request.status() == null || request.status().isBlank()) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        }

        User.Status desiredStatus;
        try {
            desiredStatus = User.Status.valueOf(request.status().trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        }

        if (desiredStatus != User.Status.ACTIVE && desiredStatus != User.Status.RESTRICTED) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        }

        User target = userRepository.findByIdForUpdate(shipperId)
                .orElseThrow(() -> new BusinessException(ErrorCode.USER_NOT_FOUND));

        if (target.getRole() != User.Role.SHIPPER) {
            throw new BusinessException(ErrorCode.USER_NOT_FOUND);
        }

        if (target.getStatus() == desiredStatus) {
            return toShipperItem(target);
        }

        if (desiredStatus == User.Status.RESTRICTED) {
            boolean hasActiveOrders = orderRepository.existsByShipper_IdAndStatus(
                    shipperId,
                    OrderStatus.IN_TRANSIT
            );
            boolean hasActiveReturns = returnRequestRepository.existsByReturnShipper_IdAndStatus(
                    shipperId,
                    ReturnStatus.RETURNING
            );
            if (hasActiveOrders || hasActiveReturns) {
                throw new BusinessException(ErrorCode.SHIPPER_HAS_ACTIVE_TASKS);
            }

            target.updateShipperStatus(User.Status.RESTRICTED);
            userRepository.saveAndFlush(target);

            LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
            refreshTokenRepository.revokeAllActiveByUserId(shipperId, now);
        } else {
            target.updateShipperStatus(User.Status.ACTIVE);
            userRepository.saveAndFlush(target);
        }

        if (entityManager != null) {
            entityManager.refresh(target);
        }

        return toShipperItem(target);
    }

    private void requireActiveAdmin(Long adminId) {
        if (adminId == null) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
        User admin = userRepository.findById(adminId)
                .orElseThrow(() -> new BusinessException(ErrorCode.FORBIDDEN));
        if (admin.getRole() != User.Role.ADMIN || admin.getStatus() != User.Status.ACTIVE) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
    }

    private static Long parseUserId(String raw) {
        if (raw == null || !raw.matches("[0-9]+")) {
            throw new BusinessException(ErrorCode.INVALID_USER_ID);
        }
        try {
            long id = Long.parseLong(raw);
            if (id > 0) {
                return id;
            }
        } catch (NumberFormatException ignored) {
            // Chuyển thành lỗi chuẩn bên dưới.
        }
        throw new BusinessException(ErrorCode.INVALID_USER_ID);
    }

    private static boolean isValidEmail(String email) {
        if (email == null || email.length() > 254 || !EMAIL_PATTERN.matcher(email).matches()) {
            return false;
        }
        try {
            InternetAddress address = new InternetAddress(email, true);
            return email.equalsIgnoreCase(address.getAddress());
        } catch (AddressException ex) {
            return false;
        }
    }

    private static boolean isContactConflict(DataIntegrityViolationException ex) {
        Throwable cause = ex;
        while (cause != null) {
            if (cause instanceof java.sql.SQLException sqlEx && sqlEx.getErrorCode() == 1062) {
                return true;
            }
            String message = cause.getMessage();
            if (message != null && (message.contains("uq_users_email") || message.contains("uq_users_phone"))) {
                return true;
            }
            cause = cause.getCause();
        }
        return false;
    }

    private static AdminUserPageResponse.AdminUserItem toShipperItem(User shipper) {
        return new AdminUserPageResponse.AdminUserItem(
                shipper.getId(),
                shipper.getRole(),
                shipper.getStatus(),
                shipper.getFullName(),
                shipper.getEmail(),
                shipper.getPhone(),
                shipper.isEmailVerified(),
                shipper.isPhoneVerified(),
                shipper.getAvatarUrl(),
                shipper.getProvince(),
                shipper.getWard(),
                utc(shipper.getCreatedAt()),
                utc(shipper.getUpdatedAt()),
                null,
                new AdminUserPageResponse.ModerationSummary(0L, 0L, 0L, 0L, 0L, 0L, 0L),
                false,
                false
        );
    }

    private static OffsetDateTime utc(LocalDateTime value) {
        return value == null ? null : value.atOffset(ZoneOffset.UTC);
    }
}

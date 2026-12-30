package com.revo.backend.auth.service;

import com.revo.backend.auth.dto.*;
import com.revo.backend.auth.entity.OtpCode;
import com.revo.backend.auth.entity.RefreshToken;
import com.revo.backend.auth.entity.User;
import com.revo.backend.auth.repository.OtpCodeRepository;
import com.revo.backend.auth.repository.RefreshTokenRepository;
import com.revo.backend.auth.repository.UserRepository;
import com.revo.backend.chat.ws.ChatWebSocketHandler;
import com.revo.backend.common.exception.BusinessException;
import com.revo.backend.common.exception.ErrorCode;
import com.revo.backend.common.util.ContactMaskingUtils;
import com.revo.backend.location.entity.ServiceWard;
import com.revo.backend.location.service.LocationService;
import com.revo.backend.order.repository.OrderRepository;

import jakarta.mail.internet.AddressException;
import jakarta.mail.internet.InternetAddress;
import jakarta.persistence.EntityManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.interceptor.TransactionAspectSupport;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import tools.jackson.databind.JsonNode;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.*;
import java.util.Locale;
import java.util.regex.Pattern;


@Service
public class AuthService {

    private static final Pattern EMAIL_PATTERN =
            Pattern.compile("^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$");

    private static final Logger log =
            LoggerFactory.getLogger(AuthService.class);

    private static final Pattern PHONE_PATTERN =
            Pattern.compile("^(?:0[0-9]{9}|\\+84[0-9]{9})$");

    private static final String FORGOT_PASSWORD_MESSAGE =
            "Hệ thống đã gửi mã xác minh tới %s. ";



    private final UserRepository userRepository;
    private final OtpCodeRepository otpCodeRepository;
    private final PasswordEncoder passwordEncoder;
    private final EmailOtpSender emailOtpSender;
    private final SmsOtpSender smsOtpSender;
    private final EntityManager entityManager;

    private final SecureRandom secureRandom = new SecureRandom();

    private final TokenService tokenService;

    private final String dummyPasswordHash;

    private static final class LoginFailedException
            extends BusinessException {

        private LoginFailedException(ErrorCode errorCode) {
            super(errorCode);
        }
    }

    private final RefreshTokenRepository refreshTokenRepository;
    private final ChatWebSocketHandler chatWebSocketHandler;
    private final LocationService locationService;
    private final OrderRepository orderRepository;

    public AuthService(
            UserRepository userRepository,
            OtpCodeRepository otpCodeRepository,
            PasswordEncoder passwordEncoder,
            EmailOtpSender emailOtpSender,
            SmsOtpSender smsOtpSender,
            TokenService tokenService,
            RefreshTokenRepository refreshTokenRepository,
            EntityManager entityManager,
            ChatWebSocketHandler chatWebSocketHandler,
            LocationService locationService,
            OrderRepository orderRepository
    ) {
        this.userRepository = userRepository;
        this.otpCodeRepository = otpCodeRepository;
        this.passwordEncoder = passwordEncoder;
        this.emailOtpSender = emailOtpSender;
        this.smsOtpSender = smsOtpSender;
        this.tokenService = tokenService;

        this.dummyPasswordHash = passwordEncoder.encode(
                "dummy-password-for-missing-user"
        );
        this.refreshTokenRepository = refreshTokenRepository;

        this.entityManager = entityManager;
        this.chatWebSocketHandler = chatWebSocketHandler;
        this.locationService = locationService;
        this.orderRepository = orderRepository;
    }

    @Transactional
    public RegisterResponse register(RegisterRequest request) {

        // Chưa có nhà cung cấp SMS: không báo đăng ký thành công.
        if (!"EMAIL".equals(request.contactType())) {
            throw new BusinessException(
                    ErrorCode.OTP_DELIVERY_UNAVAILABLE
            );
        }

        String email = request.contact()
                .strip()
                .toLowerCase(Locale.ROOT);

        String fullName = request.fullName().strip();

        if (!isValidEmail(email)) {
            throw new BusinessException(
                    ErrorCode.VALIDATION_ERROR
            );
        }

        // BCrypt chỉ xử lý tối đa 72 byte dữ liệu đầu vào.
        if (request.password()
                .getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new BusinessException(
                    ErrorCode.VALIDATION_ERROR
            );
        }

        if (userRepository.existsByEmail(email)) {
            throw new BusinessException(
                    ErrorCode.CONTACT_ALREADY_USED
            );
        }

        String passwordHash =
                passwordEncoder.encode(request.password());

        User user = new User(
                fullName,
                email,
                null,
                passwordHash
        );

        try {
            userRepository.saveAndFlush(user);
        } catch (DataIntegrityViolationException ex) {

            String cause = ex.getMostSpecificCause().getMessage();

            if (cause != null
                    && cause.contains("uq_users_email")) {
                throw new BusinessException(
                        ErrorCode.CONTACT_ALREADY_USED
                );
            }

            throw ex;
        }

        // Sinh OTP 6 chữ số bằng SecureRandom.
        String otp = String.format(
                Locale.ROOT,
                "%06d",
                secureRandom.nextInt(1_000_000)
        );

        String otpHash = passwordEncoder.encode(otp);

        LocalDateTime expiresAt =
                LocalDateTime.now(ZoneOffset.UTC).plusMinutes(5);

        OtpCode otpCode = new OtpCode(
                user,
                email,
                otpHash,
                expiresAt
        );

        otpCodeRepository.saveAndFlush(otpCode);

        // Chỉ trả thành công nếu SMTP đã tiếp nhận email.
        emailOtpSender.send(email, otp);

        String maskedEmail = email.charAt(0)
                + "***"
                + email.substring(email.indexOf('@'));

        return new RegisterResponse(
                user.getId(),
                user.getStatus().name(),
                new RegisterResponse.Verification(
                        "EMAIL",
                        maskedEmail,
                        300,
                        60
                )
        );
    }


    @Transactional(noRollbackFor = OtpAttemptException.class)
    public VerifyRegistrationResponse verifyRegistration(
            VerifyRegistrationRequest request
    ) {
        User user = userRepository
                .findByIdForUpdate(request.userId())
                .orElseThrow(() ->
                        new BusinessException(ErrorCode.OTP_INVALID)
                );

        if (user.getStatus() != User.Status.PENDING_VERIFICATION) {
            throw new BusinessException(
                    ErrorCode.ACCOUNT_ALREADY_VERIFIED
            );
        }

        OtpCode otpCode = otpCodeRepository
                .findFirstByUser_IdAndPurposeOrderByIdDesc(
                        user.getId(),
                        "REGISTER"
                )
                .orElseThrow(() ->
                        new BusinessException(ErrorCode.OTP_INVALID)
                );

        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);

        if (otpCode.getConsumedAt() != null) {
            throw new BusinessException(
                    ErrorCode.OTP_ALREADY_USED
            );
        }

        if (!now.isBefore(otpCode.getExpiresAt())) {
            throw new BusinessException(
                    ErrorCode.OTP_EXPIRED
            );
        }

        if (otpCode.getFailedAttempts() >= 5) {
            throw new BusinessException(
                    ErrorCode.OTP_ATTEMPTS_EXCEEDED
            );
        }

        String target = otpCode.getTargetOtp();
        if (!target.equals(user.getEmail())) {
            throw new BusinessException(
                    ErrorCode.OTP_INVALID
            );
        }
        if (!passwordEncoder.matches(
                request.otp(),
                otpCode.getCodeHash()
        )) {
            otpCode.incrementFailedAttempts();
            ErrorCode errorCode =
                    otpCode.getFailedAttempts() >= 5
                            ? ErrorCode.OTP_ATTEMPTS_EXCEEDED
                            : ErrorCode.OTP_INVALID;
            throw new OtpAttemptException(errorCode);
        }
        otpCode.markConsumed(now);
        user.activateWithEmail();
        return new VerifyRegistrationResponse(
                true,
                user.getStatus().name()
        );
    }
    private static final class OtpAttemptException
            extends BusinessException {

        private OtpAttemptException(ErrorCode errorCode) {
            super(errorCode);
        }
    }


    @Transactional
    public ResendRegistrationResponse resendRegistration(
            ResendRegistrationRequest request
    ) {
        // 1. Khóa User để tránh gửi lại và xác minh đồng thời.
        User user = userRepository
                .findByIdForUpdate(request.userId())
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.ACCOUNT_NOT_FOUND
                ));

        // Không làm lộ sự tồn tại userId thuộc ADMIN qua endpoint đăng ký công khai
        if (user.getRole() != User.Role.USER) {
            throw new BusinessException(ErrorCode.ACCOUNT_NOT_FOUND);
        }

        // 2. Chỉ tài khoản chưa xác minh mới được gửi lại.
        if (user.getStatus() != User.Status.PENDING_VERIFICATION) {
            throw new BusinessException(
                    ErrorCode.ACCOUNT_ALREADY_VERIFIED
            );
        }

        // 3. Lấy OTP REGISTER gần nhất.
        OtpCode previousOtp = otpCodeRepository
                .findFirstByUser_IdAndPurposeOrderByIdDesc(
                        user.getId(),
                        "REGISTER"
                )
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.OTP_INVALID
                ));

        // 4. Kiểm tra thời gian chờ 60 giây.
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);

        LocalDateTime nextAllowedAt =
                previousOtp.getLastSentAt().plusSeconds(60);

        if (now.isBefore(nextAllowedAt)) {
            throw new BusinessException(
                    ErrorCode.OTP_RESEND_TOO_SOON
            );
        }

        // 5. Chỉ gửi tới email đã đăng ký.
        String email = user.getEmail();

        if (email == null
                || !email.equals(previousOtp.getTargetOtp())) {
            throw new BusinessException(
                    ErrorCode.OTP_DELIVERY_UNAVAILABLE
            );
        }

        // 6. Sinh OTP mới.
        String otp = String.format(
                Locale.ROOT,
                "%06d",
                secureRandom.nextInt(1_000_000)
        );

        String otpHash = passwordEncoder.encode(otp);

        OtpCode newOtp = new OtpCode(
                user,
                email,
                otpHash,
                now.plusMinutes(5)
        );

        // 7. Vô hiệu hóa OTP cũ.
        if (previousOtp.getConsumedAt() == null) {
            previousOtp.markConsumed(now);
        }

        // 8. Lưu OTP mới.
        otpCodeRepository.saveAndFlush(newOtp);

        // 9. Gửi email đến đúng liên hệ đã đăng ký.
        emailOtpSender.send(email, otp);

        // 10. Tạo response, không trả OTP thô.
        String maskedEmail = email.charAt(0)
                + "***"
                + email.substring(email.indexOf('@'));

        return new ResendRegistrationResponse(
                new RegisterResponse.Verification(
                        "EMAIL",
                        maskedEmail,
                        300,
                        60
                )
        );
    }


    @Transactional(noRollbackFor = LoginFailedException.class)
    public AuthSessionResponse login(LoginRequest request) {

        // 1. Chuẩn hóa thông tin đăng nhập.
        String login = request.login().strip();
        boolean isEmailLogin = login.contains("@");

        if (isEmailLogin) {
            login = login.toLowerCase(Locale.ROOT);
        }

        Instant now = Instant.now();

        // 2. Tìm và khóa bản ghi User.
        User user = (
                isEmailLogin
                        ? userRepository.findByEmailForUpdate(login)
                        : userRepository.findByPhoneForUpdate(login)
        ).orElse(null);

        // Chặn đăng nhập bằng SĐT chưa xác minh mà không tiết lộ sự tồn tại tài khoản.
        if (!isEmailLogin && user != null && !user.isPhoneVerified()) {
            passwordEncoder.matches(request.password(), dummyPasswordHash);
            throw new BusinessException(
                    ErrorCode.INVALID_CREDENTIALS
            );
        }

        // 3. Kiểm tra tài khoản có đang bị khóa không.
        if (user != null && user.isLoginLocked(now)) {
            throw new BusinessException(
                    ErrorCode.LOGIN_TEMPORARILY_LOCKED
            );
        }

        // 4. Kiểm tra mật khẩu bằng BCrypt.
        // Vẫn thực hiện phép kiểm tra với dummy hash
        // nếu không tồn tại tài khoản.
        String storedHash = user == null
                ? dummyPasswordHash
                : user.getPasswordHash();

        boolean passwordMatches = passwordEncoder.matches(
                request.password(),
                storedHash
        );

        // 5. Đăng nhập thất bại.
        if (user == null || !passwordMatches) {

            if (user != null) {
                boolean lockedNow = user.recordFailedLogin(now);

                ErrorCode errorCode = lockedNow
                        ? ErrorCode.LOGIN_TEMPORARILY_LOCKED
                        : ErrorCode.INVALID_CREDENTIALS;

                // Exception này cho phép commit bộ đếm.
                throw new LoginFailedException(errorCode);
            }

            throw new BusinessException(
                    ErrorCode.INVALID_CREDENTIALS
            );
        }

        // 6. Mật khẩu đúng nhưng chưa xác minh OTP hoặc tài khoản nội bộ (ADMIN/SHIPPER) bị khóa.
        if (user.getStatus() == User.Status.PENDING_VERIFICATION) {
            throw new BusinessException(
                    ErrorCode.ACCOUNT_NOT_VERIFIED
            );
        }
        if ((user.getRole() == User.Role.SHIPPER || user.getRole() == User.Role.ADMIN)
                && user.getStatus() != User.Status.ACTIVE) {
            throw new BusinessException(
                    ErrorCode.ACCOUNT_RESTRICTED
            );
        }

        // 7. Tạo phiên đăng nhập.
        AuthSessionResponse response = tokenService.createSession(user);

        // 8. Xóa lịch sử nhập sai sau khi đăng nhập thành công.
        user.clearLoginFailures();

        return response;
    }


    @Transactional
    public AuthSessionResponse refresh(RefreshTokenRequest request) {

        // 1. Hash token nhận từ client.
        String tokenHash = tokenService.hashRefreshToken(
                request.refreshToken()
        );

        // 2. Tìm ID phiên dựa trên hash hiện tại.
        Long sessionId = refreshTokenRepository
                .findIdByTokenHash(tokenHash)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.REFRESH_TOKEN_INVALID
                ));

        // 3. Khóa phiên và đọc lại trạng thái mới nhất.
        RefreshToken session = refreshTokenRepository
                .findByIdForUpdate(sessionId)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.REFRESH_TOKEN_INVALID
                ));

        // 4. Kiểm tra phiên đã bị thu hồi.
        if (session.getRevokedAt() != null) {
            throw new BusinessException(
                    ErrorCode.SESSION_REVOKED
            );
        }

        // 5. Kiểm tra thời hạn refresh token.
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);

        if (!session.getExpiresAt().isAfter(now)) {
            throw new BusinessException(
                    ErrorCode.REFRESH_TOKEN_EXPIRED
            );
        }

        // 6. Tài khoản chưa xác minh hoặc ADMIN/SHIPPER bị khóa không được refresh.
        User user = session.getUser();

        if (user.getStatus() == User.Status.PENDING_VERIFICATION) {
            throw new BusinessException(
                    ErrorCode.REFRESH_TOKEN_INVALID
            );
        }
        if ((user.getRole() == User.Role.SHIPPER || user.getRole() == User.Role.ADMIN)
                && user.getStatus() != User.Status.ACTIVE) {
            throw new BusinessException(
                    ErrorCode.SESSION_REVOKED
            );
        }

        // 7. Kiểm tra lại hash sau khi lấy khóa.
        if (!session.getTokenHash().equals(tokenHash)) {
            throw new BusinessException(
                    ErrorCode.REFRESH_TOKEN_ALREADY_ROTATED
            );
        }

        // 8. Xoay vòng token trên cùng phiên.
        return tokenService.rotateSession(session);
    }


    @Transactional
    public void logout(Long userId, Long sessionId) {

        // 1. Tìm và khóa phiên cần đăng xuất.
        RefreshToken session = refreshTokenRepository
                .findByIdForUpdate(sessionId)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.UNAUTHORIZED
                ));

        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);

        // 2. Kiểm tra phiên thuộc đúng người dùng.
        if (!session.getUser().getId().equals(userId)) {
            throw new BusinessException(
                    ErrorCode.UNAUTHORIZED
            );
        }

        // 3. Không cho đăng xuất phiên đã thu hồi.
        if (session.getRevokedAt() != null) {
            throw new BusinessException(
                    ErrorCode.UNAUTHORIZED
            );
        }

        // 4. Không chấp nhận phiên hết hạn.
        if (!session.getExpiresAt().isAfter(now)) {
            throw new BusinessException(
                    ErrorCode.UNAUTHORIZED
            );
        }

        // 5. Đánh dấu thu hồi phiên và đóng WebSocket của đúng sid sau khi commit.
        session.revoke(now);
        runAfterCommit(() -> chatWebSocketHandler.disconnectSession(userId, sessionId));
    }



    @Transactional
    public ForgotPasswordResponse forgotPassword(
            ForgotPasswordRequest request
    ) {
        String login = request.login().strip();

        ForgotPasswordResponse response =
                new ForgotPasswordResponse(
                        FORGOT_PASSWORD_MESSAGE.formatted(request.login().strip())
                );

        // Hiện chỉ hỗ trợ gửi OTP qua email.
        // Số điện thoại hợp lệ vẫn nhận phản hồi trung tính.
        if (!login.contains("@")) {
            if (!PHONE_PATTERN.matcher(login).matches()) {
                throw new BusinessException(
                        ErrorCode.VALIDATION_ERROR
                );
            }

            return response;
        }

        String email = login.toLowerCase(Locale.ROOT);

        if (!isValidEmail(email)) {
            throw new BusinessException(
                    ErrorCode.VALIDATION_ERROR
            );
        }

        // Khóa User để tránh tạo nhiều OTP đồng thời.
        User user = userRepository
                .findByEmailForUpdate(email)
                .orElse(null);

        // Không tiết lộ tài khoản có tồn tại hay không.
        if (user == null || !user.isEmailVerified()) {
            return response;
        }

        LocalDateTime now =
                LocalDateTime.now(ZoneOffset.UTC);

        OtpCode previousOtp = otpCodeRepository
                .findFirstByUser_IdAndPurposeOrderByIdDesc(
                        user.getId(),
                        "PASSWORD_RESET"
                )
                .orElse(null);

        // Giới hạn gửi lại tối thiểu 60 giây.
        // Không trả 429 riêng cho tài khoản có thật,
        // vì có thể làm lộ sự tồn tại của tài khoản.
        if (previousOtp != null
                && previousOtp.getLastSentAt() != null
                && now.isBefore(
                previousOtp.getLastSentAt().plusSeconds(60)
        )) {
            return response;
        }

        String otp = String.format(
                Locale.ROOT,
                "%06d",
                secureRandom.nextInt(1_000_000)
        );

        String otpHash = passwordEncoder.encode(otp);

        // OTP cũ không còn được sử dụng sau khi cấp mã mới.
        if (previousOtp != null
                && previousOtp.getConsumedAt() == null) {
            previousOtp.markConsumed(now);
        }

        OtpCode newOtp = new OtpCode(
                user,
                email,
                "PASSWORD_RESET",
                otpHash,
                now.plusMinutes(5)
        );

        otpCodeRepository.saveAndFlush(newOtp);

        try {
            emailOtpSender.sendPasswordReset(email, otp);
        } catch (BusinessException ex) {
            if (ex.getErrorCode()
                    != ErrorCode.OTP_DELIVERY_UNAVAILABLE) {
                throw ex;
            }

            // SMTP thất bại: không lưu OTP mới,
            // đồng thời giữ OTP cũ nếu còn hợp lệ.
            TransactionAspectSupport
                    .currentTransactionStatus()
                    .setRollbackOnly();

            log.warn(
                    "Password reset OTP email delivery unavailable."
            );
        }

        return response;
    }


    @Transactional(noRollbackFor = OtpAttemptException.class)
    public void resetPassword(ResetPasswordRequest request) {

        String login = request.login().strip();
        if (request.newPassword()
                .getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new BusinessException(
                    ErrorCode.VALIDATION_ERROR
            );
        }
        if (!login.contains("@")) {
            passwordEncoder.matches(
                    request.otp(),
                    dummyPasswordHash
            );
            throw new BusinessException(
                    ErrorCode.OTP_INVALID_OR_EXPIRED
            );
        }
        String email = login.toLowerCase(Locale.ROOT);
        User user = userRepository
                .findByEmailForUpdate(email)
                .orElse(null);
        if (user == null
                || !user.isEmailVerified()
                || user.getEmail() == null) {
            passwordEncoder.matches(
                    request.otp(),
                    dummyPasswordHash
            );
            throw new BusinessException(
                    ErrorCode.OTP_INVALID_OR_EXPIRED
            );
        }
        String target = user.getEmail();

        // 4. Lấy OTP PASSWORD_RESET mới nhất.
        OtpCode otpCode = otpCodeRepository
                .findFirstByUser_IdAndPurposeOrderByIdDesc(
                        user.getId(),
                        "PASSWORD_RESET"
                )
                .orElse(null);

        // 5. Kiểm tra OTP có đúng đích và chưa sử dụng.
        if (otpCode == null
                || !target.equals(otpCode.getTargetOtp())
                || otpCode.getConsumedAt() != null) {

            passwordEncoder.matches(
                    request.otp(),
                    dummyPasswordHash
            );

            throw new BusinessException(
                    ErrorCode.OTP_INVALID_OR_EXPIRED
            );
        }

        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);

        // 6. Kiểm tra thời gian hết hạn.
        if (!now.isBefore(otpCode.getExpiresAt())) {
            throw new BusinessException(
                    ErrorCode.OTP_INVALID_OR_EXPIRED
            );
        }

        // 7. Kiểm tra giới hạn nhập sai.
        if (otpCode.getFailedAttempts() >= 5) {
            throw new BusinessException(
                    ErrorCode.OTP_ATTEMPTS_EXCEEDED
            );
        }

        // 8. Đối chiếu OTP với hash đã lưu.
        if (!passwordEncoder.matches(
                request.otp(),
                otpCode.getCodeHash()
        )) {
            otpCode.incrementFailedAttempts();

            ErrorCode errorCode =
                    otpCode.getFailedAttempts() >= 5
                            ? ErrorCode.OTP_ATTEMPTS_EXCEEDED
                            : ErrorCode.OTP_INVALID_OR_EXPIRED;

            throw new OtpAttemptException(errorCode);
        }

        // 9. Mã hóa và cập nhật mật khẩu mới.
        String newPasswordHash = passwordEncoder.encode(
                request.newPassword()
        );

        user.changePasswordHash(newPasswordHash);
        // Xóa trạng thái khóa đăng nhập tạm thời sau khi đặt lại mật khẩu thành công.
        user.clearLoginFailures();

        // 10. Đánh dấu OTP đã sử dụng.
        otpCode.markConsumed(now);

        // 11. Thu hồi tất cả phiên của tài khoản và đóng toàn bộ WebSocket sau khi commit.
        Long targetUserId = user.getId();
        refreshTokenRepository.revokeAllActiveByUserId(
                targetUserId,
                now
        );
        runAfterCommit(() -> chatWebSocketHandler.disconnectAllUserSessions(targetUserId));
    }


    @Transactional
    public void changePassword(
            Long userId,
            ChangePasswordRequest request
    ) {
        // Khóa User để tránh cập nhật mật khẩu đồng thời.
        User user = userRepository
                .findByIdForUpdate(userId)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.UNAUTHORIZED
                ));

        if (user.getStatus() == User.Status.RESTRICTED) {
            throw new BusinessException(
                    ErrorCode.ACCOUNT_RESTRICTED
            );
        }

        // Kiểm tra mật khẩu hiện tại.
        if (!passwordEncoder.matches(
                request.currentPassword(),
                user.getPasswordHash()
        )) {
            throw new BusinessException(
                    ErrorCode.CURRENT_PASSWORD_INCORRECT
            );
        }

        // BCrypt giới hạn đầu vào tối đa 72 byte UTF-8.
        String newPassword = request.newPassword();

        if (newPassword
                .getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new BusinessException(
                    ErrorCode.VALIDATION_ERROR
            );
        }


        // Không cho phép sử dụng lại mật khẩu hiện tại.
        if (passwordEncoder.matches(
                newPassword,
                user.getPasswordHash()
        )) {
            throw new BusinessException(
                    ErrorCode.NEW_PASSWORD_SAME_AS_CURRENT
            );
        }

        // Lưu hash mới, không lưu mật khẩu thô.
        String newPasswordHash =
                passwordEncoder.encode(newPassword);


        user.updatePasswordHash(newPasswordHash);
        // Xóa trạng thái khóa đăng nhập tạm thời sau khi đổi mật khẩu thành công.
        user.clearLoginFailures();

        // Thu hồi tất cả phiên, gồm phiên hiện tại.
        LocalDateTime now =
                LocalDateTime.now(ZoneOffset.UTC);

        refreshTokenRepository.revokeAllActiveByUserId(
                userId,
                now
        );
        // Đóng toàn bộ WebSocket của tài khoản sau khi thu hồi phiên thành công.
        runAfterCommit(() -> chatWebSocketHandler.disconnectAllUserSessions(userId));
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

    private static void runAfterCommit(Runnable action) {
        Runnable safeAction = () -> {
            try {
                action.run();
            } catch (RuntimeException ex) {
                log.warn("Post-commit WebSocket disconnect failed", ex);
            }
        };
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(
                    new TransactionSynchronization() {
                        @Override
                        public void afterCommit() {
                            safeAction.run();
                        }
                    }
            );
        } else {
            safeAction.run();
        }
    }

    @Transactional(readOnly = true)
    public PrivateUserResponse getMyProfile(Long userId) {

        User user = userRepository.findById(userId)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.UNAUTHORIZED
                ));

        return new PrivateUserResponse(
                user.getId(),
                user.getRole().name(),
                user.getStatus().name(),
                user.getFullName(),
                user.getEmail(),
                user.getPhone(),
                user.isEmailVerified(),
                user.isPhoneVerified(),
                user.getAvatarUrl(),
                user.getAddressLine(),
                user.getProvince(),
                user.getWard(),
                user.getCreatedAt().atOffset(ZoneOffset.UTC),
                user.getUpdatedAt().atOffset(ZoneOffset.UTC)
        );
    }

    // A12: Gửi OTP xác minh SĐT (không ghi users.phone cho tới khi xác minh thành công ở A13).
    @Transactional
    public SendPhoneOtpResponse sendPhoneOtp(
            Long userId,
            SendPhoneOtpRequest request
    ) {
        User user = userRepository
                .findByIdForUpdate(userId)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.UNAUTHORIZED
                ));

        if (user.getStatus() == User.Status.RESTRICTED) {
            throw new BusinessException(
                    ErrorCode.ACCOUNT_RESTRICTED
            );
        }

        if (user.getRole() != User.Role.USER) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }

        if (!user.isEmailVerified()
                || user.getStatus() == User.Status.PENDING_VERIFICATION) {
            throw new BusinessException(
                    ErrorCode.ACCOUNT_NOT_VERIFIED
            );
        }

        if (user.getStatus() == User.Status.RESTRICTED) {
            throw new BusinessException(
                    ErrorCode.ACCOUNT_RESTRICTED
            );
        }

        if (request == null || request.phone() == null) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        }

        String phone = request.phone().strip();
        if (!PHONE_PATTERN.matcher(phone).matches()) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        }

        if (phone.equals(user.getPhone()) && user.isPhoneVerified()) {
            throw new BusinessException(
                    ErrorCode.PHONE_ALREADY_VERIFIED
            );
        }

        if (userRepository.existsByPhoneAndIdNot(phone, userId)) {
            throw new BusinessException(
                    ErrorCode.CONTACT_ALREADY_USED,
                    "Số điện thoại đã được sử dụng."
            );
        }

        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);

        OtpCode previousOtp = otpCodeRepository
                .findFirstByUser_IdAndPurposeOrderByIdDesc(
                        userId,
                        "PHONE_VERIFY"
                )
                .orElse(null);

        if (previousOtp != null
                && previousOtp.getLastSentAt() != null
                && now.isBefore(previousOtp.getLastSentAt().plusSeconds(60))) {
            throw new BusinessException(
                    ErrorCode.OTP_RESEND_TOO_SOON
            );
        }

        if (previousOtp != null && previousOtp.getConsumedAt() == null) {
            previousOtp.markConsumed(now);
        }

        String otp = String.format(
                Locale.ROOT,
                "%06d",
                secureRandom.nextInt(1_000_000)
        );
        String otpHash = passwordEncoder.encode(otp);

        OtpCode newOtp = new OtpCode(
                user,
                phone,
                "PHONE_VERIFY",
                otpHash,
                now.plusMinutes(5)
        );
        otpCodeRepository.saveAndFlush(newOtp);
        entityManager.refresh(newOtp);

        // Chỉ trả thành công khi cổng SMS đã tiếp nhận yêu cầu gửi mã OTP.
        smsOtpSender.sendPhoneVerification(phone, otp);

        return new SendPhoneOtpResponse(
                new RegisterResponse.Verification(
                        "SMS",
                        ContactMaskingUtils.maskPhone(phone),
                        300,
                        60
                )
        );
    }

    // A13: Xác minh OTP và gắn SĐT đã xác minh cho tài khoản.
    @Transactional(noRollbackFor = OtpAttemptException.class)
    public PrivateUserResponse verifyPhoneOtp(
            Long userId,
            VerifyPhoneOtpRequest request
    ) {
        User user = userRepository
                .findByIdForUpdate(userId)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.UNAUTHORIZED
                ));

        if (user.getStatus() == User.Status.RESTRICTED) {
            throw new BusinessException(
                    ErrorCode.ACCOUNT_RESTRICTED
            );
        }

        if (user.getRole() != User.Role.USER) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }

        if (!user.isEmailVerified()
                || user.getStatus() == User.Status.PENDING_VERIFICATION) {
            throw new BusinessException(
                    ErrorCode.ACCOUNT_NOT_VERIFIED
            );
        }

        if (user.getStatus() == User.Status.RESTRICTED) {
            throw new BusinessException(
                    ErrorCode.ACCOUNT_RESTRICTED
            );
        }

        if (request == null || request.phone() == null || request.otp() == null) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        }

        String phone = request.phone().strip();
        if (!PHONE_PATTERN.matcher(phone).matches()) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        }

        OtpCode otpCode = otpCodeRepository
                .findFirstByUser_IdAndPurposeOrderByIdDesc(
                        userId,
                        "PHONE_VERIFY"
                )
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.OTP_INVALID
                ));

        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);

        if (otpCode.getConsumedAt() != null) {
            throw new BusinessException(
                    ErrorCode.OTP_ALREADY_USED
            );
        }

        if (!now.isBefore(otpCode.getExpiresAt())) {
            throw new BusinessException(
                    ErrorCode.OTP_EXPIRED
            );
        }

        if (otpCode.getFailedAttempts() >= 5) {
            throw new BusinessException(
                    ErrorCode.OTP_ATTEMPTS_EXCEEDED
            );
        }

        if (!phone.equals(otpCode.getTargetOtp())) {
            throw new BusinessException(
                    ErrorCode.OTP_INVALID
            );
        }

        if (!passwordEncoder.matches(request.otp(), otpCode.getCodeHash())) {
            otpCode.incrementFailedAttempts();
            otpCodeRepository.saveAndFlush(otpCode);
            ErrorCode errorCode = otpCode.getFailedAttempts() >= 5
                    ? ErrorCode.OTP_ATTEMPTS_EXCEEDED
                    : ErrorCode.OTP_INVALID;
            throw new OtpAttemptException(errorCode);
        }

        // Kiểm tra lại xung đột SĐT ngay trước khi ghi để chống chiếm dụng SĐT đồng thời.
        if (userRepository.existsByPhoneAndIdNot(phone, userId)) {
            throw new BusinessException(
                    ErrorCode.CONTACT_ALREADY_USED,
                    "Số điện thoại đã được sử dụng."
            );
        }

        otpCode.markConsumed(now);
        user.verifyPhone(phone);

        try {
            userRepository.saveAndFlush(user);
        } catch (DataIntegrityViolationException ex) {
            if (isPhoneUniqueConflict(ex)) {
                throw new BusinessException(
                        ErrorCode.CONTACT_ALREADY_USED,
                        "Số điện thoại đã được sử dụng."
                );
            }
            throw ex;
        }

        entityManager.refresh(user);
        return getMyProfile(userId);
    }


    @Transactional
    public PrivateUserResponse updateMyProfile(
            Long userId,
            JsonNode patch
    ) {
        if (patch == null
                || !patch.isObject()
                || patch.size() == 0) {
            throw new BusinessException(
                    ErrorCode.VALIDATION_ERROR
            );
        }


        // Khóa sửa trực tiếp trường phone tại A11: SĐT chỉ được cập nhật qua luồng OTP A12–A13.
        String[] allowedFields = {
                "fullName",
                "avatarUrl",
                "addressLine",
                "province",
                "ward"
        };


        int recognizedFields = 0;

        for (String field : allowedFields) {
            if (patch.has(field)) {
                recognizedFields++;
            }
        }

        // Chặn các trường không thuộc whitelist.
        if (recognizedFields != patch.size()) {
            throw new BusinessException(
                    ErrorCode.VALIDATION_ERROR
            );
        }

        User user = userRepository
                .findByIdForUpdate(userId)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.UNAUTHORIZED
                ));

        if (user.getStatus() == User.Status.RESTRICTED) {
            throw new BusinessException(
                    ErrorCode.ACCOUNT_RESTRICTED
            );
        }

        if (patch.has("fullName")) {
            JsonNode nameNode = patch.get("fullName");

            if (!nameNode.isTextual()) {
                throw new BusinessException(
                        ErrorCode.VALIDATION_ERROR
                );
            }

            String fullName = nameNode.textValue().strip();

            if (fullName.isEmpty()
                    || fullName.length() > 120) {
                throw new BusinessException(
                        ErrorCode.VALIDATION_ERROR
                );
            }

            user.updateFullName(fullName);
        }

        if (patch.has("addressLine")) {
            user.updateAddressLine(
                    parseProfileText(
                            patch.get("addressLine"), 255
                    )
            );
        }

        // Chỉ kiểm tra địa giới khi JSON patch có chứa province hoặc ward.
        boolean hasProvincePatch = patch.has("province");
        boolean hasWardPatch = patch.has("ward");
        if (hasProvincePatch || hasWardPatch) {
            String effectiveProvince = hasProvincePatch
                    ? parseProfileText(patch.get("province"), 100)
                    : user.getProvince();
            String effectiveWard = hasWardPatch
                    ? parseProfileText(patch.get("ward"), 100)
                    : user.getWard();

            if (effectiveProvince == null && effectiveWard == null) {
                user.updateProvince(null);
                user.updateWard(null);
            } else if (effectiveProvince == null || effectiveWard == null) {
                throw new BusinessException(ErrorCode.VALIDATION_ERROR);
            } else {
                ServiceWard canonicalWard = locationService.requireActiveWard(
                        effectiveProvince,
                        effectiveWard
                );
                user.updateProvince(canonicalWard.getProvince());
                user.updateWard(canonicalWard.getName());
            }
        }

        if (patch.has("avatarUrl")) {
            JsonNode avatarNode = patch.get("avatarUrl");

            if (avatarNode.isNull()) {
                user.clearAvatar();

            } else if (!avatarNode.isTextual()
                    || !avatarNode.textValue().equals(
                    user.getAvatarUrl()
            )) {

                // Không nhận URL ảnh mới tùy ý.
                // Luồng upload avatar cần triển khai riêng.
                throw new BusinessException(
                        ErrorCode.VALIDATION_ERROR
                );
            }
        }

        try {
            userRepository.saveAndFlush(user);
        } catch (DataIntegrityViolationException ex) {
            if (isPhoneUniqueConflict(ex)) {
                throw new BusinessException(
                        ErrorCode.CONTACT_ALREADY_USED
                );
            }
            throw ex;
        }

        // Đọc lại các giá trị do database cập nhật.
        entityManager.refresh(user);

        // Tái sử dụng response của A10.
        return getMyProfile(userId);
    }

    /**
     * Nhận diện xung đột ràng buộc UNIQUE số điện thoại (MySQL error 1062 / uq_users_phone).
     */
    private static boolean isPhoneUniqueConflict(DataIntegrityViolationException ex) {
        Throwable cause = ex;
        while (cause != null) {
            if (cause instanceof java.sql.SQLException sqlEx && sqlEx.getErrorCode() == 1062) {
                String msg = sqlEx.getMessage();
                if (msg == null || msg.contains("uq_users_phone") || msg.contains("phone")) {
                    return true;
                }
            }
            String message = cause.getMessage();
            if (message != null && message.contains("uq_users_phone")) {
                return true;
            }
            cause = cause.getCause();
        }
        return false;
    }

    private String parseProfileText(
            JsonNode node,
            int maxLength
    ) {
        if (node.isNull()) {
            return null;
        }

        if (!node.isTextual()) {
            throw new BusinessException(
                    ErrorCode.VALIDATION_ERROR
            );
        }

        String value = node.textValue().strip();

        if (value.isEmpty()
                || value.length() > maxLength) {
            throw new BusinessException(
                    ErrorCode.VALIDATION_ERROR
            );
        }

        return value;
    }

    @Transactional(readOnly = true)
    public PublicUserProfileResponse getPublicProfile(
            Long userId
    ) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.USER_NOT_FOUND
                ));

        // Chỉ công khai hồ sơ USER đã kích hoạt.
        if (user.getRole() != User.Role.USER
                || user.getStatus()
                == User.Status.PENDING_VERIFICATION) {
            throw new BusinessException(
                    ErrorCode.USER_NOT_FOUND
            );
        }

        OrderRepository.UserReputationCounts counts =
                orderRepository.findUserReputationCounts(user.getId());

        PublicUserProfileResponse.ReputationSummary reputation =
                PublicUserProfileResponse.ReputationSummary.fromCounts(
                        counts.completedSalesCount(),
                        counts.returnedSalesCount(),
                        counts.sellerFaultCanceledCount(),
                        counts.completedPurchasesCount(),
                        counts.deliveryFailedCount(),
                        counts.buyerFaultCanceledCount()
                );

        return new PublicUserProfileResponse(
                user.getId(),
                user.getFullName(),
                user.getAvatarUrl(),
                user.getCreatedAt().atOffset(ZoneOffset.UTC),
                reputation,
                user.getStatus().name(),
                user.getStatus() == User.Status.RESTRICTED
        );
    }


}

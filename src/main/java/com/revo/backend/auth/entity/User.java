
package com.revo.backend.auth.entity;

import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "users")
public class User {

    public enum Role {
        USER, ADMIN, SHIPPER
    }

    public enum Status {
        PENDING_VERIFICATION, ACTIVE, RESTRICTED
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private Role role = Role.USER;

    @Column(name = "full_name", nullable = false, length = 120)
    private String fullName;

    @Column(length = 254)
    private String email;

    @Column(length = 20)
    private String phone;

    @Column(name = "password_hash", nullable = false, length = 255)
    private String passwordHash;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private Status status = Status.PENDING_VERIFICATION;

    @Column(name = "email_verified", nullable = false)
    private boolean emailVerified = false;

    @Column(name = "phone_verified", nullable = false)
    private boolean phoneVerified = false;



    @JdbcTypeCode(SqlTypes.JSON)
    @Column(
            name = "login_failed_at",
            nullable = false,
            columnDefinition = "json"
    )
    private List<String> loginFailedAt = new ArrayList<>();

    @Column(name = "login_locked_until")
    private LocalDateTime loginLockedUntil;

    @Column(name = "avatar_url", length = 2048)
    private String avatarUrl;


    @Column(name = "address_line", length = 255)
    private String addressLine;

    @Column(name = "province", length = 100)
    private String province;

    @Column(name = "ward", length = 100)
    private String ward;

    @Column(name = "created_at", insertable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", insertable = false, updatable = false)
    private LocalDateTime updatedAt;


    protected User() {
    }

    public User(
            String fullName,
            String email,
            String phone,
            String passwordHash
    ) {
        this.fullName = fullName;
        this.email = email;
        this.phone = phone;
        this.passwordHash = passwordHash;
    }

    /**
     * Chỉ ADMIN tạo tài khoản SHIPPER nội bộ; mặc định kích hoạt sẵn và đã xác minh thông tin liên hệ.
     */
    public static User createShipper(
            String fullName,
            String email,
            String phone,
            String passwordHash
    ) {
        User user = new User(fullName, email, phone, passwordHash);
        user.role = Role.SHIPPER;
        user.status = Status.ACTIVE;
        user.emailVerified = true;
        user.phoneVerified = true;
        return user;
    }

    public String getAvatarUrl() {
        return avatarUrl;
    }

    public Long getId() {
        return id;
    }

    public Status getStatus() {
        return status;
    }

    public String getEmail() {
        return email;
    }

    public String getPhone() {
        return phone;
    }

    public Role getRole() {
        return role;
    }

    public String getFullName() {
        return fullName;
    }

    public String getPasswordHash() {
        return passwordHash;
    }

    public boolean isEmailVerified() {
        return emailVerified;
    }

    public boolean isPhoneVerified() {
        return phoneVerified;
    }

    public boolean hasVerifiedPhone() {
        return phone != null && !phone.isBlank() && phoneVerified;
    }



    public String getAddressLine() {
        return addressLine;
    }

    public String getProvince() {
        return province;
    }

    public String getWard() {
        return ward;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public LocalDateTime getUpdatedAt() {
        return updatedAt;
    }


    public void activateWithEmail() {
        this.emailVerified = true;
        this.status = Status.ACTIVE;
    }


    public boolean isLoginLocked(Instant now) {
        if (loginLockedUntil == null) {
            return false;
        }

        Instant lockedUntil =
                loginLockedUntil.toInstant(ZoneOffset.UTC);

        return now.isBefore(lockedUntil);
    }


    public boolean recordFailedLogin(Instant now) {

        Instant windowStart = now.minus(15, ChronoUnit.MINUTES);

        List<String> recentFailures = new ArrayList<>();

        for (String timestamp : loginFailedAt) {
            Instant failedAt = Instant.parse(timestamp);

            if (failedAt.isAfter(windowStart)) {
                recentFailures.add(timestamp);
            }
        }

        recentFailures.add(now.toString());

        this.loginFailedAt = recentFailures;

        if (recentFailures.size() >= 5) {
            this.loginLockedUntil = LocalDateTime.ofInstant(
                    now.plus(15, ChronoUnit.MINUTES),
                    ZoneOffset.UTC
            );

            return true;
        }

        this.loginLockedUntil = null;
        return false;
    }

    public void clearLoginFailures() {
        this.loginFailedAt = new ArrayList<>();
        this.loginLockedUntil = null;
    }

    public void changePasswordHash(String newPasswordHash) {
        this.passwordHash = newPasswordHash;
    }


    public void updatePasswordHash(String newPasswordHash) {
        this.passwordHash = newPasswordHash;
    }


    public void updateFullName(String fullName) {
        this.fullName = fullName;
    }

    public void updateAddressLine(String addressLine) {
        this.addressLine = addressLine;
    }

    public void updateProvince(String province) {
        this.province = province;
    }

    public void updateWard(String ward) {
        this.ward = ward;
    }

    public void clearAvatar() {
        this.avatarUrl = null;
    }


    /**
     * Chỉ được gọi sau khi xác minh OTP SĐT thành công ở A13 để bảo đảm SĐT không bị ghi khi chưa xác minh.
     */
    public void verifyPhone(String phone) {
        this.phone = phone;
        this.phoneVerified = true;
    }

    public void restrict() {
        if (role != Role.USER || status != Status.ACTIVE) {
            throw new IllegalStateException(
                    "Only active USER accounts can be restricted"
            );
        }

        this.status = Status.RESTRICTED;
    }

    public void releaseRestriction() {
        if (role != Role.USER
                || status != Status.RESTRICTED) {
            throw new IllegalStateException(
                    "User is not currently restricted"
            );
        }

        this.status = Status.ACTIVE;
    }

    public void updateShipperStatus(Status newStatus) {
        if (role != Role.SHIPPER
                || (newStatus != Status.ACTIVE && newStatus != Status.RESTRICTED)) {
            throw new IllegalStateException(
                    "Only SHIPPER accounts can switch between ACTIVE and RESTRICTED"
            );
        }
        this.status = newStatus;
    }


}

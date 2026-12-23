package com.revo.backend.auth.service;

import com.revo.backend.auth.dto.AdminUserPageResponse;
import com.revo.backend.auth.dto.AuthSessionResponse;
import com.revo.backend.auth.dto.LoginRequest;
import com.revo.backend.auth.entity.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@Transactional
class AdminUserListIntegrationTest {

    @Autowired
    private WebApplicationContext webApplicationContext;

    @Autowired
    private AdminUserService adminUserService;

    @Autowired
    private AuthService authService;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JdbcTemplate jdbc;

    private MockMvc mockMvc;

    @BeforeEach
    void setUpMockMvc() {
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .build();
    }

    @Test
    void enforcesHttpSecurityAndValidationAndNeverExposesPasswordHash() throws Exception {
        String tag = randomTag();
        String rawPass = "Password123!";
        String hash = passwordEncoder.encode(rawPass);

        String adminEmail = "e13_adm_" + tag + "@test.local";
        String userEmail = "e13_usr_" + tag + "@test.local";

        insertUser("ADMIN", "ACTIVE", 1, 1, "Quản Trị " + tag, adminEmail, uniquePhone("091"), hash);
        Long targetId = insertUser("USER", "ACTIVE", 1, 1, "Người Dùng " + tag, userEmail, uniquePhone("092"), hash);

        // 1. Chưa đăng nhập -> 401 UNAUTHORIZED
        mockMvc.perform(get("/api/v1/admin/users"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("UNAUTHORIZED"));

        // 2. USER thường -> 403 FORBIDDEN
        AuthSessionResponse userSession = authService.login(new LoginRequest(userEmail, rawPass));
        mockMvc.perform(get("/api/v1/admin/users")
                        .header("Authorization", "Bearer " + userSession.accessToken()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("FORBIDDEN"));

        // 3. ADMIN ACTIVE tìm đúng user qua ID -> 200 OK và tuyệt đối không lộ passwordHash
        AuthSessionResponse adminSession = authService.login(new LoginRequest(adminEmail, rawPass));
        mockMvc.perform(get("/api/v1/admin/users")
                        .param("q", String.valueOf(targetId))
                        .header("Authorization", "Bearer " + adminSession.accessToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].id").value(targetId))
                .andExpect(jsonPath("$.items[0].email").value(userEmail))
                .andExpect(jsonPath("$.items[0].canRestrict").value(true))
                .andExpect(jsonPath("$.items[0].canReleaseRestriction").value(false))
                .andExpect(jsonPath("$.items[0].passwordHash").doesNotExist())
                .andExpect(jsonPath("$.items[0].loginFailedAt").doesNotExist());

        // 4. Lỗi tham số qua HTTP -> đúng mã lỗi chuẩn
        mockMvc.perform(get("/api/v1/admin/users")
                        .param("status", "UNKNOWN_STATUS")
                        .header("Authorization", "Bearer " + adminSession.accessToken()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("INVALID_STATUS_FILTER"));

        mockMvc.perform(get("/api/v1/admin/users")
                        .param("page", "abc")
                        .header("Authorization", "Bearer " + adminSession.accessToken()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("INVALID_PAGINATION"));

        mockMvc.perform(get("/api/v1/admin/users")
                        .param("hasPendingReports", "not_a_bool")
                        .header("Authorization", "Bearer " + adminSession.accessToken()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("INVALID_FILTER"));

        // 5. Đảm bảo kiểm tra lọc role=ADMIN hoạt động qua HTTP
        mockMvc.perform(get("/api/v1/admin/users")
                        .param("q", tag)
                        .param("role", "ADMIN")
                        .header("Authorization", "Bearer " + adminSession.accessToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[*].email", hasItem(adminEmail)))
                .andExpect(jsonPath("$.items[*].email", not(hasItem(userEmail))));
    }

    @Test
    void searchesFiltersAndHydratesModerationSignalsAccuratelyOnRealMySql() {
        String tag = randomTag();
        String hash = "$2a$10$dummyhashdummyhashdummyhashdummyhashdummyhashdummyha";
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MILLIS);

        Long adminId = insertUser("ADMIN", "ACTIVE", 1, 1, "Admin " + tag, "a_" + tag + "@test.local", uniquePhone("093"), hash);
        Long reporterId = insertUser("USER", "ACTIVE", 1, 1, "Reporter " + tag, "rep_" + tag + "@test.local", uniquePhone("094"), hash);

        String activePhone = uniquePhone("095");
        Long activeUserId = insertUser("USER", "ACTIVE", 1, 1, "Nguyễn Minh Khôi " + tag, "khoi_" + tag + "@test.local", activePhone, hash);

        Long restrictedReleasableId = insertUser("USER", "RESTRICTED", 1, 0, "Trần Bảo Anh " + tag, "anh_" + tag + "@test.local", null, hash);
        Long restrictedBlockedId = insertUser("USER", "RESTRICTED", 1, 1, "Lê Quốc Hùng " + tag, "hung_" + tag + "@test.local", uniquePhone("096"), hash);
        Long pendingVerifyId = insertUser("USER", "PENDING_VERIFICATION", 0, 0, "Chưa Xác Minh " + tag, "pend_" + tag + "@test.local", null, hash);
        Long literalPercentUserId = insertUser("USER", "ACTIVE", 1, 0, "Shop 100% Zin " + tag, "pct_" + tag + "@test.local", null, hash);

        Long categoryId = insertCategory("Cat " + tag);

        // Tin đăng cho activeUserId: 1 AVAILABLE công khai, 1 bị ADMIN ẩn, 1 đã xóa mềm (không được tính)
        insertListing(activeUserId, categoryId, "AVAILABLE", 0, 0);
        insertListing(activeUserId, categoryId, "AVAILABLE", 1, 0);
        insertListing(activeUserId, categoryId, "AVAILABLE", 0, 1);

        // Hạn chế cho restrictedReleasableId: 1 lần lịch sử đã gỡ + 1 lần đang hiệu lực
        insertRestriction(restrictedReleasableId, null, "Vi phạm cũ", adminId, now.minusDays(5), adminId, now.minusDays(3), "Đã khắc phục");
        Long activeRestrictionId = insertRestriction(restrictedReleasableId, null, "Vi phạm hiện tại", adminId, now.minusDays(1), null, null, null);

        // Báo cáo cho restrictedReleasableId: 1 USER_REPORT đã RESOLVED + 1 ORDER_COMPLAINT đang PENDING
        // -> pendingUserReportsCount = 0, pendingReportsCount = 1, totalReportsAgainstCount = 2, canReleaseRestriction = true (vì ORDER_COMPLAINT không chặn E08)
        insertUserReport(reporterId, restrictedReleasableId, "RESOLVED", adminId, now.minusDays(2));
        Long orderId = insertOrderForComplaint(categoryId, restrictedReleasableId, reporterId, now.minusDays(1));
        insertOrderComplaint(reporterId, restrictedReleasableId, orderId, "PENDING");

        // Hạn chế & báo cáo cho restrictedBlockedId: 1 hạn chế hiệu lực + 1 USER_REPORT đang PENDING
        // -> pendingUserReportsCount = 1, canReleaseRestriction = false (bị chặn bởi E08)
        insertRestriction(restrictedBlockedId, null, "Bị tố cáo lừa đảo", adminId, now.minusHours(4), null, null, null);
        insertUserReport(reporterId, restrictedBlockedId, "PENDING", null, null);

        // 1. Tìm toàn bộ tài khoản gắn tag -> thấy đủ 7 tài khoản (cả ADMIN, ACTIVE, RESTRICTED, PENDING_VERIFICATION)
        AdminUserPageResponse allTagPage = adminUserService.getUsers(adminId, tag, "ALL", "ALL", null, null, null, 0, 50);
        assertEquals(7L, allTagPage.totalElements());
        assertEquals(7, allTagPage.items().size());
        assertFalse(allTagPage.hasNext());

        // Kiểm tra từng tài khoản chi tiết
        AdminUserPageResponse.AdminUserItem activeItem = findItem(allTagPage, activeUserId);
        assertEquals(User.Role.USER, activeItem.role());
        assertEquals(User.Status.ACTIVE, activeItem.status());
        assertTrue(activeItem.emailVerified());
        assertTrue(activeItem.phoneVerified());
        assertNull(activeItem.activeRestriction());
        assertEquals(2L, activeItem.moderation().totalListingsCount());
        assertEquals(1L, activeItem.moderation().activeListingsCount());
        assertEquals(1L, activeItem.moderation().adminHiddenListingsCount());
        assertTrue(activeItem.canRestrict());
        assertFalse(activeItem.canReleaseRestriction());

        AdminUserPageResponse.AdminUserItem releasableItem = findItem(allTagPage, restrictedReleasableId);
        assertNotNull(releasableItem.activeRestriction());
        assertEquals(activeRestrictionId, releasableItem.activeRestriction().restrictionId());
        assertEquals("Vi phạm hiện tại", releasableItem.activeRestriction().reason());
        assertEquals(adminId, releasableItem.activeRestriction().restrictedBy());
        assertEquals(0L, releasableItem.moderation().pendingUserReportsCount());
        assertEquals(1L, releasableItem.moderation().pendingReportsCount());
        assertEquals(2L, releasableItem.moderation().totalReportsAgainstCount());
        assertEquals(2L, releasableItem.moderation().totalRestrictionsCount());
        assertFalse(releasableItem.canRestrict());
        assertTrue(releasableItem.canReleaseRestriction());

        AdminUserPageResponse.AdminUserItem blockedItem = findItem(allTagPage, restrictedBlockedId);
        assertNotNull(blockedItem.activeRestriction());
        assertEquals(1L, blockedItem.moderation().pendingUserReportsCount());
        assertEquals(1L, blockedItem.moderation().pendingReportsCount());
        assertEquals(1L, blockedItem.moderation().totalReportsAgainstCount());
        assertFalse(blockedItem.canRestrict());
        assertFalse(blockedItem.canReleaseRestriction());

        AdminUserPageResponse.AdminUserItem pendingItem = findItem(allTagPage, pendingVerifyId);
        assertFalse(pendingItem.canRestrict());
        assertFalse(pendingItem.canReleaseRestriction());

        AdminUserPageResponse.AdminUserItem adminItem = findItem(allTagPage, adminId);
        assertFalse(adminItem.canRestrict());
        assertFalse(adminItem.canReleaseRestriction());

        // 2. Tìm kiếm q theo họ tên không phân biệt hoa thường, email, SĐT và ID chính xác
        assertEquals(List.of(activeUserId),
                adminUserService.getUsers(adminId, "minh khôi " + tag, null, null, null, null, null, 0, 20)
                        .items().stream().map(AdminUserPageResponse.AdminUserItem::id).toList());
        assertEquals(List.of(activeUserId),
                adminUserService.getUsers(adminId, "KHOI_" + tag, null, null, null, null, null, 0, 20)
                        .items().stream().map(AdminUserPageResponse.AdminUserItem::id).toList());
        assertEquals(List.of(activeUserId),
                adminUserService.getUsers(adminId, activePhone, null, null, null, null, null, 0, 20)
                        .items().stream().map(AdminUserPageResponse.AdminUserItem::id).toList());
        List<Long> byIdIds = adminUserService
                .getUsers(adminId, String.valueOf(restrictedBlockedId), null, null, null, null, null, 0, 20)
                .items().stream().map(AdminUserPageResponse.AdminUserItem::id).toList();
        assertTrue(byIdIds.contains(restrictedBlockedId));
        assertEquals(restrictedBlockedId, byIdIds.get(0));
        assertFalse(byIdIds.contains(activeUserId));

        // 3. Escape ký tự LIKE đặc biệt '%' (chỉ khớp đúng user có ký tự '100%')
        AdminUserPageResponse escapedLikePage = adminUserService.getUsers(
                adminId, "100% Zin " + tag, null, null, null, null, null, 0, 20
        );
        assertEquals(List.of(literalPercentUserId),
                escapedLikePage.items().stream().map(AdminUserPageResponse.AdminUserItem::id).toList());

        // 4. Lọc kết hợp: status=RESTRICTED, emailVerified=false, phoneVerified=false, hasPendingReports=true/false
        AdminUserPageResponse restrictedOnly = adminUserService.getUsers(adminId, tag, "RESTRICTED", "USER", null, null, null, 0, 20);
        assertEquals(2L, restrictedOnly.totalElements());

        AdminUserPageResponse unverifiedEmail = adminUserService.getUsers(adminId, tag, null, "USER", "false", null, null, 0, 20);
        assertEquals(List.of(pendingVerifyId),
                unverifiedEmail.items().stream().map(AdminUserPageResponse.AdminUserItem::id).toList());

        AdminUserPageResponse unverifiedPhone = adminUserService.getUsers(adminId, tag, "ACTIVE", "USER", "true", "false", null, 0, 20);
        assertEquals(List.of(literalPercentUserId),
                unverifiedPhone.items().stream().map(AdminUserPageResponse.AdminUserItem::id).toList());

        AdminUserPageResponse withPendingReports = adminUserService.getUsers(adminId, tag, null, null, null, null, "true", 0, 20);
        assertEquals(2L, withPendingReports.totalElements());
        assertTrue(withPendingReports.items().stream().anyMatch(i -> i.id().equals(restrictedReleasableId)));
        assertTrue(withPendingReports.items().stream().anyMatch(i -> i.id().equals(restrictedBlockedId)));

        AdminUserPageResponse withoutPendingReports = adminUserService.getUsers(adminId, tag, null, null, null, null, "false", 0, 20);
        assertEquals(5L, withoutPendingReports.totalElements());

        // 5. Phân trang size=2 trên tập 7 tài khoản
        AdminUserPageResponse page0 = adminUserService.getUsers(adminId, tag, null, null, null, null, null, 0, 2);
        assertEquals(2, page0.items().size());
        assertEquals(7L, page0.totalElements());
        assertTrue(page0.hasNext());

        AdminUserPageResponse page3 = adminUserService.getUsers(adminId, tag, null, null, null, null, null, 3, 2);
        assertEquals(1, page3.items().size());
        assertFalse(page3.hasNext());
    }

    private static AdminUserPageResponse.AdminUserItem findItem(AdminUserPageResponse page, Long userId) {
        return page.items().stream()
                .filter(item -> item.id().equals(userId))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Missing userId in page: " + userId));
    }

    private static String randomTag() {
        return UUID.randomUUID().toString().replace("-", "").substring(0, 10);
    }

    private static String uniquePhone(String prefix3) {
        int random7 = Math.abs(UUID.randomUUID().hashCode()) % 10_000_000;
        return prefix3 + String.format("%07d", random7);
    }

    private Long insertUser(
            String role,
            String status,
            int emailVerified,
            int phoneVerified,
            String fullName,
            String email,
            String phone,
            String passwordHash
    ) {
        KeyHolder kh = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO users (role, full_name, email, phone, password_hash, status, email_verified, phone_verified, " +
                            "address_line, province, ward, login_failed_at) " +
                            "VALUES (?, ?, ?, ?, ?, ?, ?, ?, '100 Lê Lợi', 'Thành phố Hồ Chí Minh', 'Phường Bến Thành', JSON_ARRAY())",
                    Statement.RETURN_GENERATED_KEYS
            );
            ps.setString(1, role);
            ps.setString(2, fullName);
            ps.setString(3, email);
            if (phone != null) ps.setString(4, phone); else ps.setNull(4, java.sql.Types.VARCHAR);
            ps.setString(5, passwordHash);
            ps.setString(6, status);
            ps.setInt(7, emailVerified);
            ps.setInt(8, phoneVerified);
            return ps;
        }, kh);
        return kh.getKey().longValue();
    }

    private Long insertCategory(String name) {
        KeyHolder kh = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO categories (name, status) VALUES (?, 'ACTIVE')",
                    Statement.RETURN_GENERATED_KEYS
            );
            ps.setString(1, name);
            return ps;
        }, kh);
        return kh.getKey().longValue();
    }

    private Long insertListing(Long sellerId, Long categoryId, String status, int adminHidden, int deleted) {
        KeyHolder kh = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO product_listings (seller_id, category_id, title, description, listed_price, item_condition, " +
                            "condition_grade, warranty_type, has_defects, allow_negotiation, province, ward, status, is_admin_hidden, is_deleted) " +
                            "VALUES (?, ?, 'Sản phẩm test', 'Mô tả test', 500000, 'USED', 'GOOD', 'NONE', 0, 1, " +
                            "'Thành phố Hồ Chí Minh', 'Phường Bến Thành', ?, ?, ?)",
                    Statement.RETURN_GENERATED_KEYS
            );
            ps.setLong(1, sellerId);
            ps.setLong(2, categoryId);
            ps.setString(3, status);
            ps.setInt(4, adminHidden);
            ps.setInt(5, deleted);
            return ps;
        }, kh);
        return kh.getKey().longValue();
    }

    private Long insertRestriction(
            Long userId,
            Long reportId,
            String reason,
            Long restrictedBy,
            LocalDateTime restrictedAt,
            Long releasedBy,
            LocalDateTime releasedAt,
            String releaseReason
    ) {
        KeyHolder kh = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO account_restrictions (user_id, report_id, reason, restricted_by, restricted_at, " +
                            "released_by, released_at, release_reason) VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
                    Statement.RETURN_GENERATED_KEYS
            );
            ps.setLong(1, userId);
            if (reportId != null) ps.setLong(2, reportId); else ps.setNull(2, java.sql.Types.BIGINT);
            ps.setString(3, reason);
            ps.setLong(4, restrictedBy);
            ps.setTimestamp(5, Timestamp.valueOf(restrictedAt));
            if (releasedBy != null) ps.setLong(6, releasedBy); else ps.setNull(6, java.sql.Types.BIGINT);
            if (releasedAt != null) ps.setTimestamp(7, Timestamp.valueOf(releasedAt)); else ps.setNull(7, java.sql.Types.TIMESTAMP);
            if (releaseReason != null) ps.setString(8, releaseReason); else ps.setNull(8, java.sql.Types.VARCHAR);
            return ps;
        }, kh);
        return kh.getKey().longValue();
    }

    private void insertUserReport(
            Long reporterId,
            Long reportedUserId,
            String status,
            Long resolvedBy,
            LocalDateTime resolvedAt
    ) {
        boolean resolved = "RESOLVED".equals(status);
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO reports (reporter_id, reported_user_id, order_id, type, content, evidence_images, status, " +
                            "resolution_action, resolution_reason, resolved_by, resolved_at) " +
                            "VALUES (?, ?, NULL, 'USER_REPORT', 'Báo cáo hành vi vi phạm', JSON_ARRAY(), ?, ?, ?, ?, ?)"
            );
            ps.setLong(1, reporterId);
            ps.setLong(2, reportedUserId);
            ps.setString(3, status);
            if (resolved) {
                ps.setString(4, "NO_ACTION");
                ps.setString(5, "Đã kiểm tra và lưu hồ sơ");
                ps.setLong(6, resolvedBy);
                ps.setTimestamp(7, Timestamp.valueOf(resolvedAt));
            } else {
                ps.setNull(4, java.sql.Types.VARCHAR);
                ps.setNull(5, java.sql.Types.VARCHAR);
                ps.setNull(6, java.sql.Types.BIGINT);
                ps.setNull(7, java.sql.Types.TIMESTAMP);
            }
            return ps;
        });
    }

    private Long insertOrderForComplaint(Long categoryId, Long sellerId, Long buyerId, LocalDateTime base) {
        Long listingId = insertListing(sellerId, categoryId, "SOLD", 0, 0);

        KeyHolder prKh = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO purchase_requests (listing_id, buyer_id, offered_price, shipping_fee, recipient_name, recipient_phone, " +
                            "delivery_address_line, delivery_province, delivery_ward, status, created_at, expires_at, payment_method) " +
                            "VALUES (?, ?, 500000, 25000, 'Test', '0912345678', '10 Lê Lợi', 'Thành phố Hồ Chí Minh', 'Phường Bến Thành', 'ACCEPTED', ?, ?, 'COD')",
                    Statement.RETURN_GENERATED_KEYS
            );
            ps.setLong(1, listingId);
            ps.setLong(2, buyerId);
            ps.setTimestamp(3, Timestamp.valueOf(base));
            ps.setTimestamp(4, Timestamp.valueOf(base.plusHours(48)));
            return ps;
        }, prKh);
        Long prId = prKh.getKey().longValue();

        KeyHolder orderKh = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO orders (purchase_request_id, listing_id, buyer_id, seller_id, transaction_price, shipping_fee, " +
                            "platform_fee_rate, platform_fee_amount, seller_payout_amount, recipient_name, delivery_ward, delivery_province, " +
                            "delivery_address_line, recipient_phone, status, cod_status, cod_amount, picked_up_at, delivered_at, delivered_recorded_at, " +
                            "completed_at, cod_collected_at, shipping_history, created_at, updated_at, payment_method) " +
                            "VALUES (?, ?, ?, ?, 500000, 25000, 5.00, 25000, 475000, 'Test', 'Phường Bến Thành', 'Thành phố Hồ Chí Minh', " +
                            "'10 Lê Lợi', '0912345678', 'COMPLETED', 'HELD', 525000, ?, ?, ?, ?, ?, JSON_ARRAY(), ?, ?, 'COD')",
                    Statement.RETURN_GENERATED_KEYS
            );
            ps.setLong(1, prId);
            ps.setLong(2, listingId);
            ps.setLong(3, buyerId);
            ps.setLong(4, sellerId);
            ps.setTimestamp(5, Timestamp.valueOf(base.plusHours(1)));
            ps.setTimestamp(6, Timestamp.valueOf(base.plusHours(2)));
            ps.setTimestamp(7, Timestamp.valueOf(base.plusHours(2)));
            ps.setTimestamp(8, Timestamp.valueOf(base.plusHours(3)));
            ps.setTimestamp(9, Timestamp.valueOf(base.plusHours(2)));
            ps.setTimestamp(10, Timestamp.valueOf(base));
            ps.setTimestamp(11, Timestamp.valueOf(base));
            return ps;
        }, orderKh);
        return orderKh.getKey().longValue();
    }

    private void insertOrderComplaint(Long reporterId, Long reportedUserId, Long orderId, String status) {
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO reports (reporter_id, reported_user_id, order_id, type, content, evidence_images, status) " +
                            "VALUES (?, ?, ?, 'ORDER_COMPLAINT', 'Khiếu nại đơn hàng giao chậm', JSON_ARRAY(), ?)"
            );
            ps.setLong(1, reporterId);
            ps.setLong(2, reportedUserId);
            ps.setLong(3, orderId);
            ps.setString(4, status);
            return ps;
        });
    }
}

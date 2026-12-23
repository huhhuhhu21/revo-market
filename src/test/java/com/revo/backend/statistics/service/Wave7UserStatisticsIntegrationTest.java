package com.revo.backend.statistics.service;

import com.revo.backend.auth.dto.AuthSessionResponse;
import com.revo.backend.auth.dto.LoginRequest;
import com.revo.backend.auth.service.AuthService;
import com.revo.backend.common.exception.BusinessException;
import com.revo.backend.common.exception.ErrorCode;
import com.revo.backend.statistics.dto.UserStatisticsResponse;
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
import java.util.UUID;

import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@Transactional
class Wave7UserStatisticsIntegrationTest {

    @Autowired
    private WebApplicationContext webApplicationContext;

    @Autowired
    private UserStatisticsService userStatisticsService;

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
    void enforcesAuthForUnauthenticatedActiveRestrictedAndAdminViaHttpSecurity() throws Exception {
        String tag = randomTag();
        String rawPass = "Password123!";
        String hash = passwordEncoder.encode(rawPass);

        String activeEmail = "stat_act_" + tag + "@test.local";
        String restrictedEmail = "stat_res_" + tag + "@test.local";
        String adminEmail = "stat_adm_" + tag + "@test.local";

        insertUser("USER", "ACTIVE", 1, "Active " + tag, activeEmail, uniquePhone("091"), hash);
        insertUser("USER", "RESTRICTED", 1, "Restricted " + tag, restrictedEmail, uniquePhone("092"), hash);
        insertUser("ADMIN", "ACTIVE", 1, "Admin " + tag, adminEmail, uniquePhone("093"), hash);

        // 1. Chưa đăng nhập -> 401 UNAUTHORIZED (xác minh không bị khớp nhầm permitAll)
        mockMvc.perform(get("/api/v1/users/me/statistics"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("UNAUTHORIZED"));

        // 2. USER ACTIVE -> 200 OK (tài khoản mới trả toàn bộ 0)
        AuthSessionResponse activeSession = authService.login(new LoginRequest(activeEmail, rawPass));
        mockMvc.perform(get("/api/v1/users/me/statistics")
                        .header("Authorization", "Bearer " + activeSession.accessToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.period").value("ALL"))
                .andExpect(jsonPath("$.fromAt").value(nullValue()))
                .andExpect(jsonPath("$.selling.listings.total").value(0))
                .andExpect(jsonPath("$.selling.pendingReceivedRequests").value(0))
                .andExpect(jsonPath("$.selling.orders.total").value(0))
                .andExpect(jsonPath("$.selling.finance.settledPayoutVnd").value(0))
                .andExpect(jsonPath("$.selling.finance.pendingPayoutVnd").value(0))
                .andExpect(jsonPath("$.selling.finance.totalPlatformFeeVnd").value(0))
                .andExpect(jsonPath("$.selling.finance.completedGmvVnd").value(0))
                .andExpect(jsonPath("$.buying.pendingSentRequests").value(0))
                .andExpect(jsonPath("$.buying.orders.total").value(0))
                .andExpect(jsonPath("$.buying.finance.completedSpentVnd").value(0))
                .andExpect(jsonPath("$.buying.finance.heldAmountVnd").value(0))
                .andExpect(jsonPath("$.buying.finance.refundedAmountVnd").value(0));

        // 3. USER RESTRICTED -> vẫn được xem 200 OK
        AuthSessionResponse restrictedSession = authService.login(new LoginRequest(restrictedEmail, rawPass));
        mockMvc.perform(get("/api/v1/users/me/statistics").param("period", "7D")
                        .header("Authorization", "Bearer " + restrictedSession.accessToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.period").value("7D"))
                .andExpect(jsonPath("$.fromAt").isNotEmpty());

        // 4. ADMIN -> bị chặn 403 FORBIDDEN
        AuthSessionResponse adminSession = authService.login(new LoginRequest(adminEmail, rawPass));
        mockMvc.perform(get("/api/v1/users/me/statistics")
                        .header("Authorization", "Bearer " + adminSession.accessToken()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("FORBIDDEN"));

        // 5. period sai -> 400 INVALID_FILTER
        mockMvc.perform(get("/api/v1/users/me/statistics").param("period", "INVALID")
                        .header("Authorization", "Bearer " + activeSession.accessToken()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("INVALID_FILTER"));
    }

    @Test
    void computesAccurateSellingBuyingAccountingAndPeriodFilteringInRealMySql() {
        String tag = randomTag();
        String hash = "$2a$10$dummyhashdummyhashdummyhashdummyhashdummyhashdummyha";
        Long userId = insertUser("USER", "ACTIVE", 1, "Main " + tag, "u_main_" + tag + "@test.local", uniquePhone("094"), hash);
        Long partnerId = insertUser("USER", "ACTIVE", 1, "Partner " + tag, "u_part_" + tag + "@test.local", uniquePhone("095"), hash);
        Long partner2Id = insertUser("USER", "ACTIVE", 1, "Partner2 " + tag, "u_part2_" + tag + "@test.local", uniquePhone("096"), hash);
        Long categoryId = insertCategory("Cat " + tag);

        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MILLIS);
        LocalDateTime recent = now.minusHours(3);                // Trong 7D, 30D, THIS_MONTH, ALL
        LocalDateTime midAge = now.minusDays(15);                // Ngoài 7D, trong 30D, ALL (THIS_MONTH tùy ngày)
        LocalDateTime oldAge = now.minusDays(45);                // Chỉ trong ALL (ngoài 7D, 30D, THIS_MONTH)
        LocalDateTime monthStart = now.withDayOfMonth(1).truncatedTo(ChronoUnit.DAYS);
        boolean midAgeInThisMonth = !midAge.isBefore(monthStart);

        // 1. Listings của user: 1 AVAILABLE, 1 IN_TRANSACTION, 1 HIDDEN, 1 SOLD, và 1 AVAILABLE đã xóa mềm (phải loại trừ)
        Long availListingId = insertListing(userId, categoryId, "Avail " + tag, "AVAILABLE", 0);
        insertListing(userId, categoryId, "InTx " + tag, "IN_TRANSACTION", 0);
        insertListing(userId, categoryId, "Hidden " + tag, "HIDDEN", 0);
        insertListing(userId, categoryId, "Sold " + tag, "SOLD", 0);
        insertListing(userId, categoryId, "Deleted " + tag, "AVAILABLE", 1);

        // Bài của đối tác để user gửi yêu cầu mua
        Long partnerListing1 = insertListing(partnerId, categoryId, "P1 " + tag, "AVAILABLE", 0);
        Long partnerListing2 = insertListing(partnerId, categoryId, "P2 " + tag, "AVAILABLE", 0);
        Long partnerListing3 = insertListing(partnerId, categoryId, "P3 " + tag, "AVAILABLE", 0);

        // 2. Pending requests nhận được (user là seller): 2 PENDING còn hạn, 1 PENDING đã hết hạn, 1 REJECTED -> kỳ vọng = 2
        insertPurchaseRequest(availListingId, partnerId, "PENDING", now.minusHours(2), now.plusHours(46));
        insertPurchaseRequest(availListingId, partner2Id, "PENDING", now.minusHours(1), now.plusHours(47));
        Long availListing2 = insertListing(userId, categoryId, "Avail2 " + tag, "AVAILABLE", 0);
        insertPurchaseRequest(availListing2, partnerId, "PENDING", now.minusHours(60), now.minusHours(12)); // hết hạn -> loại trừ
        insertPurchaseRequest(availListing2, partner2Id, "REJECTED", now.minusHours(5), now.plusHours(43));  // không PENDING -> loại trừ

        // Pending requests đã gửi (user là buyer): 1 PENDING còn hạn, 1 PENDING đã hết hạn, 1 ACCEPTED -> kỳ vọng = 1
        insertPurchaseRequest(partnerListing1, userId, "PENDING", now.minusHours(1), now.plusHours(47));
        insertPurchaseRequest(partnerListing2, userId, "PENDING", now.minusHours(70), now.minusHours(22)); // hết hạn -> loại trừ
        insertPurchaseRequest(partnerListing3, userId, "ACCEPTED", now.minusHours(4), now.plusHours(44));

        // 3. Các đơn BÁN của user (seller_id = userId):
        // S1 (recent): COMPLETED + SETTLED (tx=1_000_000, ship=25_000, fee=50_000, payout=950_000, cod=1_025_000)
        insertOrderWithListing(categoryId, userId, partnerId, "COMPLETED", "SETTLED", 1_000_000L, 25_000L, 50_000L, 950_000L, recent);
        // S2 (recent): DELIVERED + HELD (tx=200_000, ship=15_000, fee=10_000, payout=190_000, cod=215_000)
        insertOrderWithListing(categoryId, userId, partnerId, "DELIVERED", "HELD", 200_000L, 15_000L, 10_000L, 190_000L, recent);
        // S3 (midAge): COMPLETED + HELD (tx=500_000, ship=25_000, fee=25_000, payout=475_000, cod=525_000)
        insertOrderWithListing(categoryId, userId, partnerId, "COMPLETED", "HELD", 500_000L, 25_000L, 25_000L, 475_000L, midAge);
        // S4 (oldAge): COMPLETED + SETTLED (tx=2_000_000, ship=35_000, fee=60_000, payout=1_940_000, cod=2_035_000)
        insertOrderWithListing(categoryId, userId, partnerId, "COMPLETED", "SETTLED", 2_000_000L, 35_000L, 60_000L, 1_940_000L, oldAge);
        // S5 (recent): CANCELED + NO_COLLECTION
        insertOrderWithListing(categoryId, userId, partnerId, "CANCELED", "NO_COLLECTION", 300_000L, 25_000L, 15_000L, 285_000L, recent);
        // S6 (oldAge): RETURNED + REFUNDED
        insertOrderWithListing(categoryId, userId, partnerId, "RETURNED", "REFUNDED", 400_000L, 25_000L, 20_000L, 380_000L, oldAge);

        // 4. Các đơn MUA của user (buyer_id = userId):
        // B1 (recent): COMPLETED + SETTLED (cod=1_025_000)
        insertOrderWithListing(categoryId, partnerId, userId, "COMPLETED", "SETTLED", 1_000_000L, 25_000L, 50_000L, 950_000L, recent);
        // B2 (recent): DELIVERED + HELD (cod=325_000)
        insertOrderWithListing(categoryId, partnerId, userId, "DELIVERED", "HELD", 300_000L, 25_000L, 15_000L, 285_000L, recent);
        // B3 (midAge): RETURNED + REFUNDED (cod=425_000)
        insertOrderWithListing(categoryId, partnerId, userId, "RETURNED", "REFUNDED", 400_000L, 25_000L, 20_000L, 380_000L, midAge);
        // B4 (oldAge): CANCELED + REFUNDED (cod=625_000)
        insertOrderWithListing(categoryId, partnerId, userId, "CANCELED", "REFUNDED", 600_000L, 25_000L, 30_000L, 570_000L, oldAge);

        // Lưu ý: 6 bài đăng bổ sung đã được insertOrderWithListing tạo ở trạng thái SOLD cho seller = userId (tổng SOLD = 1 + 6 = 7, AVAILABLE = 2).
        long expectedListingsTotal = 2 + 1 + 1 + 7; // 2 AVAILABLE, 1 IN_TRANSACTION, 1 HIDDEN, 7 SOLD (loại trừ 1 deleted)

        // --- Kiểm tra ALL ---
        UserStatisticsResponse all = userStatisticsService.getMyStatistics(userId, "ALL");
        assertEquals("ALL", all.period());
        assertNull(all.fromAt());
        assertEquals(expectedListingsTotal, all.selling().listings().total());
        assertEquals(2L, all.selling().listings().available());
        assertEquals(1L, all.selling().listings().inTransaction());
        assertEquals(1L, all.selling().listings().hidden());
        assertEquals(7L, all.selling().listings().sold());
        assertEquals(2L, all.selling().pendingReceivedRequests());
        assertEquals(1L, all.buying().pendingSentRequests());

        assertEquals(6L, all.selling().orders().total());
        assertEquals(1L, all.selling().orders().processing());
        assertEquals(3L, all.selling().orders().completed());
        assertEquals(1L, all.selling().orders().canceled());
        assertEquals(1L, all.selling().orders().returned());
        assertEquals(950_000L + 1_940_000L, all.selling().finance().settledPayoutVnd());
        assertEquals(190_000L + 475_000L, all.selling().finance().pendingPayoutVnd());
        assertEquals(50_000L + 60_000L, all.selling().finance().totalPlatformFeeVnd());
        assertEquals(1_000_000L + 500_000L + 2_000_000L, all.selling().finance().completedGmvVnd());

        assertEquals(4L, all.buying().orders().total());
        assertEquals(1L, all.buying().orders().processing());
        assertEquals(1L, all.buying().orders().completed());
        assertEquals(1L, all.buying().orders().canceled());
        assertEquals(1L, all.buying().orders().returned());
        assertEquals(1_025_000L, all.buying().finance().completedSpentVnd());
        assertEquals(325_000L, all.buying().finance().heldAmountVnd());
        assertEquals(425_000L + 625_000L, all.buying().finance().refundedAmountVnd());

        // --- Kiểm tra 7D (chỉ gồm recent: S1, S2, S5 và B1, B2; listings & pending vẫn là ảnh chụp hiện tại) ---
        UserStatisticsResponse d7 = userStatisticsService.getMyStatistics(userId, "7D");
        assertEquals(expectedListingsTotal, d7.selling().listings().total());
        assertEquals(2L, d7.selling().pendingReceivedRequests());
        assertEquals(1L, d7.buying().pendingSentRequests());

        assertEquals(3L, d7.selling().orders().total());
        assertEquals(1L, d7.selling().orders().processing());
        assertEquals(1L, d7.selling().orders().completed());
        assertEquals(1L, d7.selling().orders().canceled());
        assertEquals(0L, d7.selling().orders().returned());
        assertEquals(950_000L, d7.selling().finance().settledPayoutVnd());
        assertEquals(190_000L, d7.selling().finance().pendingPayoutVnd());
        assertEquals(50_000L, d7.selling().finance().totalPlatformFeeVnd());
        assertEquals(1_000_000L, d7.selling().finance().completedGmvVnd());

        assertEquals(2L, d7.buying().orders().total());
        assertEquals(1_025_000L, d7.buying().finance().completedSpentVnd());
        assertEquals(325_000L, d7.buying().finance().heldAmountVnd());
        assertEquals(0L, d7.buying().finance().refundedAmountVnd());

        // --- Kiểm tra 30D (gồm recent + midAge: S1, S2, S3, S5 và B1, B2, B3; loại oldAge S4, S6, B4) ---
        UserStatisticsResponse d30 = userStatisticsService.getMyStatistics(userId, "30D");
        assertEquals(4L, d30.selling().orders().total());
        assertEquals(2L, d30.selling().orders().completed());
        assertEquals(950_000L, d30.selling().finance().settledPayoutVnd());
        assertEquals(190_000L + 475_000L, d30.selling().finance().pendingPayoutVnd());
        assertEquals(50_000L, d30.selling().finance().totalPlatformFeeVnd());
        assertEquals(1_500_000L, d30.selling().finance().completedGmvVnd());

        assertEquals(3L, d30.buying().orders().total());
        assertEquals(425_000L, d30.buying().finance().refundedAmountVnd());

        // --- Kiểm tra THIS_MONTH (loại chắc chắn oldAge; khớp động midAge theo ngày trong tháng) ---
        UserStatisticsResponse thisMonth = userStatisticsService.getMyStatistics(userId, "THIS_MONTH");
        assertEquals(1, thisMonth.fromAt().getDayOfMonth());
        assertEquals(midAgeInThisMonth ? 4L : 3L, thisMonth.selling().orders().total());
        assertEquals(midAgeInThisMonth ? 1_500_000L : 1_000_000L, thisMonth.selling().finance().completedGmvVnd());
        assertEquals(midAgeInThisMonth ? 425_000L : 0L, thisMonth.buying().finance().refundedAmountVnd());

        // --- Kiểm tra invalid period ---
        BusinessException badEx = assertThrows(
                BusinessException.class, () -> userStatisticsService.getMyStatistics(userId, "LAST_YEAR")
        );
        assertEquals(ErrorCode.INVALID_FILTER, badEx.getErrorCode());
    }

    private static String randomTag() {
        return UUID.randomUUID().toString().substring(0, 8);
    }

    private static String uniquePhone(String prefix3) {
        int random7 = Math.abs(UUID.randomUUID().hashCode()) % 10_000_000;
        return prefix3 + String.format("%07d", random7);
    }

    private Long insertUser(
            String role,
            String status,
            int emailVerified,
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
                            "VALUES (?, ?, ?, ?, ?, ?, ?, 1, '100 Lê Lợi', 'Thành phố Hồ Chí Minh', 'Phường Bến Thành', JSON_ARRAY())",
                    Statement.RETURN_GENERATED_KEYS
            );
            ps.setString(1, role);
            ps.setString(2, fullName);
            ps.setString(3, email);
            ps.setString(4, phone);
            ps.setString(5, passwordHash);
            ps.setString(6, status);
            ps.setInt(7, emailVerified);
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

    private Long insertListing(Long sellerId, Long categoryId, String title, String status, int isDeleted) {
        KeyHolder kh = new GeneratedKeyHolder();
        String hiddenReason = "HIDDEN".equals(status) ? "SELLER" : null;
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO product_listings (seller_id, category_id, title, description, listed_price, item_condition, " +
                            "province, ward, status, hidden_reason_type, is_deleted) " +
                            "VALUES (?, ?, ?, 'Mô tả test', 1000000, 'USED', 'Thành phố Hồ Chí Minh', 'Phường Bến Thành', ?, ?, ?)",
                    Statement.RETURN_GENERATED_KEYS
            );
            ps.setLong(1, sellerId);
            ps.setLong(2, categoryId);
            ps.setString(3, title);
            ps.setString(4, status);
            if (hiddenReason != null) ps.setString(5, hiddenReason); else ps.setNull(5, java.sql.Types.VARCHAR);
            ps.setInt(6, isDeleted);
            return ps;
        }, kh);
        return kh.getKey().longValue();
    }

    private Long insertPurchaseRequest(
            Long listingId,
            Long buyerId,
            String status,
            LocalDateTime createdAt,
            LocalDateTime expiresAt
    ) {
        KeyHolder kh = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO purchase_requests (listing_id, buyer_id, offered_price, shipping_fee, recipient_name, recipient_phone, " +
                            "delivery_address_line, delivery_province, delivery_ward, status, created_at, expires_at, payment_method) " +
                            "VALUES (?, ?, 1000000, 25000, 'Buyer', '0912345678', '10 Lê Lợi', 'Thành phố Hồ Chí Minh', 'Phường Bến Thành', ?, ?, ?, 'COD')",
                    Statement.RETURN_GENERATED_KEYS
            );
            ps.setLong(1, listingId);
            ps.setLong(2, buyerId);
            ps.setString(3, status);
            ps.setTimestamp(4, Timestamp.valueOf(createdAt));
            ps.setTimestamp(5, Timestamp.valueOf(expiresAt));
            return ps;
        }, kh);
        return kh.getKey().longValue();
    }

    private void insertOrderWithListing(
            Long categoryId,
            Long sellerId,
            Long buyerId,
            String status,
            String codStatus,
            long txPrice,
            long shipFee,
            long feeAmount,
            long payoutAmount,
            LocalDateTime createdAt
    ) {
        Long listingId = insertListing(sellerId, categoryId, "OrderListing " + randomTag(), "SOLD", 0);
        Long prId = insertPurchaseRequest(listingId, buyerId, "ACCEPTED", createdAt, createdAt.plusHours(48));

        long codAmount = txPrice + shipFee;
        boolean deliveredOrMore = "DELIVERED".equals(status) || "COMPLETED".equals(status) || "RETURNED".equals(status);
        boolean isCompleted = "COMPLETED".equals(status);
        boolean isCanceled = "CANCELED".equals(status);
        boolean isReturned = "RETURNED".equals(status);
        boolean isSettled = "SETTLED".equals(codStatus);
        boolean isRefunded = "REFUNDED".equals(codStatus);
        boolean isHeld = "HELD".equals(codStatus);
        String cancelCode = isCanceled ? "BUYER_CANCEL_BEFORE_PICKUP" : null;
        String paymentMethod = (isCanceled && isRefunded) ? "ONLINE" : "COD";

        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO orders (purchase_request_id, listing_id, buyer_id, seller_id, transaction_price, shipping_fee, " +
                            "platform_fee_rate, platform_fee_amount, seller_payout_amount, recipient_name, delivery_ward, delivery_province, " +
                            "delivery_address_line, recipient_phone, status, cod_status, cod_amount, picked_up_at, delivered_at, delivered_recorded_at, " +
                            "completed_at, cancel_code, canceled_at, cod_collected_at, cod_settled_at, cod_refunded_at, shipping_history, created_at, updated_at, payment_method) " +
                            "VALUES (?, ?, ?, ?, ?, ?, 5.00, ?, ?, 'Buyer', 'Phường Bến Thành', 'Thành phố Hồ Chí Minh', " +
                            "'10 Lê Lợi', '0912345678', ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, JSON_ARRAY(), ?, ?, ?)"
            );
            ps.setLong(1, prId);
            ps.setLong(2, listingId);
            ps.setLong(3, buyerId);
            ps.setLong(4, sellerId);
            ps.setLong(5, txPrice);
            ps.setLong(6, shipFee);
            ps.setLong(7, feeAmount);
            ps.setLong(8, payoutAmount);
            ps.setString(9, status);
            ps.setString(10, codStatus);
            ps.setLong(11, codAmount);
            setTs(ps, 12, deliveredOrMore ? createdAt.plusMinutes(5) : null);
            setTs(ps, 13, deliveredOrMore ? createdAt.plusMinutes(10) : null);
            setTs(ps, 14, deliveredOrMore ? createdAt.plusMinutes(10) : null);
            setTs(ps, 15, isCompleted ? createdAt.plusMinutes(15) : null);
            if (cancelCode != null) ps.setString(16, cancelCode); else ps.setNull(16, java.sql.Types.VARCHAR);
            setTs(ps, 17, isCanceled ? createdAt.plusMinutes(10) : null);
            setTs(ps, 18, (isHeld || isSettled || isRefunded) ? createdAt.plusMinutes(10) : null);
            setTs(ps, 19, isSettled ? createdAt.plusMinutes(20) : null);
            setTs(ps, 20, isRefunded ? createdAt.plusMinutes(20) : null);
            ps.setTimestamp(21, Timestamp.valueOf(createdAt));
            ps.setTimestamp(22, Timestamp.valueOf(createdAt));
            ps.setString(23, paymentMethod);
            return ps;
        });
    }

    private static void setTs(PreparedStatement ps, int index, LocalDateTime value) throws java.sql.SQLException {
        if (value != null) {
            ps.setTimestamp(index, Timestamp.valueOf(value));
        } else {
            ps.setNull(index, java.sql.Types.TIMESTAMP);
        }
    }
}

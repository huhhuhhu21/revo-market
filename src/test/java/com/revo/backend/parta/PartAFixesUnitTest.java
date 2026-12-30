package com.revo.backend.parta;

import com.revo.backend.ai.dto.ListingSuggestionRequest;
import com.revo.backend.ai.dto.ListingSuggestionResponse;
import com.revo.backend.ai.service.AiSuggestionService;
import com.revo.backend.ai.service.DeepSeekSuggestionClient;
import com.revo.backend.auth.entity.User;
import com.revo.backend.auth.repository.AccountRestrictionRepository;
import com.revo.backend.auth.repository.UserRepository;
import com.revo.backend.auth.service.AdminRestrictionService;
import com.revo.backend.category.entity.CategoryStatus;
import com.revo.backend.category.entity.Category;
import com.revo.backend.category.repository.CategoryRepository;
import com.revo.backend.common.exception.BusinessException;
import com.revo.backend.common.exception.ErrorCode;
import com.revo.backend.common.validation.ContactLeakFilter;
import com.revo.backend.config.OrderTimeoutConfig;
import com.revo.backend.listing.entity.ListingStatus;
import com.revo.backend.listing.entity.ProductListing;
import com.revo.backend.listing.repository.ListingImageRepository;
import com.revo.backend.listing.repository.ListingRepository;
import com.revo.backend.listing.service.ListingService;
import com.revo.backend.location.service.LocationService;
import com.revo.backend.location.service.ShippingFeeService;
import com.revo.backend.media.service.MediaService;
import com.revo.backend.notification.repository.NotificationRepository;
import com.revo.backend.order.entity.CodStatus;
import com.revo.backend.order.entity.Order;
import com.revo.backend.order.entity.OrderStatus;
import com.revo.backend.order.entity.PaymentMethod;
import com.revo.backend.order.repository.OrderRepository;
import com.revo.backend.order.service.OrderService;
import com.revo.backend.order.service.PlatformFeeService;
import com.revo.backend.payment.repository.PaymentTransactionRepository;
import com.revo.backend.payment.service.OrderPaymentEmailService;
import com.revo.backend.report.dto.CreateReportRequest;
import com.revo.backend.report.repository.ReportRepository;
import com.revo.backend.report.service.ReportService;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class PartAFixesUnitTest {

    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    @Test
    void orderCancelInTransitRejectsBuyerRetryWhenExistingCancelRequestWasByAdminOrSystem() {
        OrderRepository orderRepository = mock(OrderRepository.class);
        ListingRepository listingRepository = mock(ListingRepository.class);
        NotificationRepository notificationRepository = mock(NotificationRepository.class);
        PaymentTransactionRepository txRepository = mock(PaymentTransactionRepository.class);
        UserRepository userRepository = mock(UserRepository.class);
        OrderPaymentEmailService emailService = mock(OrderPaymentEmailService.class);
        OrderTimeoutConfig timeoutConfig = new OrderTimeoutConfig(2880L, 2880L, 1440L, 2880L, 2880L, 4320L, 15L, 15L);

        OrderService orderService = new OrderService(
                orderRepository, listingRepository, notificationRepository,
                timeoutConfig, txRepository, userRepository, emailService,
                mock(LocationService.class), mock(ShippingFeeService.class),
                mock(PlatformFeeService.class), new ContactLeakFilter()
        );

        User buyer = makeUser(10L, User.Role.USER, User.Status.ACTIVE, true, true);
        User seller = makeUser(20L, User.Role.USER, User.Status.ACTIVE, true, true);
        Order order = makeInTransitOrder(100L, buyer, seller);
        when(orderRepository.findByIdForUpdate(100L)).thenReturn(Optional.of(order));

        String sharedReason = "Không liên lạc được người nhận";
        String isoNow = OffsetDateTime.now(ZoneOffset.UTC).toString();

        // 1. ADMIN đã tạo CANCEL_REQUESTED (ví dụ D05b giao thất bại) -> buyer gửi cùng lý do vẫn phải nhận 409
        List<Object[]> adminCancel = new ArrayList<>();
        adminCancel.add(new Object[]{isoNow, sharedReason, "ADMIN"});
        when(orderRepository.findCancellationRequests(100L)).thenReturn(adminCancel);

        BusinessException adminEx = assertThrows(
                BusinessException.class,
                () -> orderService.cancelOrder(10L, "100", sharedReason)
        );
        assertEquals(ErrorCode.CANCELLATION_ALREADY_PENDING, adminEx.getErrorCode());
        assertEquals(HttpStatus.CONFLICT, adminEx.getErrorCode().getHttpStatus());

        // 2. SYSTEM đã tạo CANCEL_REQUESTED (ví dụ ẩn bài/hạn chế tài khoản) -> buyer gửi cùng lý do vẫn nhận 409
        List<Object[]> systemCancel = new ArrayList<>();
        systemCancel.add(new Object[]{isoNow, sharedReason, "SYSTEM"});
        when(orderRepository.findCancellationRequests(100L)).thenReturn(systemCancel);

        BusinessException systemEx = assertThrows(
                BusinessException.class,
                () -> orderService.cancelOrder(10L, "100", sharedReason)
        );
        assertEquals(ErrorCode.CANCELLATION_ALREADY_PENDING, systemEx.getErrorCode());

        // 3. Chính BUYER đã tạo cùng lý do -> idempotent retry 202 thành công
        List<Object[]> buyerCancel = new ArrayList<>();
        buyerCancel.add(new Object[]{isoNow, sharedReason, "BUYER"});
        when(orderRepository.findCancellationRequests(100L)).thenReturn(buyerCancel);

        OrderService.CancelResult retry = orderService.cancelOrder(10L, "100", sharedReason);
        assertNotNull(retry.pending());
        assertEquals(100L, retry.pending().orderId());

        // 4. Chính BUYER gửi lý do khác -> 409 CANCELLATION_ALREADY_PENDING
        BusinessException diffReasonEx = assertThrows(
                BusinessException.class,
                () -> orderService.cancelOrder(10L, "100", "Lý do khác")
        );
        assertEquals(ErrorCode.CANCELLATION_ALREADY_PENDING, diffReasonEx.getErrorCode());
    }

    @Test
    void deepSeekDegradesInvalidPriceAndConditionToNullWithWarningsInsteadOf503() throws Exception {
        DeepSeekSuggestionClient client = new DeepSeekSuggestionClient(jsonMapper, "test-key", "deepseek-flash");

        String responseJson = """
                {
                  "status": "completed",
                  "output": [
                    {
                      "content": [
                        {
                          "type": "output_text",
                          "text": "{\\"title\\":\\"Tai nghe Sony XM5\\",\\"categoryId\\":1,\\"listedPrice\\":200000000000,\\"itemCondition\\":\\"LIKE_NEW\\"}"
                        }
                      ]
                    }
                  ]
                }
                """;
        Method parseMethod = DeepSeekSuggestionClient.class.getDeclaredMethod("parseResponse", JsonNode.class);
        parseMethod.setAccessible(true);
        DeepSeekSuggestionClient.RawSuggestion parsed =
                (DeepSeekSuggestionClient.RawSuggestion) parseMethod.invoke(client, jsonMapper.readTree(responseJson));

        assertEquals("Tai nghe Sony XM5", parsed.title());
        assertEquals(1L, parsed.categoryId());
        assertNull(parsed.listedPrice());
        assertEquals("LIKE_NEW", parsed.itemCondition());
        assertTrue(parsed.invalidListedPrice());
        assertFalse(parsed.invalidItemCondition());

        // Kiểm tra AiSuggestionService trả về kết quả hợp lệ kèm 2 cảnh báo (giá > 100 tỷ + itemCondition sai enum)
        UserRepository userRepo = mock(UserRepository.class);
        CategoryRepository categoryRepo = mock(CategoryRepository.class);
        ListingRepository listingRepo = mock(ListingRepository.class);
        ListingImageRepository imageRepo = mock(ListingImageRepository.class);
        MediaService mediaService = mock(MediaService.class);
        DeepSeekSuggestionClient mockedClient = mock(DeepSeekSuggestionClient.class);

        User active = makeUser(5L, User.Role.USER, User.Status.ACTIVE, true, true);
        Category cat = instantiate(Category.class);
        ReflectionTestUtils.setField(cat, "id", 1L);
        ReflectionTestUtils.setField(cat, "name", "Điện tử");
        ReflectionTestUtils.setField(cat, "status", CategoryStatus.ACTIVE);

        when(userRepo.findById(5L)).thenReturn(Optional.of(active));
        when(categoryRepo.findByStatusOrderByNameAsc(CategoryStatus.ACTIVE)).thenReturn(List.of(cat));
        when(mockedClient.suggest(anyString(), any(), anyString())).thenReturn(parsed);

        AiSuggestionService aiService = new AiSuggestionService(
                userRepo, categoryRepo, listingRepo, imageRepo, mediaService, mockedClient, new ContactLeakFilter()
        );
        ListingSuggestionResponse res = aiService.suggest(
                5L,
                new ListingSuggestionRequest("Tai nghe cũ đẹp", List.of(), null)
        );
        assertEquals("Tai nghe Sony XM5", res.suggestedTitle());
        assertNotNull(res.suggestedCategory());
        assertNull(res.listedPrice());
        assertNull(res.itemCondition());
        assertEquals(2, res.warnings().size());
    }

    @Test
    void listingUpdateAndDeleteRejectStrictInvalidIdsLikePlusOneAndSpaces() throws Exception {
        ListingService listingService = new ListingService(
                mock(ListingRepository.class),
                mock(ListingImageRepository.class),
                mock(UserRepository.class),
                mock(CategoryRepository.class),
                mock(MediaService.class),
                mock(EntityManager.class),
                mock(LocationService.class),
                new ContactLeakFilter(),
                mock(OrderRepository.class)
        );

        JsonNode patch = jsonMapper.readTree("{\"title\":\"Tiêu đề mới\"}");
        for (String badId : List.of("+1", " 1 ", "0", "-5", "abc")) {
            BusinessException updateEx = assertThrows(
                    BusinessException.class,
                    () -> listingService.update(1L, badId, patch)
            );
            assertEquals(ErrorCode.INVALID_LISTING_ID, updateEx.getErrorCode());

            BusinessException deleteEx = assertThrows(
                    BusinessException.class,
                    () -> listingService.delete(1L, badId)
            );
            assertEquals(ErrorCode.INVALID_LISTING_ID, deleteEx.getErrorCode());
        }
    }

    @Test
    void reportServiceDoesNotCallR2BeforeCheckingTargetExistsInDb() {
        ReportRepository reportRepo = mock(ReportRepository.class);
        UserRepository userRepo = mock(UserRepository.class);
        OrderRepository orderRepo = mock(OrderRepository.class);
        AccountRestrictionRepository restrictionRepo = mock(AccountRestrictionRepository.class);
        AdminRestrictionService restrictionService = mock(AdminRestrictionService.class);
        MediaService mediaService = mock(MediaService.class);
        NotificationRepository notificationRepo = mock(NotificationRepository.class);

        ReportService reportService = new ReportService(
                reportRepo, userRepo, orderRepo, restrictionRepo,
                restrictionService, mediaService, notificationRepo
        );

        User reporter = makeUser(1L, User.Role.USER, User.Status.ACTIVE, true, true);
        when(userRepo.findById(1L)).thenReturn(Optional.of(reporter));
        when(userRepo.findByIdForUpdate(999L)).thenReturn(Optional.empty());
        when(orderRepo.findById(888L)).thenReturn(Optional.empty());

        // USER_REPORT tới user không tồn tại -> 404 REPORTED_USER_NOT_FOUND, KHÔNG gọi R2
        BusinessException userNotFound = assertThrows(
                BusinessException.class,
                () -> reportService.createReport(
                        1L,
                        new CreateReportRequest("USER_REPORT", 999L, null, "Lừa đảo", List.of("tok-img"), "tok-vid")
                )
        );
        assertEquals(ErrorCode.REPORTED_USER_NOT_FOUND, userNotFound.getErrorCode());

        // ORDER_COMPLAINT tới order không tồn tại -> 404 ORDER_NOT_FOUND, KHÔNG gọi R2
        BusinessException orderNotFound = assertThrows(
                BusinessException.class,
                () -> reportService.createReport(
                        1L,
                        new CreateReportRequest("ORDER_COMPLAINT", null, 888L, "Giao thiếu hàng", List.of("tok-img"), "tok-vid")
                )
        );
        assertEquals(ErrorCode.ORDER_NOT_FOUND, orderNotFound.getErrorCode());

        verify(mediaService, never()).validateReportEvidenceTicket(anyString(), anyLong());
        verify(mediaService, never()).validateReportEvidenceVideoTicket(anyString(), anyLong());
    }

    private static User makeUser(Long id, User.Role role, User.Status status, boolean emailVerified, boolean phoneVerified) {
        User user = instantiate(User.class);
        ReflectionTestUtils.setField(user, "id", id);
        ReflectionTestUtils.setField(user, "role", role);
        ReflectionTestUtils.setField(user, "status", status);
        ReflectionTestUtils.setField(user, "emailVerified", emailVerified);
        ReflectionTestUtils.setField(user, "phone", phoneVerified ? "0912345678" : null);
        ReflectionTestUtils.setField(user, "phoneVerified", phoneVerified);
        ReflectionTestUtils.setField(user, "fullName", "User " + id);
        return user;
    }

    private static Order makeInTransitOrder(Long id, User buyer, User seller) {
        Order order = instantiate(Order.class);
        ProductListing listing = instantiate(ProductListing.class);
        ReflectionTestUtils.setField(listing, "id", 500L);
        ReflectionTestUtils.setField(listing, "status", ListingStatus.IN_TRANSACTION);

        ReflectionTestUtils.setField(order, "id", id);
        ReflectionTestUtils.setField(order, "buyer", buyer);
        ReflectionTestUtils.setField(order, "seller", seller);
        ReflectionTestUtils.setField(order, "listing", listing);
        ReflectionTestUtils.setField(order, "paymentMethod", PaymentMethod.COD);
        ReflectionTestUtils.setField(order, "status", OrderStatus.IN_TRANSIT);
        ReflectionTestUtils.setField(order, "codStatus", CodStatus.NOT_COLLECTED);
        ReflectionTestUtils.setField(order, "pickedUpAt", LocalDateTime.now(ZoneOffset.UTC).minusHours(1));
        return order;
    }

    private static <T> T instantiate(Class<T> type) {
        try {
            Constructor<T> ctor = type.getDeclaredConstructor();
            ctor.setAccessible(true);
            return ctor.newInstance();
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }
}

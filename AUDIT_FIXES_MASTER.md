# Danh Sách Tổng Hợp Các Mục Cần Sửa Đổi — Rà Soát Toàn Dự Án (Vòng 1 + Vòng 2 + Vòng 3)

- **Ngày lập:** 2026-12-10
- **Phạm vi:** Tổng hợp & khử trùng lặp toàn bộ phát hiện từ 3 vòng rà soát Backend (`d:\flutter\ban-do-cu\backend`):
  - **Vòng 1 (`[V1]`):** Cấu hình & múi giờ UTC, `SecurityConfig` & xác thực REST/WebSocket, `GlobalExceptionHandler` & `ErrorCode`, đối chiếu 16 Entity & 18 Repository với `c2c_market.sql`, tích hợp ngoài (Cloudflare R2, DeepSeek, Mailpit SMTP).
  - **Vòng 2 (`[V2]`):** Listing (`B01–B12`) & Kiểm duyệt (`E09–E12`), máy trạng thái đơn hàng & trả hàng, VNPay (`REFUND_REQUIRED`) & chống deadlock, Cron Jobs & tính nhất quán FR-040 (`E05`/`E07`/`E08`).
  - **Vòng 3 (`[V3]`):** Report (`E01–E05`), Category/Statistics (`G01–G04`), Chat (`F01–F04`) & `/ws/chat`, Notification (`F05–F07`), hiệu năng N+1/phân trang, và hợp đồng API cho Flutter.

## Tóm tắt số lượng (đã khử trùng lặp)

| Mức độ | Số lượng |
|---|---:|
| **[CRITICAL]** | 4 |
| **[HIGH]** | 25 |
| **[MEDIUM]** | 24 |
| **[LOW]** | 14 |
| **Tổng cộng** | **67** |

---

## [CRITICAL]

- [x] **C1 `[V1, V2, V3]` — JPQL gán/so sánh chuỗi với enum trong `PaymentTransactionRepository.expirePendingByOrderId`**
  - **File & dòng:** `src/main/java/com/revo/backend/payment/repository/PaymentTransactionRepository.java:25-31`, `PaymentTransaction.java:14-20, 39-41`
  - **Nguyên nhân:** Câu JPQL viết `SET t.status = 'EXPIRED' WHERE t.order.id = :orderId AND t.status = 'PENDING'` trên trường enum `PaymentTransaction.Status`. Hibernate 7 (Spring Boot 4.1.2) ném `SemanticException`, đánh sập 5 luồng: `VnpayService:273`, `PaymentExpirationService:94`, `OrderService:711`, `AdminRestrictionService:230`, `ListingTransactionEffectService:137`.
  - **Cách sửa tối thiểu:** Chuyển sang tham số kiểu enum (kèm `default int expirePendingByOrderId(Long orderId)`) hoặc đổi sang `nativeQuery = true` trên bảng `payment_transactions`.

- [x] **C2 `[V1, V2]` — JPQL so sánh `'PENDING'` với enum `PurchaseRequestStatus` trong `PurchaseRequestRepository.findPendingForModeration`**
  - **File & dòng:** `src/main/java/com/revo/backend/purchase/repository/PurchaseRequestRepository.java:188-197`
  - **Nguyên nhân:** `AND p.status = 'PENDING'` trên cột enum gây Hibernate 7 `SemanticException`, làm lỗi 100% lệnh gọi `B12 mark-sold` (`ListingService:1810`) và `E11 admin hide` (`ListingTransactionEffectService:69`).
  - **Cách sửa tối thiểu:** Truyền `@Param("status") PurchaseRequestStatus` hoặc dùng hằng enum đầy đủ `com.revo.backend.purchase.entity.PurchaseRequestStatus.PENDING`.

- [x] **C3 `[V1, V3]` — Đồng bộ trạng thái endpoint công khai `GET /api/v1/categories` (B01)**
  - **File & dòng:** `src/main/java/com/revo/backend/config/SecurityConfig.java:76`, `CategoryListResponse.java:6-13`, `CategoryRepository.java:18-20`; Flutter `frontend/lib/features/listing/services/listing_service.dart:11-19`
  - **Nguyên nhân:** `CategoryController` & `CategoryService` đã bị xóa nhưng đặc tả API V1.0, `SecurityConfig:76`, DTO `CategoryListResponse` và client Flutter vẫn dùng `GET /api/v1/categories`.
  - **Cách sửa tối thiểu:** Khôi phục `CategoryController` phục vụ `GET /api/v1/categories` trả danh mục `ACTIVE` sắp theo `name ASC` (hoặc nếu chủ đích lược bỏ B01 thì gỡ khỏi `SecurityConfig:76`, xóa `CategoryListResponse.java`, cập nhật API Spec và Flutter).

- [ ] **C4 `[V3]` — Hợp đồng Flutter gãy `TypeError` do model Flutter ép kiểu non-null `phoneVerified`**
  - **File & dòng:** Backend `AuthSessionResponse.java:11-17`, `PrivateUserResponse.java:6-20`; Flutter `frontend/lib/features/auth/models/auth_session.dart:29`, `frontend/lib/features/profile/models/user_profile.dart:64`
  - **Nguyên nhân:** Backend đã chủ đích lược bỏ A12–A13 (OTP SĐT) theo `AGENTS.md §2` nên không còn trường `phoneVerified`, khiến Flutter ném `TypeError` ngay khi login/refresh/đọc hồ sơ.
  - **Cách sửa tối thiểu:** **Không** thêm lại OTP SĐT ở Backend; cập nhật `AuthUser.fromJson` và `UserProfile.fromJson` phía Flutter bỏ `phoneVerified` (hoặc fallback `json['phoneVerified'] == true`).

---

## [HIGH]

- [x] **H1 `[V1, V3]` — Thiếu `DispatcherType.ERROR` trong `SecurityConfig` khiến ngoại lệ chưa bắt biến thành `401 UNAUTHORIZED`**
  - **File & dòng:** `src/main/java/com/revo/backend/config/SecurityConfig.java:41-45, 59-97`
  - **Nguyên nhân:** Container forward lỗi nội bộ sang `/error` dưới `DispatcherType.ERROR`, `BearerTokenAuthenticationFilter` bỏ qua nên rơi vào `.anyRequest().authenticated()` trả `401`.
  - **Cách sửa tối thiểu:** Thêm `.dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()` ngay đầu `authorizeHttpRequests`.

- [x] **H2 `[V1, V3]` — `GlobalExceptionHandler` thiếu các `@ExceptionHandler` chuẩn và catch-all `Exception`**
  - **File & dòng:** `src/main/java/com/revo/backend/common/exception/GlobalExceptionHandler.java:16-133`, `ErrorCode.java`; 13 controller bind trực tiếp `int`/`Integer`/`Long` (`UserController:69`, `SellerListingsController:23`, `PaymentController:24`, `ChatController:37,51`, `NotificationController:31-32`, `ReportController:51-52`, `AdminReportController:38-39`, `AdminCategoryController:36-37`, `AdminListingModerationController:42-43`, `AdminOrderController:25-26`, `AdminReturnListController:25-26`, `AdminRestrictionListController:32,35`)
  - **Nguyên nhân:** Chỉ bắt 5 ngoại lệ; mọi lỗi `MethodArgumentTypeMismatchException`, `MissingServletRequestParameterException`, `HttpRequestMethodNotSupportedException`, `HttpMediaTypeNotSupportedException`, `MultipartException`, `NoResourceFoundException`, `DataIntegrityViolationException`, `AccessDeniedException` và `Exception` đều mất khung `ApiErrorResponse` + `requestId`.
  - **Cách sửa tối thiểu:** Thêm mã lỗi khung vào `ErrorCode` (`INTERNAL_SERVER_ERROR`, `METHOD_NOT_ALLOWED`, `UNSUPPORTED_MEDIA_TYPE`, `RESOURCE_NOT_FOUND`) và bổ sung các `@ExceptionHandler` tương ứng (ánh xạ `page`/`size` -> `INVALID_PAGINATION`, `limit` -> `INVALID_LIMIT`, `userId` -> `INVALID_USER_ID`, `orderId` -> `INVALID_ORDER_ID`; catch-all `Exception.class` chỉ log server-side theo `requestId`, không lộ `ex.getMessage()`).

- [x] **H3 `[V1, V2]` — Lộ sự tồn tại tài nguyên riêng tư (`403` thay vì `404`) trên 5 endpoint**
  - **File & dòng:** `VnpayService.java:82-87`, `ReturnRequestService.java:120-130`, `PurchaseRequestService.java:668-674, 934-940, 1049-1054`
  - **Nguyên nhân:** Người ngoài giao dịch nhận `403` thay vì `404`, vi phạm `AGENTS.md §4`.
  - **Cách sửa tối thiểu:** Chỉ trả `403` cho đối tác còn lại (buyer/seller của giao dịch); người ngoài giao dịch luôn trả `404 ORDER_NOT_FOUND` / `404 PURCHASE_REQUEST_NOT_FOUND`.

- [x] **H4 `[V1]` — `GET /api/v1/orders/{orderId}` (C09) chặn `ADMIN` bằng `404` trái với đặc tả `Buyer / Seller / ADMIN`**
  - **File & dòng:** `src/main/java/com/revo/backend/order/service/OrderService.java:332-345`, `OrderRepository.java:75-92`
  - **Nguyên nhân:** `findVisibleOrderDetail` lọc cứng `b.id = :userId OR s.id = :userId`, khiến `ADMIN` không thể xem chi tiết và `shippingTimeline` của đơn.
  - **Cách sửa tối thiểu:** Cho phép `ADMIN ACTIVE` đọc chi tiết đơn theo `orderId` với các cờ thao tác mua/bán (`canPay`, `canCancel`, `canConfirmCompletion`, `canRequestReturn`) bằng `false`.

- [x] **H5 `[V1, V3]` — WebSocket `/ws/chat` không ngắt kết nối khi logout, đổi mật khẩu, đặt lại mật khẩu hoặc hết hạn JWT**
  - **File & dòng:** `ChatWebSocketHandler.java:30-46, 116-131`, `AuthService.java:514-548, 751-766, 815-827`
  - **Nguyên nhân:** JWT + `sid` chỉ kiểm tra lúc Upgrade; `ChatWebSocketHandler` không lưu `sid`/`exp` và `AuthService` không đóng socket khi thu hồi phiên.
  - **Cách sửa tối thiểu:** Lưu `sid` và `exp` trong `session.getAttributes()`; thêm `disconnectSession(userId, sid)` / `disconnectAllUserSessions(userId)` (đóng bằng `CloseStatus.POLICY_VIOLATION`) gọi trong `afterCommit()` ở `logout`/`changePassword`/`resetPassword`, và đóng kết nối quá `exp`.

- [x] **H6 `[V1, V3]` — `NullPointerException` (HTTP 500) tại 5 điểm gọi `MediaService.presignImageUrl()` trong `Collectors.toMap()`**
  - **File & dòng:** `MediaService.java:664-679`, `ListingService.java:144-148, 1318-1324, 1457-1463`, `AdminListingModerationService.java:138-142`, `ChatService.java:674-690`
  - **Nguyên nhân:** `presignImageUrl` trả `null` khi key lỗi; `Collectors.toMap` ném NPE trên value `null`. Ngoài ra `ChatService.loadListingThumbnails` còn truy vấn và ký URL thừa cho bài không truy cập được.
  - **Cách sửa tối thiểu:** Đổ vào `HashMap` thông thường bỏ qua giá trị `null` ở cả 5 chỗ gọi, lọc bài `isListingAccessibleToViewer == true` trước trong `ChatService`, và siết regex ở `MediaService.java:677`.

- [x] **H7 `[V1, V3]` — Race condition tái sử dụng `uploadToken` có thể xóa nhầm ảnh R2 đã commit khi rollback**
  - **File & dòng:** `MediaService.java:617-661`, `ReportService.java:89-144`, `ChatService.java:410-451`
  - **Nguyên nhân:** `promoteListingImage` đăng ký `afterCompletion` xóa `destinationKey` khi rollback **trước** `copyObject`. Nếu 2 request dùng trùng `uploadToken` đồng thời, Tx2 rollback sẽ xóa mất ảnh đã commit của Tx1.
  - **Cách sửa tối thiểu:** Chỉ đăng ký `TransactionSynchronization` **sau khi** `copyObject` thành công; kiểm tra `destinationKey` chưa tồn tại trên R2 trước khi copy (giữ nguyên tên file đích cho Chat để không phá idempotency `clientMessageId`).

- [x] **H8 `[V1]` — Thiếu timeout cho Mailpit SMTP và `S3Client` khi gọi đồng bộ trong `@Transactional` giữ khóa `FOR UPDATE`**
  - **File & dòng:** `src/main/resources/application.properties:24-29`, `R2Config.java:18-43`, `AuthService.java:105-190, 287-362, 552-639`
  - **Nguyên nhân:** Timeout SMTP mặc định vô hạn và `S3Client` chưa cấu hình `apiCallTimeout`/`apiCallAttemptTimeout`, có thể treo pool HikariCP và khóa MySQL khi SMTP/R2 chậm.
  - **Cách sửa tối thiểu:** Thêm `spring.mail.properties.mail.smtp.connectiontimeout=5000`, `timeout=5000`, `writetimeout=5000`; cấu hình `ClientOverrideConfiguration` (`apiCallTimeout(10s)`, `apiCallAttemptTimeout(4s)`) trong `R2Config.r2Client`.

- [x] **H9 `[V1]` — Sắp xếp sai thứ tự timeline `orders.shipping_history` do `ORDER BY` chuỗi ISO-8601 độ dài thay đổi**
  - **File & dòng:** `src/main/java/com/revo/backend/order/repository/OrderRepository.java:94-121` (dòng 117)
  - **Nguyên nhân:** `OffsetDateTime.toString()` bỏ `.000` và `:00` khi bằng 0, làm so sánh chuỗi ASCII (`'.'` < `':'` < `'Z'`) xếp sai thứ tự thời gian.
  - **Cách sửa tối thiểu:** Đổi dòng 117 thành `ORDER BY jt.seq_no ASC` (hoặc chuẩn hóa format độ rộng cố định `yyyy-MM-dd'T'HH:mm:ss.SSSX`).

- [x] **H10 `[V1]` — Không bắt `DataIntegrityViolationException` (`uq_users_phone`) trong `AuthService.updateMyProfile`**
  - **File & dòng:** `src/main/java/com/revo/backend/auth/service/AuthService.java:935-941, 1000`, `c2c_market.sql:524`
  - **Nguyên nhân:** Hai user cập nhật cùng SĐT đồng thời vượt qua `existsByPhoneAndIdNot`, user thứ hai văng lỗi MySQL `1062` thay vì `409 CONTACT_ALREADY_USED`.
  - **Cách sửa tối thiểu:** Bọc `userRepository.saveAndFlush(user)` tại dòng 1000 trong `try/catch (DataIntegrityViolationException)` ánh xạ `1062`/`uq_users_phone` -> `CONTACT_ALREADY_USED`.

- [x] **H11 `[V1, V2, V3]` — Hardcode `"48 giờ"` trong `Notification.java`, bỏ qua `durationText`**
  - **File & dòng:** `src/main/java/com/revo/backend/notification/entity/Notification.java:148, 290`
  - **Nguyên nhân:** `returnApproved` và `orderAutoCompleted` nhận `durationText` từ `OrderTimeoutConfig.formatDuration(...)` nhưng bỏ qua và ghi cứng `"48 giờ"`.
  - **Cách sửa tối thiểu:** Thay `"48 giờ"` ở dòng 148 và 290 bằng `durationText`.

- [x] **H12 `[V2]` — Chu kỳ Deadlock InnoDB (Error 1213) giữa khóa `User[X] -> Listing/Order[X]` và khóa chia sẻ FK `INSERT notifications` (`User[S]`) + đảo chiều Bước 1->2 trong `AdminRestrictionService`**
  - **File & dòng:** `ListingService.java:709-739, 1176-1195, 1493-1512, 1591-1610, 1743-1757`, `AdminRestrictionService.java:158-195, 338`, `PurchaseRequestService.java:107-166`, `VnpayService.java:177-288`, `OrderService.java:650-717`, `PaymentController.java:40-45`
  - **Nguyên nhân:** `INSERT notifications` tạo S-lock trên `users` xung đột với X-lock `User` ở `ListingService` và `AdminRestrictionService`; đồng thời `executeRestrictionLocked` khóa `Listing` (Bước 1) rồi mới khóa `Order` (Bước 2), ngược với chiều toàn hệ thống `Order -> Listing`.
  - **Cách sửa tối thiểu:** Gỡ `userRepository.findByIdForUpdate(sellerId)` thừa ở `ListingService.{update,delete,hide,restore,markSold}`; đảo Bước 2 (`Order -> Listing -> PaymentTransaction`) lên trước Bước 1 (`Listing -> PurchaseRequest`) trong `AdminRestrictionService.executeRestrictionLocked`; bọc `PaymentController.vnpayIpn` trả `{"RspCode":"99","Message":"Unknown error"}` khi gặp ngoại lệ khóa/lỗi bất ngờ.

- [x] **H13 `[V2]` — Lỗi MySQL `REPEATABLE READ` stale `ReadView` vô hiệu hóa `FOR UPDATE` ở 6 luồng**
  - **File & dòng:** `AdminRestrictionService.java:97-111, 152-260, 324-338, 440-515`, `ReportService.java:384-436`, `AdminDeliveryService.java:68-135, 330-361`, `AdminReturnShippingService.java:68-161`, `AdminListingModerationService.java:265-292`, `ListingTransactionEffectService.java:69-77`, `PurchaseRequestService.java:645-787`
  - **Nguyên nhân:** `SELECT` thường đầu tiên (như `findById(adminId)`) cố định `ReadView(T0)` trước khi gọi `FOR UPDATE`, làm các `SELECT` kiểm tra phía sau đọc snapshot cũ -> `E08` bỏ lọt `USER_REPORT PENDING`, `E05`/`E07` bỏ sót đơn hàng mới & trả `restrictionId = null`, `D05` giao hàng đè lên `CANCEL_REQUESTED`, `E11` ném 500 `Pending request count mismatch`, `C05` từ chối ngầm không gửi thông báo.
  - **Cách sửa tối thiểu:** Gắn `@Transactional(isolation = Isolation.READ_COMMITTED)` cho các hàm ghi nghiệp vụ trên.

- [x] **H14 `[V2]` — TOCTOU trong `AdminListingModerationService.hide` (`E11`) có thể bỏ sót đơn hàng mới thay thế trên bài bị ADMIN ẩn**
  - **File & dòng:** `AdminListingModerationService.java:267-307`, `VnpayService.java:82-98`, `AdminPickupService.java:118-139`
  - **Nguyên nhân:** L301 chỉ kiểm tra `order == null && listing.status == IN_TRANSACTION`, bỏ lọt trường hợp đơn cũ bị hủy và đơn mới thay thế trước khi khóa `listing`.
  - **Cách sửa tối thiểu:** Sau khi khóa `listing` (dưới `READ_COMMITTED`), truy vấn lại `findModerationOrderIds` và ném `MODERATION_CONCURRENT_CHANGE` nếu đơn đang mở hiện tại không khớp `order.getId()`; thêm check phòng thủ `!order.getListing().isAdminHidden()` ở `VnpayService.createPaymentUrl` và `AdminPickupService.pickupOrder`.

- [x] **H15 `[V2]` — `VnpayService.handleVnpayCallback` nuốt callback thành công `00/00` nếu giao dịch từng bị đánh dấu `FAILED`**
  - **File & dòng:** `src/main/java/com/revo/backend/payment/service/VnpayService.java:198-224`
  - **Nguyên nhân:** Nếu Return URL đến trước với `vnp_TransactionStatus != "00"` đánh dấu `tx = FAILED`, sau đó IPN chính thức `00/00` đến thì L205–208 trả `02` và bỏ qua hoàn toàn — không ghi `REFUND_REQUIRED` và không gửi cảnh báo hoàn tiền.
  - **Cách sửa tối thiểu:** Chuyển `FAILED` sang điều kiện `currentTxStatus == FAILED && !success` (giống `EXPIRED`) để callback `00/00` hợp lệ vẫn đi vào nhánh xử lý / `REFUND_REQUIRED`; không chốt `FAILED` sớm khi `vnp_TransactionStatus == "01"`.

- [x] **H16 `[V2]` — `C01 create` không khóa `User` khiến yêu cầu mua mới lọt qua FR-040 & `VnpayService.createPaymentUrl` thiếu check trạng thái `ACTIVE`**
  - **File & dòng:** `PurchaseRequestService.java:81-125`, `VnpayService.java:82-98`
  - **Nguyên nhân:** `C01 create` đọc `User.status` không khóa nên có thể commit `PurchaseRequest(PENDING)` song song với `E07`/`E05` đặt user sang `RESTRICTED`; `createPaymentUrl` chưa kiểm tra `buyer`/`seller` còn `ACTIVE`.
  - **Cách sửa tối thiểu:** Kiểm tra `buyer`/`seller` với khóa chia sẻ `FOR SHARE` (theo thứ tự `min(id) -> max(id)`) trước khi chèn `PurchaseRequest`; kiểm tra `buyer.status == ACTIVE && seller.status == ACTIVE` trong `VnpayService.createPaymentUrl`.

- [x] **H17 `[V2]` — `B03` (`GET /api/v1/listings/{listingId}`) chặn `ADMIN` bằng `404` cho bài `is_admin_hidden = true` và bài không công khai**
  - **File & dòng:** `src/main/java/com/revo/backend/listing/service/ListingService.java:265-325`
  - **Nguyên nhân:** `getDetail` chưa có nhánh cho `ADMIN ACTIVE`, trái với SRS §3.2 (*"chỉ chủ bài (seller) và ADMIN được xem nội dung"*).
  - **Cách sửa tối thiểu:** Khi `!isOwner && !publicVisible && !isRelatedBuyer && viewerId != null`, nếu `viewerId` là `ADMIN ACTIVE` thì trả `200 OK` (cờ thao tác chủ bài = `null`).

- [x] **H18 `[V2, V3]` — Cờ `detailAccessible` ở `ChatService` (`F02`/`F03`), `OrderService` (`C08`/`C09`) và `PurchaseRequestService` (`C02`/`C04`) lệch quyền `B03` thực tế**
  - **File & dòng:** `ChatService.java:657-672`, `OrderService.java:281-329`, `PurchaseRequestService.java:408-450`
  - **Nguyên nhân:** `ChatService` thiếu ngoại lệ người mua có đơn hợp lệ (`IN_TRANSACTION` & `SOLD + COMPLETED` khi seller `RESTRICTED`); `OrderService` & `PurchaseRequestService` thiếu nhánh `SOLD + COMPLETED` khi seller `RESTRICTED`; `PurchaseRequestService:417-423` đòi thêm `emailVerified`/`phone != null`.
  - **Cách sửa tối thiểu:** Đồng bộ cả 3 helper theo đúng quy tắc của `B03` (dùng truy vấn lô danh sách `listingId` có đơn xem được của `viewerId` trong `ChatService`).

- [x] **H19 `[V3]` — Retry song song cùng `clientMessageId` trong `F03 sendMessage` trả `409`/`422` thay vì `200 OK`**
  - **File & dòng:** `ChatService.java:321-342, 363-367, 410-414, 436-443`, `MessageRepository.java:20-24`
  - **Nguyên nhân:** Hai request giống hệt chạy song song cùng thấy `existing == null` trước khi khóa `User`; request thứ 2 không re-check idempotency (và bị `REPEATABLE READ` che mất) nên đụng `headObject` 404 (`422`) hoặc `uq_messages_sender_client` (`409`).
  - **Cách sửa tối thiểu:** Thêm query có khóa (`@Lock(PESSIMISTIC_READ)` + `@EntityGraph`) `findBySender_IdAndClientMessageIdForUpdate` và gọi lại ngay sau khi khóa `firstUser`/`secondUser` (trước kiểm tra hạn chế và `headObject`).

- [x] **H20 `[V3]` — Stale Hibernate L1 cache ở nhánh `conversationId` trong `F03 sendMessage` vô hiệu hóa `FOR UPDATE` với `AdminRestrictionService`**
  - **File & dòng:** `ChatService.java:346-353, 366-394`, `ConversationRepository.java:17-19`
  - **Nguyên nhân:** L347 gọi `findDetailById` (`@EntityGraph({"user1","user2"})`) nạp sẵn 2 entity `User` vào L1 cache; sau đó `findByIdForUpdate` vẫn trả về instance `User` cũ (`ACTIVE`) dù DB đã commit `RESTRICTED`.
  - **Cách sửa tối thiểu:** Thay L347 bằng query projection chỉ trả về scalar `(c.user1.id, c.user2.id)`.

- [x] **H21 `[V3]` — `RuntimeException` (`IllegalStateException`) & ghi đồng bộ `synchronized(session)` trên HTTP thread trong `ChatWebSocketHandler.sendEventToUsers`**
  - **File & dòng:** `ChatWebSocketHandler.java:68-100`, `ChatService.java:459-472, 532-540, 741-754`
  - **Nguyên nhân:** Chỉ bắt `IOException` nên `IllegalStateException` từ Tomcat làm lỗi HTTP 500 trên transaction `F03`/`F04` đã commit và cắt ngang fan-out; ghi đồng bộ trên HTTP thread dễ bị client chậm làm treo Tomcat.
  - **Cách sửa tối thiểu:** Bắt `IOException | RuntimeException` trong `sendEventToUsers` (và bọc `publishAfterCommit`); bọc session bằng `ConcurrentWebSocketSessionDecorator(session, 5_000, 64 * 1024, OverflowStrategy.TERMINATE)` và gửi qua `Executor` bất đồng bộ có giới hạn.

- [x] **H22 `[V3]` — WebSocket `/ws/chat` format `sentAt`/`seenAt` bằng `OffsetDateTime.toString()` làm rụng `:00` giây**
  - **File & dòng:** `ChatService.java:456-465, 529-538`
  - **Nguyên nhân:** Khi `second == 0 && nano == 0`, xuất `"2026-12-10T07:19Z"` lệch với REST JSON (`"2026-12-10T07:19:00Z"`).
  - **Cách sửa tối thiểu:** Truyền thẳng `OffsetDateTime` vào map sự kiện để `JsonMapper` serialize (hoặc dùng `DateTimeFormatter.ISO_OFFSET_DATE_TIME`).

- [x] **H23 `[V3]` — Tràn số nguyên `page * size > Integer.MAX_VALUE` gây HTTP 500 trên 8 service phân trang**
  - **File & dòng:** `NotificationService.java:43`, `AdminListingModerationService.java:89`, `ReportService.java:277, 348`, `AdminRestrictionListService.java:61`, `AdminCategoryService.java:64`, `AdminOrderService.java:65`, `AdminReturnListService.java:61`
  - **Nguyên nhân:** Không kiểm tra tràn `offset` khi truyền `?page=50000000&size=50`, làm Spring Data JPA ném runtime exception HTTP 500.
  - **Cách sửa tối thiểu:** Thêm `|| (long) page * size > Integer.MAX_VALUE` -> ném `400 INVALID_PAGINATION`.

- [x] **H24 `[V3]` — `C02`, `C03`, `C08` trả mảng thô `[...]` không phân trang — lệch hợp đồng API Spec V1.0**
  - **File & dòng:** `PurchaseRequestController.java:14, 46-64`, `SentPurchaseRequestPage.java`, `OrderController.java:29-47`, `OrderService.java:79-172`
  - **Nguyên nhân:** API Spec V1.0 quy định phân trang `{ items, page, size, totalElements, hasNext }`, trong khi code trả `List` không giới hạn (và để thừa DTO `SentPurchaseRequestPage`).
  - **Cách sửa tối thiểu:** Hoặc bổ sung phân trang chuẩn cho `C02`/`C03`/`C08` + cập nhật Flutter `TransactionService`, hoặc chốt hợp đồng mảng (kèm `LIMIT`) và xóa `SentPurchaseRequestPage.java`.

- [x] **H25 `[V3]` — Nguy cơ phần tử `null` trong `ReturnRequestResponse.evidenceImages` và `ListingDetailResponse.images[*].url` gây Dart `TypeError`**
  - **File & dòng:** `ReturnRequestService.java:385-389`, `ListingService.java:332-336`, `AdminListingModerationService.java:192-196`
  - **Nguyên nhân:** Map trực tiếp kết quả `presign*Url` mà không lọc `null` (và `ReturnRequestService:385` không check `evidenceImages != null`).
  - **Cách sửa tối thiểu:** Kiểm tra list khác `null` và lọc bỏ phần tử có URL `null`.

---

## [MEDIUM]

- [x] **M1 `[V1]` — `TimeZone.setDefault(UTC)` chỉ trong `main()` và thiếu `spring.jackson.time-zone=UTC`**
  - **File & dòng:** `src/main/java/com/revo/backend/BackendApplication.java:11-17`, `application.properties:10-11`
  - **Cách sửa tối thiểu:** Thêm `@PostConstruct` set UTC trong `BackendApplication` và thêm `spring.jackson.time-zone=UTC`.

- [x] **M2 `[V1]` — `OrderTimeoutConfig` không validate timeout `> 0`**
  - **File & dòng:** `src/main/java/com/revo/backend/config/OrderTimeoutConfig.java:16-32`
  - **Cách sửa tối thiểu:** Validate tất cả 7 tham số `> 0` trong constructor.

- [x] **M3 `[V1, V3]` — `ChatWebSocketHandler` có race condition làm rơi session, rò rỉ `Set` rỗng và thiếu giới hạn kết nối/user**
  - **File & dòng:** `ChatWebSocketHandler.java:30-46, 60-62, 83-114`
  - **Cách sửa tối thiểu:** Dùng `sessionsByUser.compute(userId, ...)` nguyên tử (trả `null` khi set rỗng), áp giới hạn tối đa kết nối/user (5–10), đóng session best-effort khi lỗi/transport error.

- [x] **M4 `[V1, V3]` — `/ws/chat`, `/conversations/**`, `/messages` chưa có rule `.hasRole("USER")` trong `SecurityConfig` & hardcode wildcard origin `"*"`**
  - **File & dòng:** `SecurityConfig.java:94-96`, `ChatService.java:281-377`, `WebSocketConfig.java:20-21`
  - **Cách sửa tối thiểu:** Thêm `.requestMatchers("/ws/chat", "/api/v1/conversations/**", "/api/v1/messages").hasRole("USER")` trong `SecurityConfig` và đưa WS origins ra property `${app.ws.allowed-origin-patterns:*}`.

- [x] **M5 `[V1]` — Thiếu cấu hình CORS trong `SecurityConfig`**
  - **File & dòng:** `src/main/java/com/revo/backend/config/SecurityConfig.java:35-100`
  - **Cách sửa tối thiểu:** Thêm bean `CorsConfigurationSource` cấu hình qua property và bật `.cors(...)`.

- [x] **M6 `[V1]` — `POST /api/v1/auth/password/reset` (và `changePassword`) không xóa trạng thái khóa đăng nhập tạm thời**
  - **File & dòng:** `src/main/java/com/revo/backend/auth/service/AuthService.java:751-766, 815-827`
  - **Cách sửa tối thiểu:** Gọi `user.clearLoginFailures()` trong `resetPassword` và `changePassword`.

- [x] **M7 `[V1, V2]` — `VnpayService`: trùng `txn_ref` cùng mili-giây, thiếu chặn trên giá (`long` overflow `* 100L`), và lỗi `vnp_ExpireDate == vnp_CreateDate` khi còn `< 1s`**
  - **File & dòng:** `VnpayService.java:96-125, 194`, `CreateListingRequest.java:26`, `CreatePurchaseRequestRequest.java:8`
  - **Cách sửa tối thiểu:** Nối thêm 6–8 ký tự hex ngẫu nhiên vào `txnRef`, kiểm tra `!nowUtc.plusSeconds(1).isBefore(expiresAtUtc)`, đặt giới hạn trần giá (kèm `Math.multiplyExact`).

- [x] **M8 `[V2]` — `VnpayService`: không xác minh `vnp_TmnCode` khi nhận callback & dùng `US_ASCII` thay `UTF_8` trong `buildSignedQuery`**
  - **File & dòng:** `VnpayService.java:140-164, 300-302`
  - **Cách sửa tối thiểu:** Kiểm tra `tmnCode.equals(allParams.get("vnp_TmnCode"))` sau xác thực HMAC và đổi `US_ASCII` -> `UTF_8`.

- [x] **M9 `[V2]` — `vnpay-return` không phân biệt được `SUCCESS` (qua IPN trước) với `REFUND_REQUIRED`**
  - **File & dòng:** `PaymentController.java:47-58`, `VnpayService.java:205-265`
  - **Cách sửa tối thiểu:** Bổ sung `paymentStatus` và `orderStatus` vào response của `vnpay-return` (giữ nguyên `vnpay-ipn` theo chuẩn VNPay).

- [x] **M10 `[V1]` — 5 endpoint quản trị ghi cột MySQL `TEXT` (65.535 bytes) không giới hạn độ dài**
  - **File & dòng:** `CreateRestrictionRequest.java:7` (và `AdminRestrictionController.java:31` thiếu `@Valid`), `ReleaseRestrictionRequest.java:5`, `AdminHideListingRequest.java:5`, `AdminUnhideListingRequest.java:4`, `RejectReturnRequest.java:7`
  - **Cách sửa tối thiểu:** Thêm `@Size(max = 2000)` trên 5 DTO, bổ sung `@Valid` ở `AdminRestrictionController:31` và kiểm tra ở tầng service.

- [x] **M11 `[V1]` — `ImageFormatInspector` chỉ bắt `IOException | IllegalArgumentException` — ảnh hỏng gây HTTP 500**
  - **File & dòng:** `src/main/java/com/revo/backend/media/service/MediaService.java:1080-1082`
  - **Cách sửa tối thiểu:** Rethrow `BusinessException` trước rồi bắt `IOException | RuntimeException` -> `throw invalidImage();`.

- [x] **M12 `[V1]` — Rò rỉ object R2 khi sửa ảnh bài đăng, nuốt log `SdkException` và bất nhất giữa 4 hàm presign**
  - **File & dòng:** `ListingService.java:856-881`, `MediaService.java:211-215, 580-587, 677`
  - **Cách sửa tối thiểu:** Đăng ký `afterCommit` xóa best-effort ảnh `listings/` bị gỡ trong `ListingService.update`; ghi `log.error` ở 7 nhánh bắt `SdkException`; chuẩn hóa regex và xử lý lỗi 4 hàm presign (kèm R2 Lifecycle Rule dọn `staging/`).

- [x] **M13 `[V1]` — `DeepSeekSuggestionClient` thiếu default `${DEEPSEEK_API_KEY:}`, nuốt log lỗi, parse JSON 2 lần, chưa bóc markdown fence & thiếu `isTextual()`**
  - **File & dòng:** `application.properties:45`, `DeepSeekSuggestionClient.java:48-60, 241-246, 283-326, 355-366`
  - **Cách sửa tối thiểu:** Đổi `${DEEPSEEK_API_KEY:}`, fail-fast `503 AI_UNAVAILABLE` khi key rỗng trước khi tải ảnh R2; truyền `responseRoot` đã parse vào `parseResponse(JsonNode)`, kiểm tra `isTextual()`, bóc code fence và ghi `log.warn` (không log `apiKey`).

- [x] **M14 `[V1]` — `AiSuggestionService` sai thứ tự kiểm tra trạng thái user & gọi `headObject` 2 lần cho mỗi ảnh upload**
  - **File & dòng:** `AiSuggestionService.java:72-82, 182-206`, `MediaService.java:716-740`
  - **Cách sửa tối thiểu:** Kiểm tra `!user.isEmailVerified() || status == PENDING_VERIFICATION` trước `status != ACTIVE`; bỏ `headObject` thừa thứ 2 trong `readImageForAi`.

- [x] **M15 `[V1]` — `EmailOtpSender` không log `MailException`, thiếu kiểm tra `app.mail.from`, và `EMAIL_PATTERN` quá lỏng**
  - **File & dòng:** `EmailOtpSender.java:19-25, 60-66`, `AuthService.java:45-46`
  - **Cách sửa tối thiểu:** Validate `app.mail.from` ở constructor, ghi `log.error` khi `MailException` (không log OTP), và siết regex / validate thêm `new InternetAddress(email, true)` ở `AuthService`.

- [x] **M16 `[V1, V3]` — 2 mã lỗi dư và 2 chỗ dùng mã lỗi sai ngữ nghĩa trong `ErrorCode`**
  - **File & dòng:** `ErrorCode.java:151-154, 604-606`, `AdminCategoryService.java:225-237`, `MediaService.java:122`
  - **Cách sửa tối thiểu:** Gỡ 2 mã dư (`UNSUPPORTED_IMAGE_TYPE`, `INVALID_PAYMENT_METHOD`) nếu không cần giữ contract; đổi `AdminCategoryService.validatePatchBody` sang `VALIDATION_ERROR`; điều chỉnh mã/thông điệp cho `purpose` ở `MediaService:122`.

- [x] **M17 `[V1]` — Xóa file `BackendApplication.java` thừa ở thư mục gốc**
  - **File & dòng:** `BackendApplication.java` (thư mục gốc, dòng 1–13)
  - **Cách sửa tối thiểu:** Xóa bản sao cũ, chỉ giữ `src/main/java/com/revo/backend/BackendApplication.java`.

- [x] **M18 `[V2]` — `AdminReturnShippingService.complete` (`D06`) so sánh `actualAt` với `recorded_at` thay vì `actual_at`**
  - **File & dòng:** `OrderRepository.java:445-473`, `AdminReturnShippingService.java:188-224`
  - **Cách sửa tối thiểu:** Trong `findReturnShippingCancellationBasis`, trích thêm `actual_at` và chọn `COALESCE(jt.actual_at, jt.recorded_at)`.

- [x] **M19 `[V2]` — Yêu cầu mua `PENDING` đã quá `expires_at` (chưa kịp sweep) bị phân loại sai thành `REJECTED`/`ENDED` và khóa nhầm `B08`–`B11`**
  - **File & dòng:** `ListingRepository.java:30-38, 85-94`, `ListingService.java:780, 1248, 1538, 1687`, `PurchaseRequestService.java:753-791`, `ListingTransactionEffectService.java:68-75`, `AdminRestrictionService.java:172-189`
  - **Cách sửa tối thiểu:** Gọi `expirePendingForListing(listingId, now)` trước khi kiểm tra/kết thúc/từ chối ở `B08`–`B11`, `C05`, `ListingTransactionEffectService`; lọc `expires_at >= UTC_TIMESTAMP(3)` trong `ListingRepository`; kiểm tra `now.isAfter(expiresAt)` trong `AdminRestrictionService:181`.

- [x] **M20 `[V2]` — Cron Scheduler mặc định 1 thread đơn và nguy cơ tắc lô `LIMIT 100` khi gặp bản ghi lỗi (poison-pill)**
  - **File & dòng:** `application.properties:22` và 6 lớp `*Job` (`PaymentExpirationJob`, `PickupExpirationJob`, `AutoCompletionJob`, `CodSettlementJob`, `ReturnHandoverExpirationJob`, `PurchaseRequestExpirationJob`)
  - **Cách sửa tối thiểu:** Thêm `spring.task.scheduling.pool.size=6` và bổ sung keyset cursor trượt qua bản ghi lỗi.

- [x] **M21 `[V2]` — `B08 update` từ chối giữ nguyên `categoryId` khi danh mục `INACTIVE`, và cờ `canEdit`/`lockReason` ở `B03`/`B04` mâu thuẫn với `B08` khi thiếu SĐT**
  - **File & dòng:** `ListingService.java:454-502, 724-735, 799-818`
  - **Cách sửa tối thiểu:** Chỉ kiểm tra `CategoryStatus.ACTIVE` khi `!newCategoryId.equals(listing.getCategory().getId())`; thêm `&& emailVerified && hasContactPhone` vào `canEdit` và cập nhật nhánh `lockReason`.

- [x] **M22 `[V3]` — `G04` thiếu `AND email_verified = 1`, và `E01 createReport` gọi R2 `headObject` trước khi kiểm tra `RESTRICTED`/`Role.USER`**
  - **File & dòng:** `AdminStatisticsRepository.java:17-31`, `ReportService.java:82-108, 170-187`
  - **Cách sửa tối thiểu:** Thêm `AND email_verified = 1` ở `fetchUserCounts()`; kiểm tra `reporter` (`Role.USER`, `emailVerified`), chặn `RESTRICTED` trên `USER_REPORT` và validate nhẹ trước khi gọi `validateEvidenceTokens`.

- [x] **M23 `[V3]` — `F01` Cursor Base64 cho qua năm ngoài miền MySQL `DATETIME(3)` (`< 1000` / `> 9999`), và thiếu `open-in-view=false` + `default_batch_fetch_size`**
  - **File & dòng:** `ChatService.java:778-786`, `application.properties:1-55`
  - **Cách sửa tối thiểu:** Từ chối `year < 1000 || year > 9999` bằng `400 INVALID_CURSOR`; thêm `spring.jpa.open-in-view=false` và `spring.jpa.properties.hibernate.default_batch_fetch_size=20`.

- [x] **M24 `[V3]` — Các điểm lệch hợp đồng API cho Flutter mức trung bình**
  - **File & dòng:**
    - `PrivateUserResponse.java:18-19`, `PublicUserProfileResponse.java:10` (`Instant` -> đổi sang `OffsetDateTime` UTC cho đồng nhất).
    - `ListingService.java:209-215` (`B02`/`B04`/`B05` khóa cứng `size == 20` -> mở `1..50`).
    - `SentPurchaseRequestItem.java:6-15`, `ReceivedPurchaseRequestItem.java:6-17`, `AdminOrderPageResponse.java:18-30` (bổ sung `paymentMethod`).
    - `MediaService.java:229-238` (`B06 previewUrl` luôn `null` -> ký URL ngắn hạn hoặc ghi rõ trong Spec).
    - `ReturnRequestService.java:740-742, 775-777, 842-844` (đổi lỗi mốc thời gian `D10`/`D11` từ `400` sang `422`).
    - `ListingDetailResponse.java:26-51` (ghi chú rõ `@JsonInclude(NON_NULL)` cho Flutter) & `CreateReturnRequest.java:17-22` (ghi chú rõ cấu trúc `evidenceImages: [{uploadToken}]` khác `E01`/`F03`).

---

## [LOW]

- [x] **L1 `[V1]` — `JwtSessionAuthenticationConverter` cấp token authenticated với `authorities = []` nếu `ADMIN` không `ACTIVE` và thiếu check `!emailVerified`** (`JwtSessionAuthenticationConverter.java:55-85`)
- [x] **L2 `[V1]` — Thiếu fail-fast credential rỗng ở `R2Config`/`VnpayService` và Swagger luôn `permitAll()`** (`R2Config.java:19-68`, `VnpayService.java:57-75`, `SecurityConfig.java:89-93`)
- [x] **L3 `[V1, V2, V3]` — `B09`–`B12` kiểm tra `403 NOT_LISTING_OWNER` trước `404 isDeleted()`, `AuthService.resendRegistration` lộ `userId`, và vài mã `ErrorCode` lệch nhẹ status (`SELF_CHAT_NOT_ALLOWED` 422 vs 403)** (`ListingService.java:1201, 1518, 1616, 1761`, `AuthService.java:292-303`, `ErrorCode.java:772`)
- [x] **L4 `[V1, V3]` — `OrderService.cancelOrder:756` thiếu `.withOffsetSameInstant(ZoneOffset.UTC)` và `AiSuggestionService:291` cắt tiêu đề theo code point thay vì UTF-16** (`OrderService.java:756-759`, `AiSuggestionService.java:291-295`)
- [x] **L5 `[V1]` — Các API đọc dành cho `USER` trả `200 []` cho `ADMIN`** (`ListingService.java:1265`, `PurchaseRequestService.java:213, 256`, `OrderService.java:79`, `ReportService.java:270`)
- [x] **L6 `[V2]` — `PurchaseRequestService.toAcceptResponse` dùng `createdAt` thay vì `getPickupBaseTime()` cho `pickupDeadline` của đơn `ONLINE`** (`PurchaseRequestService.java:876-878`)
- [x] **L7 `[V2]` — Hủy đơn `ONLINE` đã thanh toán (`HELD -> REFUNDED`) chưa append sự kiện `COD_REFUNDED` và chưa gửi `Notification.codRefunded`** (`OrderService.java:705-719`, `PickupExpirationService.java:110-158`, `ListingTransactionEffectService.java:126-170`, `AdminRestrictionService.java:224-251`, `AdminReturnShippingService.java:279-343`)
- [x] **L8 `[V2]` — `E11 hide` idempotent retry trả `returnShippingPending = false`, `D05b` idempotency thiếu check `actor_type == 'ADMIN'`, `D06` trả nhầm mã lỗi cho đơn hủy trước pickup** (`AdminListingModerationService.java:316-324`, `AdminDeliveryService.java:361-368`, `AdminReturnShippingService.java:120-134`)
- [x] **L9 `[V2]` — Kiểm tra phòng thủ nhỏ ở `Order.cancelBeforePickup`, `ReturnRequestService.rejectReturn`, và `OrderRepository.findExpiredPickupOrderIds` (`ONLINE` ordering)** (`Order.java:268-270`, `ReturnRequestService.java:1031-1055`, `OrderRepository.java:559`)
- [x] **L10 `[V3]` — `G04` dùng `@RequestParam Map<String, String>` gây lỗi giao diện Swagger UI** (`AdminStatisticsController.java:26-33` — đổi sang `HttpServletRequest`)
- [x] **L11 `[V3]` — Thiếu `!isEmailVerified()` trên target user ở `E01`/`E05`, và `G01` `q` chưa chuẩn hóa NFC / `G02`–`G03` chỉ trim ASCII** (`ReportService.java:195-198`, `AdminRestrictionService.java:100-103`, `AdminCategoryService.java:243-252, 276-293`)
- [x] **L12 `[V3]` — Khác tên trường nhỏ (`F01 hasNext` vs `F02 hasMore`, `SharedListingRef.isAccessible` vs `ListingRef.detailAccessible`) và `E06` dùng `INVALID_FILTER` thay vì `INVALID_PAGINATION`** (`ChatMessageResponse.java:23`, `MessageHistoryResponse.java:6`, `AdminRestrictionListService.java:61-65, 132, 163`)
- [x] **L13 `[V3]` — `GlobalExceptionHandler` bỏ qua `getGlobalErrors()` & không gắn `X-Request-ID` ở nhánh fallback; `F03` trả `422` cho bài ẩn; `B07` `BigDecimal` vs `Long`; `ListingService` parse enum phân biệt hoa/thường** (`GlobalExceptionHandler.java:43-53, 106-116`, `ChatService.java:397-407`, `CreateListingRequest.java:26`, `ListingService.java:244, 985, 1278, 1405`)
- [x] **L14 `[V1, V2, V3]` — Dọn dẹp nhỏ (`pom.xml` Kotlin thừa, import/biến trùng, join thừa `MessageRepository:34`/`OrderRepository:207`, loopback IPv6 `::1` ở `PaymentController:29-34`, raw `ResponseEntity`, `spring.mail.default-encoding=UTF-8`)** (`pom.xml:30-31`, `AuthService.java:21-39`, `ListingService.java:34-49`, `PaymentTransaction.java:3-6`, `AdminRestrictionService.java:365-366`, `PaymentController.java:29-48`, `MessageRepository.java:34`, `OrderRepository.java:207-208`)

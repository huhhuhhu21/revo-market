# REVO — TÀI LIỆU ĐẶC TẢ REST API & WEBSOCKET THỐNG NHẤT (V1.2)

**Phiên bản:** 1.2.2 (Đồng bộ 100% với SRS V1.4.2 & mã nguồn Backend Spring Boot 4.1.2 / Java 25 sau Đợt 1–9)  
**Ngày cập nhật:** 25/12/2026  
**Nền tảng:** Flutter Android · Spring Boot 4.1.2 (Java 25, Hibernate 7, Jackson 3 `tools.jackson.*`) · MySQL 8 (17 bảng, UTC) · Cloudflare R2 · VNPay Sandbox · DeepSeek AI (`deepseek-flash`) · Mailpit  
**Base URL REST:** `/api/v1`  
**WebSocket Endpoint:** `/ws/chat`  
**Tổng số endpoint:** **84 REST Endpoint + 1 WebSocket (`/ws/chat`)**  
**Swagger UI (Local):** `http://localhost:8080/swagger-ui/index.html` (bật/tắt qua `app.swagger.enabled`)

---

## Lịch sử thay đổi (Changelog)

| Phiên bản | Ngày | Tóm tắt thay đổi |
|---|---|---|
| **V1.0** | 10/12/2026 | Bản đặc tả thống nhất 74 REST endpoint + 1 WebSocket `/ws/chat`. |
| **V1.1** | 13/12/2026 | Thêm Nhóm L (`L01–L02`), ràng buộc 102 phường/xã TP.HCM, phí giao hàng & phí sàn theo bậc giá có trần, chỉ số uy tín công khai `A14`, doanh thu sàn `G04`, 169 mã `ErrorCode` (76 REST + 1 WS). |
| **V1.1.1** | 15/12/2026 | Thêm `D04b POST /api/v1/admin/orders/{orderId}/pickup-failed` (`cancel_code = PICKUP_FAILED`, tổng 9 giá trị), nâng tổng lên 77 REST + 1 WS. |
| **V1.2.1** | 23/12/2026 | **Bổ sung Video (<30 giây, tối đa 30 MB) cho 3 luồng & Sửa lỗi đồng nhất (+1 REST → 84 REST + 1 WS, 181 mã `ErrorCode`):**<br>- **Media Video (`B06b POST /api/v1/media/videos`):** Hỗ trợ MP4/MOV/WebM kiểm tra magic bytes & thời lượng `< 30s` thuần Java (không dùng FFmpeg/JAVE), streaming ra file tạm (tối đa 30 MB), timeout R2 riêng 30s/60s, Presigned GET URL 30 phút. Chỉ hỗ trợ 3 `purpose`: `LISTING_VIDEO` (`USER ACTIVE`), `RETURN_EVIDENCE_VIDEO` & `REPORT_EVIDENCE_VIDEO` (`USER ACTIVE` & `RESTRICTED`). **Chat (`F01–F03`) không cho phép gửi video** (`CHAT_VIDEO` bị từ chối `400 VALIDATION_ERROR`).<br>- **Tích hợp 3 luồng:** Bài đăng (`B07`/`B08`/`B03`/`E10`: `videoUploadToken`/`videoUrl`, dọn video cũ best-effort sau commit); Trả hàng & Phản biện (`D01` nhận ≥1 ảnh hoặc 1 video, `D01b AGREE` cấm video, `D01b DISPUTE` tùy chọn 0–1 video, `D02`/`D07` trả `evidenceVideoUrl`/`sellerEvidenceVideoUrl`); Báo cáo/Khiếu nại (`E01–E04`: `evidenceVideoUploadToken`/`evidenceVideoUrl`, `USER_REPORT` chấp nhận chỉ video).<br>- **Sửa lỗi đồng nhất:** `C10` (`IN_TRANSIT`) chỉ coi là idempotent retry khi `actor_type == "BUYER"`; `E01` gộp kiểm tra trùng và đẩy xác thực R2 sau kiểm tra nghiệp vụ DB; `B08`/`B09` kiểm tra chặt `listingId` (`[0-9]+`); `B13` hạ `listedPrice`/`itemCondition` sai định dạng từ AI về `null` kèm `warnings` thay vì `503`; `GlobalExceptionHandler` ánh xạ lỗi multipart trên `/api/v1/media/videos` về `VIDEO_TOO_LARGE` (`413`) và `INVALID_VIDEO` (`400`); thêm `VIDEO_TOO_LONG` (`422`). |
| **V1.2.2** | 25/12/2026 | **Đợt 9 — Đồng bộ hoàn thiện nghiệp vụ & UX (84 REST + 1 WS, 181 mã `ErrorCode`):**<br>- **Tài khoản `RESTRICTED` & SĐT OTP (`A09`, `A11`, `A12`, `A13`, `A14`, `B03`):** Chặn `RESTRICTED` sửa hồ sơ (`A11`), đổi mật khẩu (`A09`) và gửi/xác thực OTP SĐT (`A12–A13`) bằng `403 ACCOUNT_RESTRICTED`; thông điệp trùng SĐT trên `A12`/`A13` trả `"Số điện thoại đã được sử dụng."`; bổ sung `status` và `isRestricted` vào `A14` (`PublicUserProfileResponse`) và `B03` (`SellerInfo`).<br>- **Bài đăng (`B03`, `B07`, `B08`, `E10`):** Bổ sung `pickupAddressLine` (bắt buộc ở `B07`, ≤255 ký tự, không qua `ContactLeakFilter`; `B03` chỉ trả cho chủ bài và `ADMIN ACTIVE`, `E10` trả đầy đủ); bổ sung `myPendingPurchaseRequestId` trên `B03`.<br>- **Uy tín, Đơn hàng & Khiếu nại (`A14`, `C08`, `D03`, `E01`):** `completedSalesCount` và `completedPurchasesCount` chỉ tính đơn **`COMPLETED` VÀ `SETTLED`**; `C08` (`OrderCardResponse`) thêm `returnRequestId`, `returnStatus`, `hasCancellationPending`; `D03` (`GET /admin/orders`) hỗ trợ lọc `status=CANCEL_PENDING`; `E01` (`ORDER_COMPLAINT`) chỉ cho phép người mua (`403 FORBIDDEN` nếu người bán gửi).<br>- **Lọc Chat (`F03`):** Chuyển từ chặn cứng `422 CONTACT_INFO_NOT_ALLOWED` sang tự động che (`ContactLeakFilter.mask`) thành `***` và gửi bình thường (`201 Created`). |

---

# PHẦN I — QUY ƯỚC CHUNG & DANH MỤC API

## 1. Hợp đồng kỹ thuật dùng chung

| Hạng mục | Quy ước áp dụng trong toàn bộ hệ thống |
|---|---|
| **Giao thức & JSON** | HTTPS (HTTP ở local); UTF-8; JSON `camelCase` (Jackson 3); upload ảnh `B06` dùng `multipart/form-data`. CORS cấu hình qua `app.cors.allowed-origin-patterns` và mở header `X-Request-ID`. |
| **Xác thực** | Header `Authorization: Bearer <accessToken>` (JWT chứa `sub` = `userId`, `sid` = `refresh_tokens.id`, `exp`). Backend kiểm tra `emailVerified`, trạng thái tài khoản (`ADMIN` phải `ACTIVE`) và phiên `sid` chưa bị thu hồi trên cả HTTP REST và WebSocket handshake. |
| **Phân quyền** | `PUBLIC`, `AUTH`, `USER` (`role = USER`, chặn ADMIN bằng `403`), `ADMIN` (`role = ADMIN && status = ACTIVE`). Truy cập trái phép tài nguyên riêng tư (đơn hàng, yêu cầu mua, báo cáo, hội thoại, thông báo) luôn trả `404`. |
| **Múi giờ** | Đồng bộ tuyệt đối **UTC (`+00:00`)** ở JVM, JDBC, Hibernate, Jackson và MySQL. Mọi thời điểm trên REST và WebSocket đều theo chuẩn **ISO-8601 UTC đuôi `Z`**. Riêng `vnp_CreateDate`/`vnp_ExpireDate` gửi sang VNPay đổi sang `Asia/Ho_Chi_Minh`. |
| **Tiền tệ & Biểu phí** | Số nguyên VND (`long` / `BIGINT UNSIGNED`). Phí giao hàng: `15.000` / `25.000` / `35.000 VND`. Phí sàn trên `transactionPrice`: `<100k: 10.00%`, `100k..1M: 5.00%`, `>1M: 3.00%` (`HALF_UP`, trần `150.000 VND`). Tổng thanh toán: `codAmount = transactionPrice + shippingFee`. Phí chuyển hoàn = `0 VND`. |
| **Phân trang** | Danh sách thường: `{ items, page, size, totalElements, hasNext }` (`page >= 0`, chặn tràn `page * size > Integer.MAX_VALUE` → `400 INVALID_PAGINATION`). Chat `F01` dùng cursor (`hasNext`, `nextCursor`); Chat `F02` dùng `beforeId`/`afterId`. |
| **Response thành công** | Trả DTO trực tiếp (không bọc `data`); `204 No Content` không có body. |
| **Response lỗi chuẩn** | Mọi lỗi đều gắn header `X-Request-ID` và trả khung:<br>`{"error":{"code":"...","message":"...","details":[],"requestId":"..."}}` |
| **Thứ tự khóa DB** | C01: `User[S] (min → max) → Listing[X]`; hủy/kiểm duyệt/hạn chế/VNPay: `Order → Listing`; trả hàng: `Order → ReturnRequest`; VNPay: `Order → PaymentTransaction`; Chat F03: `min(userId) → max(userId)`. |

## 2. Danh mục đầy đủ API (84 REST Endpoint + 1 WebSocket)

| Nhóm | Mã | Method | Đường dẫn (sau `/api/v1`) | Quyền |
|---|---|---|---|---|
| 01 | A01 | `POST` | `/auth/register` | PUBLIC |
| 01 | A02 | `POST` | `/auth/register/verify` | PUBLIC |
| 01 | A03 | `POST` | `/auth/register/resend` | PUBLIC |
| 01 | A04 | `POST` | `/auth/login` | PUBLIC |
| 01 | A05 | `POST` | `/auth/refresh` | PUBLIC (`refreshToken`) |
| 01 | A06 | `POST` | `/auth/logout` | AUTH |
| 01 | A07 | `POST` | `/auth/password/forgot` | PUBLIC |
| 01 | A08 | `POST` | `/auth/password/reset` | PUBLIC |
| 01 | A09 | `PATCH` | `/users/me/password` | AUTH (`ACTIVE`) |
| 01 | A10 | `GET` | `/users/me` | AUTH |
| 01 | A11 | `PATCH` | `/users/me` | AUTH (`ACTIVE`) |
| **01** | **A12** | **`POST`** | **`/users/me/phone/send-otp`** | **USER ACTIVE** |
| **01** | **A13** | **`POST`** | **`/users/me/phone/verify-otp`** | **USER ACTIVE** |
| 01 | A14 | `GET` | `/users/{userId}/public-profile` | PUBLIC |
| **01** | **U01** | **`GET`** | **`/users/me/statistics`** | **USER (ACTIVE & RESTRICTED)** |
| 02 | B01 | `GET` | `/categories` | PUBLIC |
| 02 | B02 | `GET` | `/listings` | PUBLIC |
| 02 | B03 | `GET` | `/listings/{listingId}` | PUBLIC / Chủ bài / ADMIN |
| 02 | B04 | `GET` | `/users/me/listings` | USER |
| 02 | B05 | `GET` | `/users/{userId}/listings` | PUBLIC |
| 02 | B06 | `POST` | `/media/images` | USER theo `purpose` |
| **02** | **B06b** | **`POST`** | **`/media/videos`** | **USER theo `purpose` (không gồm Chat)** |
| 02 | B07 | `POST` | `/listings` | USER ACTIVE (`phoneVerified`) |
| 02 | B08 | `PATCH` | `/listings/{listingId}` | Chủ bài ACTIVE (`phoneVerified`) |
| 02 | B09 | `DELETE` | `/listings/{listingId}` | Chủ bài ACTIVE |
| 02 | B10 | `POST` | `/listings/{listingId}/hide` | Chủ bài ACTIVE |
| 02 | B11 | `POST` | `/listings/{listingId}/restore` | Chủ bài ACTIVE (`phoneVerified`) |
| 02 | B12 | `POST` | `/listings/{listingId}/mark-sold` | Chủ bài ACTIVE |
| 02 | B13 | `POST` | `/ai/listing-suggestions` | USER ACTIVE (`phoneVerified`) |
| L | L01 | `GET` | `/locations/wards` | PUBLIC |
| L | L02 | `GET` | `/locations/shipping-fee` | PUBLIC (tùy chọn JWT) |
| 03 | C01 | `POST` | `/purchase-requests` | USER ACTIVE (`phoneVerified`) |
| 03 | C02 | `GET` | `/purchase-requests/sent` | USER |
| 03 | C03 | `GET` | `/purchase-requests/received` | USER |
| 03 | C04 | `GET` | `/purchase-requests/{requestId}` | Buyer / Seller |
| 03 | C05 | `POST` | `/purchase-requests/{requestId}/accept` | Seller ACTIVE (`phoneVerified`) |
| 03 | C06 | `POST` | `/purchase-requests/{requestId}/reject` | Seller ACTIVE (`phoneVerified`) |
| 03 | C07 | `POST` | `/purchase-requests/{requestId}/withdraw` | Buyer |
| 03 | C08 | `GET` | `/orders` | USER |
| 03 | C09 | `GET` | `/orders/{orderId}` | Buyer / Seller / ADMIN |
| 03 | C10 | `POST` | `/orders/{orderId}/cancel` | Buyer / Seller (khóa seller lúc `PENDING_PAYMENT`) |
| 03 | C11 | `POST` | `/orders/{orderId}/confirm-completion` | Buyer |
| 03 | P01 | `POST` | `/orders/{orderId}/payments/create` | Buyer ACTIVE |
| 03 | P02 | `GET` | `/payments/vnpay-ipn` | PUBLIC (HMAC-SHA512) |
| 03 | P03 | `GET` | `/payments/vnpay-return` | PUBLIC (HMAC-SHA512) |
| 04 | D01 | `POST` | `/orders/{orderId}/returns` | Buyer (ACTIVE & RESTRICTED) |
| **04** | **D01b** | **`POST`** | **`/orders/{orderId}/returns/seller-response`** | **Seller (ACTIVE & RESTRICTED)** |
| 04 | D02 | `GET` | `/orders/{orderId}/returns` | Buyer / Seller / ADMIN |
| 04 | D03 | `GET` | `/admin/orders` | ADMIN ACTIVE |
| 04 | D04 | `POST` | `/admin/orders/{orderId}/pickup` | ADMIN ACTIVE |
| 04 | D04b | `POST` | `/admin/orders/{orderId}/pickup-failed` | ADMIN ACTIVE |
| 04 | D05 | `POST` | `/admin/orders/{orderId}/deliver` | ADMIN ACTIVE |
| 04 | D05b | `POST` | `/admin/orders/{orderId}/delivery-failed` | ADMIN ACTIVE |
| 04 | D06 | `POST` | `/admin/orders/{orderId}/return-shipping/complete` | ADMIN ACTIVE |
| **04** | **D06b** | **`POST`** | **`/admin/orders/{orderId}/settle-cod`** | **ADMIN ACTIVE** |
| 04 | D07 | `GET` | `/admin/returns` | ADMIN ACTIVE |
| 04 | D08 | `POST` | `/admin/returns/{returnId}/approve` | ADMIN ACTIVE |
| 04 | D09 | `POST` | `/admin/returns/{returnId}/reject` | ADMIN ACTIVE |
| 04 | D10 | `POST` | `/admin/returns/{returnId}/handover` | ADMIN ACTIVE |
| 04 | D11 | `POST` | `/admin/returns/{returnId}/receipt` | ADMIN ACTIVE |
| 05 | E01 | `POST` | `/reports` | USER (`ORDER_COMPLAINT` chỉ Buyer; `RESTRICTED` chỉ `ORDER_COMPLAINT`) |
| 05 | E02 | `GET` | `/reports/mine` | USER |
| 05 | E03 | `GET` | `/reports/{reportId}` | Người gửi / ADMIN |
| 05 | E04 | `GET` | `/admin/reports` | ADMIN ACTIVE |
| 05 | E05 | `POST` | `/admin/reports/{reportId}/resolve` | ADMIN ACTIVE |
| 05 | E06 | `GET` | `/admin/restrictions` | ADMIN ACTIVE |
| 05 | E07 | `POST` | `/admin/users/{userId}/restrictions` | ADMIN ACTIVE |
| 05 | E08 | `POST` | `/admin/restrictions/{restrictionId}/release` | ADMIN ACTIVE |
| 05 | E09 | `GET` | `/admin/listings` | ADMIN ACTIVE |
| 05 | E10 | `GET` | `/admin/listings/{listingId}` | ADMIN ACTIVE |
| 05 | E11 | `POST` | `/admin/listings/{listingId}/hide` | ADMIN ACTIVE |
| 05 | E12 | `POST` | `/admin/listings/{listingId}/unhide` | ADMIN ACTIVE |
| **05** | **E13** | **`GET`** | **`/admin/users`** | **ADMIN ACTIVE** |
| 06 | F01 | `GET` | `/conversations` | USER (gồm `RESTRICTED`) |
| 06 | F02 | `GET` | `/conversations/{conversationId}/messages` | Thành viên hội thoại (`USER`) |
| 06 | F03 | `POST` | `/messages` | USER ACTIVE |
| 06 | F04 | `POST` | `/conversations/{conversationId}/read` | Thành viên hội thoại (`USER`) |
| 06 | F05 | `GET` | `/notifications` | AUTH |
| 06 | F06 | `PATCH` | `/notifications/{notificationId}/read` | Chủ thông báo |
| 06 | F07 | `GET` | `/notifications/unread-count` | AUTH |
| 06 | WS | `WS` | `/ws/chat` (ngoài `/api/v1`) | USER (JWT Header) |
| 07 | G01 | `GET` | `/admin/categories` | ADMIN ACTIVE |
| 07 | G02 | `POST` | `/admin/categories` | ADMIN ACTIVE |
| 07 | G03 | `PATCH` | `/admin/categories/{categoryId}` | ADMIN ACTIVE |
| 07 | G04 | `GET` | `/admin/statistics` | ADMIN ACTIVE |

---

# PHẦN II — ĐẶC TẢ CHI TIẾT THEO TỪNG NHÓM

## Nhóm 01 — Xác thực, OTP Email/SĐT, Hồ sơ, Uy tín công khai & Thống kê cá nhân (`A01–A14`, `U01`)

- **A01–A03 (`/auth/register`, `/verify`, `/resend`):** Giữ nguyên hợp đồng V1.1 (OTP 6 số 5p, tối đa 5 lần sai, giãn cách 60s; `A03` ẩn ADMIN bằng `404 ACCOUNT_NOT_FOUND`).
- **A04 `POST /auth/login` (`200 OK`):** Body `{ "login", "password" }`. Đăng nhập bằng SĐT yêu cầu `phoneVerified == true` (nếu chưa xác minh trả `401 INVALID_CREDENTIALS`). Trả `AuthSessionResponse`:
  ```json
  {
    "accessToken": "<jwt>",
    "refreshToken": "<opaque>",
    "tokenType": "Bearer",
    "expiresInSeconds": 900,
    "user": {
      "id": 12,
      "role": "USER",
      "status": "ACTIVE",
      "fullName": "Nguyễn Văn A",
      "emailVerified": true,
      "phoneVerified": true
    }
  }
  ```
- **A05–A09 (`/auth/refresh`, `/logout`, `/password/forgot`, `/password/reset`, `/users/me/password`):** Giữ nguyên V1.1 (`A05` trả kèm `user.phoneVerified`; `A09` chặn tài khoản `RESTRICTED` bằng `403 ACCOUNT_RESTRICTED`; `logout`/đổi/đặt lại mật khẩu ngắt WebSocket mã `1008`).
- **A10 `GET /users/me` (`200 OK`):** Trả `PrivateUserResponse` (bổ sung `phoneVerified` ngay sau `emailVerified`):
  ```json
  {
    "id": 12,
    "role": "USER",
    "status": "ACTIVE",
    "fullName": "Nguyễn Văn A",
    "email": "a@example.com",
    "phone": "0912345678",
    "emailVerified": true,
    "phoneVerified": true,
    "avatarUrl": null,
    "addressLine": "123 Lê Lợi",
    "province": "Thành phố Hồ Chí Minh",
    "ward": "Phường Bến Thành",
    "createdAt": "2026-12-13T07:00:00Z",
    "updatedAt": "2026-12-23T07:05:00Z"
  }
  ```
- **A11 `PATCH /users/me` (`200 OK`, `ACTIVE`):** JSON patch whitelist gồm `fullName`, `avatarUrl`, `addressLine`, `province`, `ward`. **Đã loại bỏ `"phone"`** (gửi `"phone"` trả `400 VALIDATION_ERROR`; phải đổi/xác minh qua `A12–A13`). Tài khoản `RESTRICTED` bị chặn bằng `403 ACCOUNT_RESTRICTED`. Kiểm tra địa giới 102 phường/xã TP.HCM khi patch chứa `province` hoặc `ward`.
- **A12 `POST /users/me/phone/send-otp` (`202 Accepted`, `USER ACTIVE`) *(Cập nhật V1.2.2)*:**
  - Body `SendPhoneOtpRequest`: `{ "phone": "0912345678" }` (định dạng `0[0-9]{9}` hoặc `+84[0-9]{9}`).
  - Gửi OTP 6 chữ số qua `MailpitSmsOtpSender` tới hộp thư giả lập `sms.<phone-khong-dau-cong>@revo.local` (hiệu lực 300s, cooldown 60s). Không ghi sớm `users.phone` để chống chiếm dụng SĐT.
  - Response `SendPhoneOtpResponse`:
    ```json
    {
      "verification": {
        "channel": "SMS",
        "maskedTarget": "09******78",
        "expiresInSeconds": 300,
        "resendAfterSeconds": 60
      }
    }
    ```
  - Mã lỗi: `400 VALIDATION_ERROR`, `403 FORBIDDEN` (ADMIN), `403 ACCOUNT_NOT_VERIFIED`, `403 ACCOUNT_RESTRICTED`, `409 PHONE_ALREADY_VERIFIED`, `409 CONTACT_ALREADY_USED` (thông điệp `"Số điện thoại đã được sử dụng."`), `429 OTP_RESEND_TOO_SOON`, `503 OTP_DELIVERY_UNAVAILABLE`.
- **A13 `POST /users/me/phone/verify-otp` (`200 OK`, `USER ACTIVE`) *(Cập nhật V1.2.2)*:**
  - Body `VerifyPhoneOtpRequest`: `{ "phone": "0912345678", "otp": "123456" }`.
  - Xác thực `target_otp == phone`, đối chiếu `code_hash`, kiểm tra lại xung đột SĐT, cập nhật `users.phone` và `phone_verified = true`, trả `PrivateUserResponse`.
  - Mã lỗi: `400 VALIDATION_ERROR`, `403 FORBIDDEN`, `403 ACCOUNT_NOT_VERIFIED`, `403 ACCOUNT_RESTRICTED`, `409 CONTACT_ALREADY_USED` (thông điệp `"Số điện thoại đã được sử dụng."`), `422 OTP_INVALID`/`OTP_EXPIRED`/`OTP_ALREADY_USED`, `429 OTP_ATTEMPTS_EXCEEDED` (vẫn persist `failed_attempts`).
- **A14 `GET /users/{userId}/public-profile` (`200 OK`):** Trả `PublicUserProfileResponse` (KHÔNG chứa `phoneVerified`), bổ sung `status` (`"ACTIVE"` | `"RESTRICTED"`) và `isRestricted` (`boolean`). Cả `completedSalesCount` và `completedPurchasesCount` chỉ tính đơn **`COMPLETED` AND `SETTLED`**; `buyerFaultCanceledCount` gồm `BUYER_CANCEL_BEFORE_PICKUP`, `DELIVERY_FAILED`, `BUYER_CANCEL_IN_TRANSIT`, `PAYMENT_EXPIRED`; `sellerFaultCanceledCount` gồm `SELLER_CANCEL_BEFORE_PICKUP`, `PICKUP_EXPIRED`, `PICKUP_FAILED`.
- **U01 `GET /users/me/statistics` (`200 OK`, `USER ACTIVE` & `RESTRICTED`) *(Mới V1.2)*:**
  - Chặn chưa đăng nhập (`401 UNAUTHORIZED`), chặn `ADMIN` (`403 FORBIDDEN`), chặn chưa xác minh email (`403 ACCOUNT_NOT_VERIFIED`).
  - Query: `period` (mặc định `ALL`; chỉ chấp nhận `ALL`, `7D`, `30D`, `THIS_MONTH`, không phân biệt hoa/thường; sai → `400 INVALID_FILTER`).
  - Response `UserStatisticsResponse`:
    ```json
    {
      "period": "30D",
      "fromAt": "2026-11-23T09:30:00Z",
      "toAt": "2026-12-23T09:30:00Z",
      "selling": {
        "listings": { "total": 10, "available": 4, "inTransaction": 1, "hidden": 1, "sold": 4 },
        "pendingReceivedRequests": 2,
        "orders": { "total": 5, "processing": 1, "completed": 3, "canceled": 1, "returned": 0 },
        "finance": {
          "settledPayoutVnd": 2890000,
          "pendingPayoutVnd": 665000,
          "totalPlatformFeeVnd": 110000,
          "completedGmvVnd": 3500000
        }
      },
      "buying": {
        "pendingSentRequests": 1,
        "orders": { "total": 4, "processing": 1, "completed": 1, "canceled": 1, "returned": 1 },
        "finance": {
          "completedSpentVnd": 1025000,
          "heldAmountVnd": 325000,
          "refundedAmountVnd": 1050000
        }
      }
    }
    ```
  - `selling.listings`, `selling.pendingReceivedRequests`, `buying.pendingSentRequests` là ảnh chụp hiện tại (không cắt theo `period`, loại trừ bài `is_deleted = 1` và yêu cầu `PENDING` đã quá `expires_at`); `orders` và `finance` lọc theo `created_at >= fromAt` (UTC).

---

## Nhóm L — Địa giới hành chính TP.HCM & Tính phí giao hàng (`L01–L02`)

- **L01 `GET /locations/wards` (`PUBLIC`, `200 OK`):** Giữ nguyên V1.1 (102 phường/xã TP.HCM, lọc `zone`, `q`).
- **L02 `GET /locations/shipping-fee` (`PUBLIC` / tùy chọn JWT, `200 OK`):** Giữ nguyên V1.1 (2 chế độ: `listingId + deliveryWard` hoặc `fromWard + toWard`).

---

## Nhóm 02 — Danh mục công khai, Bài đăng chi tiết, Ảnh & AI (`B01–B13`)

- **B01 `GET /categories` (`200 OK`):** Giữ nguyên V1.1.
- **B02 `GET /listings` (`200 OK`):** Query `q` tìm kiếm trên `title`, `description` và **`brand`**. Mỗi `ListingCard` bổ sung 3 trường gọn: `conditionGrade`, `brand`, `allowNegotiation`.
- **B03 `GET /listings/{listingId}` (`200 OK`):** `ListingDetailResponse` bổ sung đủ 8 trường mô tả chi tiết, `pickupAddressLine` (`@JsonInclude(NON_NULL)` — **chỉ trả cho chủ bài hoặc `ADMIN ACTIVE`**, ẩn với người xem công khai), `myPendingPurchaseRequestId` (`@JsonInclude(NON_NULL)` — ID yêu cầu mua `PENDING` còn hạn của người xem hiện tại trên bài `AVAILABLE`, nếu có), và mở rộng `seller` thêm `joinedAt`, `reputation` (`SellerReputation`, KHÔNG chứa `phoneVerified`), `status`, `isRestricted`:
  ```json
  {
    "id": 15,
    "seller": {
      "id": 12,
      "fullName": "Nguyễn Văn A",
      "avatarUrl": null,
      "joinedAt": "2026-12-13T07:00:00Z",
      "reputation": {
        "completedSalesCount": 5,
        "returnedSalesCount": 0,
        "sellerFaultCanceledCount": 0,
        "fulfillmentRate": 100.0
      },
      "status": "ACTIVE",
      "isRestricted": false
    },
    "category": { "id": 1, "name": "Điện tử", "status": "ACTIVE" },
    "title": "Tai nghe Sony WH-1000XM5",
    "description": "Âm thanh tốt, pin còn khỏe",
    "listedPrice": 4500000,
    "itemCondition": "USED",
    "conditionGrade": "LIKE_NEW",
    "brand": "Sony",
    "warrantyType": "MANUFACTURER",
    "warrantyUntil": "2027-06-30",
    "includedAccessories": "Hộp đựng và cáp sạc zin",
    "hasDefects": false,
    "knownDefects": null,
    "allowNegotiation": true,
    "province": "Thành phố Hồ Chí Minh",
    "ward": "Phường Bến Thành",
    "pickupAddressLine": "123 Lê Lợi",
    "status": "AVAILABLE",
    "images": [{ "id": 101, "url": "https://...", "sortOrder": 1 }],
    "videoUrl": "https://...",
    "createdAt": "2026-12-13T07:10:00Z",
    "updatedAt": "2026-12-23T07:10:00Z",
    "myPendingPurchaseRequestId": 42
  }
  ```
  *(9 trường quản lý chủ bài, `pickupAddressLine` và `myPendingPurchaseRequestId` gắn `@JsonInclude(NON_NULL)`: `pickupAddressLine` chỉ trả khi người xem là chủ bài hoặc `ADMIN ACTIVE`; `myPendingPurchaseRequestId` chỉ trả khi người mua đang đăng nhập có yêu cầu `PENDING` còn hạn trên bài `AVAILABLE`; `lockReason` yêu cầu xác minh SĐT dùng `"Vui lòng xác minh số điện thoại liên hệ."`.)*
- **B04 `GET /users/me/listings` (`200 OK`, chỉ `USER`):** Mỗi `OwnerListingCard` bổ sung `conditionGrade`, `brand`, `allowNegotiation`.
- **B05 `GET /users/{userId}/listings` (`200 OK`):** Mỗi `ListingCard` bổ sung `conditionGrade`, `brand`, `allowNegotiation`.
- **B06 `POST /media/images` (`201 Created`):**
  - `LISTING_IMAGE`, `CHAT_MESSAGE`: chỉ `USER ACTIVE`.
  - `REPORT_EVIDENCE`, **`RETURN_EVIDENCE`**: cho phép cả `USER ACTIVE` và **`USER RESTRICTED`**.
- **B06b `POST /media/videos` (`201 Created`, `multipart/form-data`) *(Mới V1.2.1)*:**
  - Tham số: `file` (bắt buộc) và `purpose` (mặc định `LISTING_VIDEO`).
  - Hỗ trợ đúng **3 giá trị `purpose`**: `LISTING_VIDEO` (chỉ `USER ACTIVE`), `RETURN_EVIDENCE_VIDEO` (`USER ACTIVE` & `RESTRICTED`), `REPORT_EVIDENCE_VIDEO` (`USER ACTIVE` & `RESTRICTED`). **Chat không hỗ trợ gửi video** (gửi `CHAT_VIDEO` trả `400 VALIDATION_ERROR`).
  - Ràng buộc kỹ thuật: tối đa **30 MB** (`app.media.video.max-bytes=31457280`), thời lượng bắt buộc **`< 30 giây`** (`app.media.video.max-duration-seconds=30`), kiểm tra magic bytes & thời lượng MP4 (`video/mp4`), MOV (`video/quicktime`), WebM (`video/webm`) bằng Java thuần; trả `MediaUploadResponse` kèm `previewUrl` (Presigned URL 30 phút).
  - Mã lỗi: `400 VALIDATION_ERROR`, `400 INVALID_VIDEO`, `403 FORBIDDEN` (ADMIN), `403 ACCOUNT_NOT_VERIFIED`, `403 ACCOUNT_RESTRICTED`, `413 VIDEO_TOO_LARGE`, `422 VIDEO_TOO_LONG`, `503 MEDIA_STORAGE_UNAVAILABLE`.
- **B07 `POST /listings` (`201 Created`, yêu cầu `hasVerifiedPhone()`):** `CreateListingRequest` bổ sung **`pickupAddressLine`** (`@NotBlank`, ≤255 ký tự — địa chỉ chi tiết lấy hàng, không qua `ContactLeakFilter`), 8 trường chi tiết (`conditionGrade` `@NotNull`, `brand` ≤80, `warrantyType` mặc định `NONE`, `warrantyUntil` `LocalDate`, `includedAccessories` ≤500 nullable, `hasDefects` `@NotNull`, `knownDefects` ≤500, `allowNegotiation` `true`), và trường tùy chọn **`videoUploadToken`** (`LISTING_VIDEO`). Kiểm tra tương thích `itemCondition ↔ conditionGrade`, `warrantyType ↔ warrantyUntil`, `hasDefects ↔ knownDefects` (`400 VALIDATION_ERROR`) và chạy `ContactLeakFilter.validate()` trên `title`, `description`, `brand`, `includedAccessories`, `knownDefects` (`422 CONTACT_INFO_NOT_ALLOWED`) trước khi promote ảnh/video R2.
- **B08 `PATCH /listings/{listingId}` (`200 OK`, yêu cầu `hasVerifiedPhone()`):** Whitelist bổ sung **`pickupAddressLine`** (≤255 ký tự, không qua `ContactLeakFilter`), 8 trường chi tiết và **`videoUploadToken`** (bỏ qua giữ nguyên video cũ; gửi `null` hoặc `""` để gỡ video; gửi token hợp lệ để thay video mới và dọn video cũ best-effort sau `afterCommit()`); kiểm tra chặt `listingId` theo `[0-9]+`; hỗ trợ gửi `null` hoặc `""` để xóa sạch về `null` (`brand`, `warrantyUntil`, `includedAccessories`, `knownDefects`); tự xóa `knownDefects` khi `hasDefects → false` và `warrantyUntil` khi `warrantyType → NONE`; chạy `ContactLeakFilter.validate()` trước khi promote ảnh/video R2.
- **B09–B11 (`/delete`, `/hide`, `/restore`):** Giữ nguyên V1.1 (`B09` kiểm tra chặt `listingId` theo `[0-9]+`; `B11` yêu cầu `hasVerifiedPhone()`).
- **B12 `POST /listings/{listingId}/mark-sold` (`200 OK`):** Đóng tin khi sản phẩm không còn sẵn có (tặng/nhượng/bán kênh cá nhân khác trước khi phát sinh đơn trên Revo); khóa nếu có đơn đang xử lý (`409 ACTIVE_ORDER_EXISTS`), kết thúc yêu cầu `PENDING` còn hạn về `ENDED`, không cộng `completedSalesCount` trên `A14`.
- **B13 `POST /ai/listing-suggestions` (`200 OK`, yêu cầu `hasVerifiedPhone()`):**
  - Không thay đổi `ListingSuggestionRequest` (`descriptionInput`, `imageUploadTokens`, `listingId`); không gửi video lên DeepSeek; timeout gọi DeepSeek `15s` (khớp NFR-002), truyền kèm ngày hiện tại GMT+7 để suy luận hạn bảo hành tương đối.
  - Response `ListingSuggestionResponse` đồng bộ đầy đủ 12 trường bài đăng (tất cả 8 trường mới đều nullable, giữ nguyên tương thích ngược) + `warnings`:
    ```json
    {
      "suggestedTitle": "Tai nghe Sony WH-1000XM5 đen",
      "suggestedCategory": { "id": 1, "name": "Điện tử" },
      "listedPrice": 4500000,
      "itemCondition": "USED",
      "conditionGrade": "LIKE_NEW",
      "brand": "Sony",
      "warrantyType": "MANUFACTURER",
      "warrantyUntil": "2027-06-23",
      "includedAccessories": "Hộp đựng và cáp sạc",
      "hasDefects": true,
      "knownDefects": "Xước nhẹ nắp hộp",
      "allowNegotiation": true,
      "warnings": []
    }
    ```
  - **Hạ lỗi mềm & hậu kiểm tương thích `B07`:** Chỉ ném `503 AI_UNAVAILABLE` khi HTTP lỗi, `status != "completed"`, JSON sai cấu trúc hoặc thiếu/rỗng `title`. Mọi trường phụ sai kiểu/giá trị, xung đột chéo (`itemCondition ↔ conditionGrade`, `warrantyType ↔ warrantyUntil`, `warrantyUntil < UTC today`, `hasDefects = true` thiếu `knownDefects`) hoặc dính `ContactLeakFilter` (`brand`, `includedAccessories`, `knownDefects`) đều được hạ về `null` và ghi chú trong `warnings` (riêng `suggestedTitle` dính `ContactLeakFilter` vẫn giữ nguyên và gắn cảnh báo).

---

## Nhóm 03 — Yêu cầu mua, Đơn hàng & Thanh toán VNPay (`C01–C11`, `P01–P03`)

- **C01 `POST /purchase-requests` (`201 Created`, yêu cầu `hasVerifiedPhone()`):**
  - Chạy `ContactLeakFilter` trên `note` (`422 CONTACT_INFO_NOT_ALLOWED`); không lọc các trường địa chỉ/SĐT giao nhận chính thức.
  - Chặn `offeredPrice > listedPrice` (`422 OFFERED_PRICE_EXCEEDS_LISTED_PRICE`); chặn `offeredPrice != listedPrice` nếu `allowNegotiation = false` (`422 NEGOTIATION_NOT_ALLOWED`).
  - **COD (mọi giá `<= listedPrice`) hoặc `ONLINE` trả giá (`offeredPrice < listedPrice`):** Tạo `PurchaseRequest(PENDING)` như V1.1 (`orderId = null`, `canWithdraw = true`).
  - **Mua ngay `ONLINE` đúng giá (`paymentMethod == ONLINE && offeredPrice == listedPrice`):** Tự rút yêu cầu `PENDING` cũ của chính buyer (`ENDED`), tự động `ACCEPTED`, chuyển bài sang `IN_TRANSACTION`, tạo đơn `PENDING_PAYMENT` hạn **15 phút**, **giữ nguyên** yêu cầu `PENDING` của buyer khác, gửi thông báo `INSTANT_BUY_ORDER_CREATED` cho seller + email chờ thanh toán sau commit cho hai bên, và trả `PurchaseRequestResponse` với `status = "ACCEPTED"`, `orderId = <id>`, `respondedAt != null`, `canAccept/canReject/canWithdraw = false`.
- **C02 `GET /purchase-requests/sent` (`200 OK`, chỉ `USER`):** Giữ nguyên hợp đồng V1.1.
- **C03 `GET /purchase-requests/received` (`200 OK`, chỉ `USER`):** Mỗi `ReceivedPurchaseRequestItem` bổ sung (không chứa `phoneVerified`):
  - `buyerReputation`: `PublicUserProfileResponse.BuyerReputation` (nạp theo lô chống N+1, gồm `BUYER_CANCEL_BEFORE_PICKUP` trong `buyerFaultCanceledCount`).
  - `estimatedPlatformFeeAmount` & `estimatedSellerPayoutAmount` (tính theo `PlatformFeeService`).
- **C04 `GET /purchase-requests/{requestId}` (`200 OK`):**
  - **Góc nhìn `SELLER`:** `deliveryContact.recipientPhone` được che (`09******78` / `+84******78`), `deliveryContact.deliveryAddressLine = null`; bổ sung `buyerReputation`, `estimatedPlatformFeeAmount`, `estimatedSellerPayoutAmount` (`@JsonInclude(NON_NULL)`).
  - **Góc nhìn `BUYER`:** Giữ nguyên toàn bộ `deliveryContact`; lược bỏ 3 trường uy tín/dự tính phí sàn khỏi JSON.
- **C05 `POST /purchase-requests/{requestId}/accept` (`201 Created` / `200 OK` retry, yêu cầu `hasVerifiedPhone()`, thiếu trả `409 PARTICIPANT_NOT_ELIGIBLE`):**
  - Với đơn `ONLINE`: tạo `PENDING_PAYMENT` với `paymentExpiresAt = createdAt + 12 giờ (720 phút)`, từ chối ngay các yêu cầu `PENDING` khác trên bài, và đặt lịch gửi email chờ thanh toán sau commit cho cả buyer lẫn seller.
- **C06–C07 (`/reject`, `/withdraw`):** Giữ nguyên V1.1 (`C06` yêu cầu `hasVerifiedPhone()`, thiếu trả `409 PARTICIPANT_NOT_ELIGIBLE`).
- **C08 `GET /orders` (`200 OK`, chỉ `USER`):** `OrderCardResponse` bổ sung 3 trường **`returnRequestId`** (`Long?`), **`returnStatus`** (`String?`) và **`hasCancellationPending`** (`boolean`); `canPay` bổ sung phòng thủ `!listing.isAdminHidden() && buyer ACTIVE && seller ACTIVE`; `canCancel` khi `PENDING_PAYMENT` chỉ `true` cho `BUYER`.
- **C09 `GET /orders/{orderId}` (`200 OK`):**
  - **Góc nhìn `SELLER`:** `deliveryContact.recipientPhone` được che (`09******78` / `+84******78`) và `deliveryContact.deliveryAddressLine = null` (`BUYER` và `ADMIN` xem đầy đủ).
  - `canRequestReturn` mở cho cả buyer `RESTRICTED` đã xác minh email, tính cửa sổ 48h từ `order.getReturnWindowBaseTime()` (`deliveredRecordedAt` fallback `deliveredAt`).
  - `canPay` bổ sung phòng thủ `!listing.isAdminHidden() && buyer ACTIVE && seller ACTIVE`; `canCancel` khi `PENDING_PAYMENT` chỉ `true` cho `BUYER`.
  - Bổ sung cờ **`canSettleCod`** ở cuối record: `isAdmin && status == COMPLETED && codStatus == HELD && !activeReturn` (luôn `false` với Buyer/Seller).
- **C10 `POST /orders/{orderId}/cancel` (`200 OK` / `202 Accepted`):**
  - Chặn người bán hủy đơn đang `PENDING_PAYMENT` → `403 SELLER_CANNOT_CANCEL_PENDING_PAYMENT`.
  - Khi hủy đơn `ONLINE` đã `HELD` (`PENDING_PICKUP`), hoàn `REFUNDED`, ghi `COD_REFUNDED`, thông báo trong app và đặt lịch gửi email hoàn tiền sau commit cho buyer.
  - Nhánh `IN_TRANSIT`: chỉ coi là idempotent retry khi `CANCEL_REQUESTED` gần nhất có `actor_type == "BUYER"` và trùng lý do; nếu `ADMIN`/`SYSTEM` đã tạo `CANCEL_REQUESTED` thì trả `409 CANCELLATION_ALREADY_PENDING`.
- **C11 `POST /orders/{orderId}/confirm-completion` (`200 OK`):** Chặn `409 ORDER_HAS_ACTIVE_RETURN` nếu đơn có yêu cầu trả hàng đang mở (bao gồm cả `PENDING_SELLER_RESPONSE`).
- **P01 `POST /orders/{orderId}/payments/create` (`200 OK`):** Tuổi thọ từng link VNPay được giới hạn `txExpiresAtUtc = min(order.paymentExpiresAt, now + 15 phút)` (trả trong `CreatePaymentResponse.expiresAt`, lưu vào `payment_transactions.expires_at` và dùng cho `vnp_ExpireDate`).
- **P02 `GET /payments/vnpay-ipn` & P03 `GET /payments/vnpay-return` (`200 OK`, `PUBLIC`):**
  - Khi `00/00` và đơn còn `PENDING_PAYMENT`: cập nhật `SUCCESS` / `PENDING_PICKUP` / `HELD`, khóa `ProductListing` sau `Order` để chốt hết hạn và từ chối mọi yêu cầu `PENDING` khác còn trên bài (từ luồng mua ngay `C01 ONLINE`) kèm thông báo `PURCHASE_REQUEST_UPDATED`, sau đó gửi email xác nhận thanh toán thành công sau commit.
  - Khi `00/00` muộn/trùng (`REFUND_REQUIRED`): đặt lịch gửi email cảnh báo cần đối soát hoàn tiền cho buyer sau commit.

---

## Nhóm 04 — Trả hàng có Phản biện, Vận hành giao nhận & Quyết toán COD Thủ công (`D01–D11`, `D01b`, `D04b`, `D05b`, `D06b`)

- **D01 `POST /orders/{orderId}/returns` (`201 Created` / `200 OK` retry):**
  - Mở cho cả `USER RESTRICTED` đã xác minh email; cửa sổ 48h tính từ `order.getReturnWindowBaseTime()`.
  - Bằng chứng: `evidenceImages` (`0–5` ảnh `RETURN_EVIDENCE`, tùy chọn/nullable) và `evidenceVideoUploadToken` (`0–1` video `RETURN_EVIDENCE_VIDEO`, tùy chọn); yêu cầu có **ít nhất 1 ảnh HOẶC 1 video** (thiếu cả hai trả `422 INVALID_RETURN_EVIDENCE`). Kiểm tra idempotency đối chiếu cả `evidenceVideoUrl`.
  - Khởi tạo ở trạng thái **`PENDING_SELLER_RESPONSE`** với `sellerResponseDeadline = createdAt + 24 giờ`; chỉ thông báo người bán (`RETURN_REQUEST_RECEIVED`), chưa thông báo ADMIN.
- **D01b `POST /orders/{orderId}/returns/seller-response` (`200 OK`, `Seller ACTIVE` & `RESTRICTED`) *(Mới V1.2)*:**
  - Request body `SellerReturnResponseRequest`:
    ```json
    {
      "action": "DISPUTE",
      "response": "Sản phẩm đã được quay video đóng gói nguyên vẹn trước khi giao.",
      "evidenceImages": [{ "uploadToken": "<token>" }],
      "evidenceVideoUploadToken": "<videoToken>"
    }
    ```
    - `action`: `"AGREE"` (không được gửi `evidenceImages` hoặc `evidenceVideoUploadToken`, `response` tùy chọn) hoặc `"DISPUTE"` (bắt buộc `response` 1–2.000 ký tự, `evidenceImages` tùy chọn 0–5 ảnh `RETURN_EVIDENCE`, `evidenceVideoUploadToken` tùy chọn 0–1 video `RETURN_EVIDENCE_VIDEO`); giá trị khác → `422 INVALID_SELLER_RETURN_ACTION`.
  - Nghiệp vụ: khóa **`Order → ReturnRequest`**, idempotent khi gửi lại đúng payload (đối chiếu cả `sellerEvidenceVideoUrl`); `AGREE` chuyển thẳng `AWAITING_HANDOVER` (`processedBy = null`, `returnDeadline = now + 48h`, sự kiện `RETURN_SELLER_AGREED`, thông báo buyer); `DISPUTE` chuyển `PENDING` (sự kiện `RETURN_SELLER_DISPUTED`, thông báo buyer & mọi ADMIN ACTIVE).
  - Mã lỗi: `400 INVALID_ORDER_ID`, `400 VALIDATION_ERROR`, `403 FORBIDDEN` (buyer của đơn), `403 ACCOUNT_NOT_VERIFIED`, `404 ORDER_NOT_FOUND` (người ngoài đơn kể cả ADMIN), `404 RETURN_REQUEST_NOT_FOUND`, `409 RETURN_SELLER_RESPONSE_CLOSED`, `409 ORDER_NOT_ELIGIBLE_FOR_RETURN`, `422 INVALID_SELLER_RETURN_ACTION`, `422 INVALID_RETURN_EVIDENCE`.
- **D02 `GET /orders/{orderId}/returns` (`200 OK`):** Trả `{ "returnRequest": ReturnRequestResponse | null }`. `ReturnRequestResponse` bổ sung `evidenceVideoUrl`, `sellerEvidenceVideoUrl` (Presigned URL 30 phút hoặc `null`) cùng 6 trường phản biện: `sellerResponseAction`, `sellerResponse`, `sellerEvidenceImages`, `sellerRespondedAt`, `sellerResponseDeadline`, `canSellerRespond`.
- **D03 `GET /admin/orders` (`200 OK`):** Query `status` hỗ trợ thêm giá trị **`CANCEL_PENDING`** (lọc các đơn `IN_TRANSIT` có sự kiện `CANCEL_REQUESTED` đang chờ chuyển hoàn về người bán, kết hợp được với `codStatus` và `orderId`). `AdminOrderItem` bổ sung cờ **`canSettleCod`** (sau `hasCancellationPending`): `status == COMPLETED && codStatus == HELD && !activeReturn`.
- **D04 / D04b / D05 / D05b / D06:** Giữ nguyên hợp đồng V1.1.1; `D04b POST /admin/orders/{orderId}/pickup-failed` nhận `{ actualAt, reason }` (`1–2000` ký tự), hủy đơn `PENDING_PICKUP` với `cancelCode = PICKUP_FAILED`, mở lại bài `AVAILABLE`, tính lỗi người bán trên `A14`/`B03`, gửi thông báo `ORDER_PICKUP_FAILED`, và nếu là đơn `ONLINE` đang `HELD` thì hoàn `REFUNDED` + nối `COD_REFUNDED` + thông báo `COD_REFUNDED` + gửi email hoàn tiền sau commit; `D05` ghi `delivered_recorded_at = recordedAt`; `D06` gửi thêm email hoàn tiền sau commit nếu hoàn đơn `ONLINE` đã `HELD`.
- **D06b `POST /admin/orders/{orderId}/settle-cod` (`200 OK`, `ADMIN ACTIVE`) *(Mới V1.2)*:**
  - Body tùy chọn `AdminSettleCodRequest`: `{ "note": "Quyết toán sớm theo đối soát" }` (≤500 ký tự; có thể bỏ trống body).
  - Chỉ áp dụng cho đơn `COMPLETED` + `HELD` không có trả hàng đang mở (chấp nhận không có return hoặc return đã `REJECTED`/`HANDOVER_EXPIRED`), bỏ qua ngưỡng chờ 72h; kiểm tra bất biến kế toán; idempotent `200 OK`; nối `COD_SETTLED` (`actor_type = 'ADMIN'`); gửi thông báo `COD_SETTLED` cho seller.
  - Response `AdminSettleCodResponse`:
    ```json
    {
      "id": 32,
      "buyerId": 20,
      "sellerId": 12,
      "status": "COMPLETED",
      "codStatus": "SETTLED",
      "transactionPrice": 1000000,
      "shippingFee": 25000,
      "codAmount": 1025000,
      "platformFeeRate": 5.00,
      "platformFeeAmount": 50000,
      "sellerPayoutAmount": 950000,
      "completedAt": "2026-12-23T08:00:00Z",
      "codSettledAt": "2026-12-23T09:00:00Z",
      "shippingTimeline": [
        { "eventType": "COD_SETTLED", "actualAt": "2026-12-23T09:00:00Z", "recordedAt": "2026-12-23T09:00:00Z", "actorType": "ADMIN" }
      ]
    }
    ```
  - Mã lỗi: `400 INVALID_ORDER_ID`, `400 VALIDATION_ERROR`, `403 FORBIDDEN`, `404 ORDER_NOT_FOUND`, `409 ORDER_NOT_SETTLABLE`, `409 ORDER_HAS_ACTIVE_RETURN`.
- **D07 `GET /admin/returns` (`200 OK`):** Thứ tự ưu tiên `PENDING` (0) → `PENDING_SELLER_RESPONSE` (1) → `AWAITING_HANDOVER` (2) → `RETURNING` (3) → `REJECTED` (4) → `HANDOVER_EXPIRED` (5) → `RETURNED` (6).
- **D08 / D09 (`/approve`, `/reject`):** Trong hạn 24h phản hồi người bán trả `409 RETURN_AWAITING_SELLER_RESPONSE`; sau hạn 24h tự động lazy-escalate (ghi `RETURN_SELLER_RESPONSE_EXPIRED`) rồi xử lý bình thường.
- **D10 / D11 (`/handover`, `/receipt`):** `D10` dùng `ReturnRequest.getApprovalTime()` nên hỗ trợ cả trường hợp người bán chủ động `AGREE` (`processedAt == null`).

---

## Nhóm 05, 06, 07 — Báo cáo/Kiểm duyệt (`E01–E12`), Chat & Thông báo (`F01–F07`, `/ws/chat`), Danh mục & Thống kê ADMIN (`G01–G04`)

- **E01–E12:** `E01` (`CreateReportRequest`) bổ sung trường tùy chọn **`evidenceVideoUploadToken`** (`REPORT_EVIDENCE_VIDEO`); với `USER_REPORT` chỉ ném `422 REPORT_EVIDENCE_REQUIRED` khi trống cả `content`, `evidenceUploadTokens` và `evidenceVideoUploadToken`; với `ORDER_COMPLAINT` **chỉ người mua (`buyer`) của đơn hàng được phép gửi** (người bán gửi bị từ chối `403 FORBIDDEN` với thông điệp `"Chỉ người mua mới có quyền khiếu nại đơn hàng."`), vẫn bắt buộc `content`, tùy chọn `0–5` ảnh và `0–1` video; `E01–E04` (`ReportResponse`) trả thêm **`evidenceVideoUrl`** (Presigned URL 30 phút hoặc `null`); `E10` bổ sung đủ 8 trường chi tiết bài đăng, **`pickupAddressLine`** và **`videoUrl`**; `E05`/`E07`/`E11` gắn thêm email hoàn tiền sau commit nếu hủy đơn `ONLINE` đang `HELD`.
- **E13 `GET /admin/users` (`200 OK`, `ADMIN ACTIVE`) *(Mới V1.2)*:**
  - Query params:
    - `q` (tùy chọn, ≤100 ký tự sau chuẩn hóa NFC; sai → `400 INVALID_FILTER`): tìm không phân biệt hoa thường trên `fullName`, `email`, `phone` (escape ký tự LIKE `%`, `_`, `!`) và khớp chính xác theo `id` nếu `q` là số nguyên dương.
    - `status` (tùy chọn: `ALL` | `ACTIVE` | `RESTRICTED` | `PENDING_VERIFICATION`; sai → `400 INVALID_STATUS_FILTER`).
    - `role` (tùy chọn: `ALL` | `USER` | `ADMIN`; sai → `400 INVALID_FILTER`).
    - `emailVerified`, `phoneVerified`, `hasPendingReports` (tùy chọn: `true` | `false`; sai → `400 INVALID_FILTER`).
    - `page` (mặc định `0`), `size` (mặc định `20`, tối đa `100`; sai hoặc tràn offset → `400 INVALID_PAGINATION`).
  - Sắp xếp mới nhất trước (`createdAt DESC, id DESC`); nạp theo lô hạn chế đang hiệu lực, số lần hạn chế, thống kê báo cáo và tin đăng chống N+1; không trả `passwordHash`.
  - Response `AdminUserPageResponse`:
    ```json
    {
      "items": [
        {
          "id": 25,
          "role": "USER",
          "status": "RESTRICTED",
          "fullName": "Nguyễn Văn B",
          "email": "b@example.com",
          "phone": "0912345678",
          "emailVerified": true,
          "phoneVerified": true,
          "avatarUrl": null,
          "province": "Thành phố Hồ Chí Minh",
          "ward": "Phường Bến Thành",
          "createdAt": "2026-12-13T07:00:00Z",
          "updatedAt": "2026-12-23T08:00:00Z",
          "activeRestriction": {
            "restrictionId": 7,
            "reportId": 14,
            "reason": "Vi phạm quy định giao dịch",
            "restrictedBy": 1,
            "restrictedAt": "2026-12-23T08:00:00Z"
          },
          "moderation": {
            "pendingUserReportsCount": 0,
            "pendingReportsCount": 1,
            "totalReportsAgainstCount": 3,
            "totalRestrictionsCount": 2,
            "totalListingsCount": 5,
            "activeListingsCount": 2,
            "adminHiddenListingsCount": 1
          },
          "canRestrict": false,
          "canReleaseRestriction": true
        }
      ],
      "page": 0,
      "size": 20,
      "totalElements": 1,
      "hasNext": false
    }
    ```
  - Mã lỗi: `400 INVALID_PAGINATION`, `400 INVALID_STATUS_FILTER`, `400 INVALID_FILTER`, `401 UNAUTHORIZED`, `403 FORBIDDEN`.
- **F01–F04 & `/ws/chat`:** Giữ nguyên hợp đồng V1.1 (Chat chỉ hỗ trợ văn bản, ảnh và thẻ sản phẩm — **không hỗ trợ gửi video**); riêng `F03` sử dụng **`ContactLeakFilter.mask(textContent)`** trước khi kiểm tra idempotency `clientMessageId` để tự động che mọi đoạn vi phạm 5 luật chống rò rỉ liên hệ thành `***` và vẫn lưu/gửi bình thường (`201 Created`, đẩy qua WebSocket nội dung đã che, không trả `422 CONTACT_INFO_NOT_ALLOWED`).
- **F05–F07 (`/notifications`):** Danh sách **`NotificationType` (`notifications.type` — 28 giá trị, đối chiếu 1:1 `Notification.java`)**:
  1. `PURCHASE_REQUEST_RECEIVED`
  2. `PURCHASE_REQUEST_UPDATED`
  3. **`INSTANT_BUY_ORDER_CREATED`** *(mới V1.2)*
  4. `ORDER_CANCEL_REQUESTED`
  5. `ORDER_CANCELED`
  6. `ORDER_DELIVERED`
  7. `ORDER_COMPLETED`
  8. `ORDER_DELIVERY_FAILED`
  9. `ORDER_PICKUP_FAILED`
  10. `PAYMENT_SUCCEEDED`
  11. `PAYMENT_REFUND_REQUIRED`
  12. `COD_SETTLED`
  13. `COD_REFUNDED`
  14. `RETURN_REQUEST_RECEIVED`
  15. **`RETURN_SELLER_AGREED`** *(mới V1.2)*
  16. **`RETURN_SELLER_DISPUTED`** *(mới V1.2)*
  17. **`RETURN_SELLER_RESPONSE_EXPIRED`** *(mới V1.2)*
  18. `RETURN_APPROVED`
  19. `RETURN_HANDOVER_RECORDED`
  20. `RETURN_REJECTED`
  21. `RETURN_SHIPPING_COMPLETED`
  22. `RETURN_HANDOVER_EXPIRED`
  23. `LISTING_ADMIN_HIDDEN`
  24. `LISTING_ADMIN_UNHIDDEN`
  25. `ACCOUNT_RESTRICTED`
  26. `ACCOUNT_RESTRICTION_RELEASED`
  27. `REPORT_RECEIVED`
  28. `REPORT_RESOLVED`
- **G01–G04:** Giữ nguyên hợp đồng V1.1.

---

# PHẦN III — BẢNG MÃ LỖI `ErrorCode` ĐỐI CHIẾU 1:1 (181 MÃ)

Mọi mã lỗi dưới đây khớp chính xác 1:1 theo đúng thứ tự khai báo trong enum `com.revo.backend.common.exception.ErrorCode`:

| STT | Mã lỗi (`error.code`) | HTTP | Thông điệp mặc định (`error.message`) |
|---:|---|---:|---|
| 1 | `INVALID_CREDENTIALS` | 401 | Thông tin đăng nhập không chính xác. |
| 2 | `ACCOUNT_NOT_VERIFIED` | 403 | Tài khoản chưa được xác minh. |
| 3 | `LOGIN_TEMPORARILY_LOCKED` | 429 | Đăng nhập tạm thời bị khóa. Vui lòng thử lại sau. |
| 4 | `REFRESH_TOKEN_INVALID` | 401 | Refresh Token không hợp lệ. |
| 5 | `REFRESH_TOKEN_EXPIRED` | 401 | Refresh Token đã hết hạn. |
| 6 | `SESSION_REVOKED` | 401 | Phiên đăng nhập đã bị thu hồi. |
| 7 | `REFRESH_TOKEN_ALREADY_ROTATED` | 409 | Refresh Token đã được thay thế bởi yêu cầu khác. |
| 8 | `OTP_INVALID` | 422 | Mã xác minh không hợp lệ. |
| 9 | `OTP_EXPIRED` | 422 | Mã xác minh đã hết hạn. |
| 10 | `OTP_ALREADY_USED` | 422 | Mã xác minh đã được sử dụng. |
| 11 | `OTP_ATTEMPTS_EXCEEDED` | 429 | Bạn đã nhập sai mã xác minh quá số lần cho phép. |
| 12 | `ACCOUNT_ALREADY_VERIFIED` | 409 | Tài khoản đã được xác minh. |
| 13 | `PHONE_ALREADY_VERIFIED` | 409 | Số điện thoại này đã được xác minh cho tài khoản của bạn. |
| 14 | `OTP_RESEND_TOO_SOON` | 429 | Vui lòng đợi ít nhất 60 giây trước khi gửi lại OTP. |
| 15 | `ACCOUNT_NOT_FOUND` | 404 | Không tìm thấy tài khoản. |
| 16 | `CONTACT_ALREADY_USED` | 409 | Email hoặc số điện thoại đã được sử dụng. |
| 17 | `OTP_DELIVERY_UNAVAILABLE` | 503 | Chưa thể gửi mã xác minh. Vui lòng thử lại. |
| 18 | `UNAUTHORIZED` | 401 | Bạn cần đăng nhập để thực hiện thao tác này. |
| 19 | `FORBIDDEN` | 403 | Bạn không có quyền thực hiện thao tác này. |
| 20 | `VALIDATION_ERROR` | 400 | Dữ liệu không hợp lệ. |
| 21 | `LISTING_LOCKED` | 409 | Bài đăng đang có giao dịch chưa hoàn tất. |
| 22 | `CATEGORY_INACTIVE` | 409 | Danh mục đã ngừng sử dụng. |
| 23 | `INVALID_FILTER` | 400 | Bộ lọc tìm kiếm không hợp lệ. |
| 24 | `INVALID_PAGINATION` | 400 | Tham số phân trang không hợp lệ. |
| 25 | `INVALID_PRICE_RANGE` | 400 | Khoảng giá không hợp lệ. |
| 26 | `INVALID_LISTING_ID` | 400 | Mã bài đăng không hợp lệ. |
| 27 | `LISTING_NOT_FOUND` | 404 | Không tìm thấy bài đăng. |
| 28 | `INVALID_IMAGE` | 400 | Hình ảnh không hợp lệ. |
| 29 | `IMAGE_TOO_LARGE` | 413 | Hình ảnh vượt quá dung lượng cho phép. |
| 30 | `MEDIA_STORAGE_UNAVAILABLE` | 503 | Không thể lưu hình ảnh. Vui lòng thử lại. |
| 31 | `ACCOUNT_RESTRICTED` | 403 | Tài khoản đang bị hạn chế thực hiện thao tác này. |
| 32 | `CATEGORY_NOT_FOUND` | 404 | Danh mục không tồn tại. |
| 33 | `INVALID_IMAGE_SET` | 422 | Danh sách hình ảnh không hợp lệ. |
| 34 | `UPLOAD_TOKEN_INVALID` | 422 | Upload token không hợp lệ hoặc đã được sử dụng. |
| 35 | `UPLOAD_TOKEN_EXPIRED` | 422 | Upload token đã hết hạn. |
| 36 | `NOT_LISTING_OWNER` | 403 | Bạn không phải chủ sở hữu bài đăng. |
| 37 | `LISTING_ADMIN_HIDDEN` | 409 | Bài đăng đang bị quản trị viên ẩn. |
| 38 | `LISTING_NOT_EDITABLE` | 409 | Trạng thái bài đăng không cho phép chỉnh sửa. |
| 39 | `SOLD_LISTING_IMMUTABLE` | 409 | Bài đăng đã bán không thể xóa hoặc chỉnh sửa. |
| 40 | `INVALID_AI_INPUT` | 400 | Dữ liệu yêu cầu gợi ý AI không hợp lệ. |
| 41 | `AI_UNAVAILABLE` | 503 | Dịch vụ AI tạm thời không khả dụng. |
| 42 | `AI_TIMEOUT` | 504 | AI phản hồi quá thời gian cho phép. |
| 43 | `LISTING_NOT_AVAILABLE` | 409 | Bài đăng hiện không nhận yêu cầu mua. |
| 44 | `CANNOT_BUY_OWN_LISTING` | 403 | Bạn không thể mua bài đăng của chính mình. |
| 45 | `PURCHASE_REQUEST_ALREADY_PENDING` | 409 | Bạn đã có yêu cầu mua đang chờ cho bài này. |
| 46 | `DELIVERY_ADDRESS_REQUIRED` | 422 | Vui lòng bổ sung địa chỉ nhận hàng hợp lệ. |
| 47 | `INVALID_DELIVERY_CONTACT` | 422 | Số điện thoại người nhận không hợp lệ. |
| 48 | `CONTACT_PHONE_REQUIRED` | 403 | Cần xác minh số điện thoại liên hệ để giao dịch. |
| 49 | `INVALID_REQUEST_ID` | 400 | ID yêu cầu mua không hợp lệ. |
| 50 | `PURCHASE_REQUEST_NOT_FOUND` | 404 | Không tìm thấy yêu cầu mua. |
| 51 | `PURCHASE_REQUEST_NOT_PENDING` | 409 | Yêu cầu mua không còn ở trạng thái chờ xác nhận. |
| 52 | `PURCHASE_REQUEST_EXPIRED` | 409 | Yêu cầu mua đã hết thời hạn xử lý. |
| 53 | `ORDER_ALREADY_EXISTS` | 409 | Sản phẩm đã có đơn hàng đang xử lý. |
| 54 | `PARTICIPANT_NOT_ELIGIBLE` | 409 | Người mua hoặc người bán không đủ điều kiện giao dịch. |
| 55 | `INVALID_REQUEST_BODY` | 400 | Yêu cầu này không chấp nhận dữ liệu trong body. |
| 56 | `INVALID_ROLE_FILTER` | 400 | Vai trò lọc đơn hàng không hợp lệ. |
| 57 | `INVALID_ORDER_ID` | 400 | ID đơn hàng không hợp lệ. |
| 58 | `ORDER_NOT_FOUND` | 404 | Không tìm thấy đơn hàng. |
| 59 | `OTP_INVALID_OR_EXPIRED` | 422 | Mã xác minh không hợp lệ hoặc đã hết hạn. |
| 60 | `NEW_PASSWORD_SAME_AS_CURRENT` | 422 | Mật khẩu mới không được trùng với mật khẩu hiện tại. |
| 61 | `CURRENT_PASSWORD_INCORRECT` | 422 | Mật khẩu hiện tại không chính xác. |
| 62 | `LISTING_NOT_HIDEABLE` | 409 | Trạng thái bài đăng không cho phép ẩn. |
| 63 | `USER_NOT_FOUND` | 404 | Không tìm thấy người dùng. |
| 64 | `LISTING_NOT_RESTORABLE` | 409 | Bài đăng chưa đủ điều kiện khôi phục. |
| 65 | `NOT_REQUEST_BUYER` | 403 | Bạn không phải người gửi yêu cầu mua này. |
| 66 | `PURCHASE_REQUEST_ALREADY_ACCEPTED` | 409 | Yêu cầu mua đã được chấp nhận. Vui lòng sử dụng chức năng hủy đơn hàng. |
| 67 | `ORDER_NOT_CANCELLABLE` | 409 | Trạng thái đơn hàng không cho phép hủy. |
| 68 | `SELLER_CANNOT_CANCEL_IN_TRANSIT` | 403 | Người bán không thể hủy đơn đang vận chuyển. |
| 69 | `CANCELLATION_ALREADY_PENDING` | 409 | Đã có yêu cầu hủy với lý do khác đang chờ xử lý. |
| 70 | `INVALID_STATUS_FILTER` | 400 | Trạng thái lọc không hợp lệ. |
| 71 | `ORDER_NOT_READY_FOR_PICKUP` | 409 | Đơn hàng không ở trạng thái chờ tiếp nhận hợp lệ. |
| 72 | `PICKUP_ALREADY_RECORDED` | 409 | Đơn hàng đã ghi nhận thời điểm tiếp nhận khác. |
| 73 | `PICKUP_TIME_INVALID` | 422 | Thời điểm tiếp nhận không hợp lệ. |
| 74 | `PICKUP_DEADLINE_EXPIRED` | 409 | Thời điểm tiếp nhận đã quá hạn. |
| 75 | `ORDER_NOT_READY_FOR_DELIVERY` | 409 | Đơn hàng chưa đủ điều kiện xác nhận giao. |
| 76 | `DELIVERY_TIME_INVALID` | 422 | Thời điểm giao hàng không hợp lệ. |
| 77 | `DELIVERY_ALREADY_RECORDED` | 409 | Đơn hàng đã ghi nhận thời điểm giao khác. |
| 78 | `DELIVERY_HAS_PENDING_CANCELLATION` | 409 | Đơn hàng đang có yêu cầu hủy chờ chuyển hoàn. |
| 79 | `ONLY_BUYER_CAN_RETURN` | 403 | Chỉ người mua của đơn mới được yêu cầu trả hàng. |
| 80 | `RETURN_REQUEST_ALREADY_EXISTS` | 409 | Đơn hàng đã có yêu cầu trả hàng. |
| 81 | `ORDER_NOT_ELIGIBLE_FOR_RETURN` | 409 | Đơn hàng chưa đủ điều kiện trả hàng. |
| 82 | `RETURN_REQUEST_WINDOW_EXPIRED` | 422 | Đã quá thời hạn gửi yêu cầu trả hàng. |
| 83 | `INVALID_RETURN_EVIDENCE` | 422 | Hình ảnh bằng chứng trả hàng không hợp lệ. |
| 84 | `RETURN_REQUEST_NOT_FOUND` | 404 | Không tìm thấy yêu cầu trả hàng. |
| 85 | `RETURN_NOT_PENDING` | 409 | Yêu cầu trả hàng không còn ở trạng thái chờ xử lý. |
| 86 | `RETURN_NOT_AWAITING_HANDOVER` | 409 | Yêu cầu trả hàng chưa đủ điều kiện ghi nhận bàn giao. |
| 87 | `RETURN_HANDOVER_DEADLINE_EXPIRED` | 422 | Thời điểm bàn giao thực tế vượt quá hạn cho phép. |
| 88 | `RETURN_HANDOVER_TIME_INVALID` | 422 | Thời điểm bàn giao hàng trả không hợp lệ. |
| 89 | `COD_NOT_HELD` | 409 | COD không ở trạng thái đang giữ. |
| 90 | `RETURN_NOT_RETURNING` | 409 | Yêu cầu trả hàng chưa ở trạng thái đang chuyển hoàn. |
| 91 | `RETURN_RECEIPT_TIME_INVALID` | 422 | Thời điểm người bán nhận hàng trả không hợp lệ. |
| 92 | `COD_ALREADY_SETTLED` | 409 | COD đã được quyết toán, không thể hoàn trực tiếp. |
| 93 | `RETURN_LISTING_STATE_INVALID` | 409 | Trạng thái bài đăng không phù hợp để hoàn tất trả hàng. |
| 94 | `ONLY_BUYER_CAN_CONFIRM` | 403 | Chỉ người mua của đơn hàng được xác nhận hoàn thành. |
| 95 | `ORDER_NOT_DELIVERED` | 409 | Đơn hàng chưa được giao thành công hoặc không thể xác nhận. |
| 96 | `ORDER_HAS_ACTIVE_RETURN` | 409 | Đơn hàng đang có yêu cầu trả hàng chưa kết thúc. |
| 97 | `ORDER_NOT_COMPLETABLE` | 409 | Đơn hàng không đủ điều kiện hoàn thành. |
| 98 | `RETURN_SHIPPING_DELIVERY_CONFLICT` | 409 | Đơn hàng đã có dấu hiệu giao thành công hoặc thu COD, không thể hủy theo luồng chuyển hoàn. |
| 99 | `RETURN_SHIPPING_NOT_READY` | 409 | Đơn hàng chưa đủ điều kiện hoàn tất chuyển hoàn. |
| 100 | `RETURN_SHIPPING_CANCEL_BASIS_MISSING` | 409 | Không tìm thấy căn cứ hủy khi đang vận chuyển. |
| 101 | `RETURN_SHIPPING_TIME_INVALID` | 422 | Thời điểm người bán nhận lại hàng không hợp lệ. |
| 102 | `RETURN_SHIPPING_ALREADY_COMPLETED` | 409 | Đã ghi nhận chuyển hoàn với thời điểm khác. |
| 103 | `LISTING_ALREADY_ADMIN_HIDDEN` | 409 | Bài đăng đã bị ADMIN ẩn với một lý do khác. |
| 104 | `LISTING_ALREADY_DELETED` | 422 | Không thể kiểm duyệt bài đã bị xóa. |
| 105 | `MODERATION_REASON_REQUIRED` | 422 | Phải nhập lý do kiểm duyệt. |
| 106 | `MODERATION_CONCURRENT_CHANGE` | 409 | Trạng thái giao dịch vừa thay đổi. Vui lòng thử lại. |
| 107 | `CANNOT_RESTRICT_SELF` | 403 | Không thể hạn chế chính tài khoản của mình. |
| 108 | `USER_ALREADY_RESTRICTED` | 409 | Tài khoản đã bị hạn chế. |
| 109 | `INVALID_RESTRICTION_TARGET` | 422 | Tài khoản không đủ điều kiện để hạn chế. |
| 110 | `RESTRICTION_REASON_REQUIRED` | 422 | Phải nhập lý do hạn chế tài khoản. |
| 111 | `INVALID_USER_ID` | 400 | Mã người dùng không hợp lệ. |
| 112 | `INVALID_RESTRICTION_ID` | 400 | Mã hạn chế tài khoản không hợp lệ. |
| 113 | `RESTRICTION_NOT_FOUND` | 404 | Không tìm thấy lịch sử hạn chế. |
| 114 | `PENDING_USER_REPORTS_EXIST` | 409 | Tài khoản còn báo cáo vi phạm đang chờ xử lý, chưa thể gỡ hạn chế. |
| 115 | `RESTRICTION_ALREADY_RELEASED` | 409 | Hạn chế này đã được gỡ trước đó. |
| 116 | `RELEASE_REASON_REQUIRED` | 422 | Phải nhập lý do gỡ hạn chế. |
| 117 | `RESTRICTION_STATE_CONFLICT` | 409 | Trạng thái tài khoản không khớp với lịch sử hạn chế đang hiệu lực. |
| 118 | `ONLY_BUYER_CAN_PAY` | 403 | Chỉ người mua của đơn hàng mới được thanh toán. |
| 119 | `ORDER_NOT_PENDING_PAYMENT` | 409 | Đơn hàng không ở trạng thái chờ thanh toán. |
| 120 | `PAYMENT_EXPIRED` | 409 | Đơn hàng đã hết thời hạn thanh toán. |
| 121 | `ACTIVE_ORDER_EXISTS` | 409 | Bài đăng đang có đơn hàng xử lý, không thể đánh dấu đã bán. |
| 122 | `LISTING_NOT_MARKABLE_SOLD` | 409 | Trạng thái bài đăng không cho phép đánh dấu đã bán. |
| 123 | `LISTING_NOT_ADMIN_HIDDEN` | 409 | Bài đăng hiện không bị ADMIN ẩn. |
| 124 | `INVALID_CATEGORY_ID` | 400 | Mã danh mục không hợp lệ. |
| 125 | `CATEGORY_INVALID_NAME` | 400 | Tên danh mục phải từ 1 đến 120 ký tự và không được để trống. |
| 126 | `CATEGORY_INVALID_STATUS` | 400 | Trạng thái danh mục chỉ chấp nhận ACTIVE hoặc INACTIVE. |
| 127 | `CATEGORY_PATCH_EMPTY` | 400 | Vui lòng cung cấp ít nhất một trường cần cập nhật (name hoặc status). |
| 128 | `CATEGORY_DUPLICATE_NAME` | 409 | Tên danh mục đã tồn tại. |
| 129 | `INVALID_CATEGORY_STATUS_FILTER` | 400 | Bộ lọc trạng thái danh mục không hợp lệ. |
| 130 | `UNSUPPORTED_STATISTICS_FILTER` | 400 | Thống kê chỉ hỗ trợ dữ liệu toàn thời gian và không nhận tham số lọc. |
| 131 | `REPORT_TYPE_INVALID` | 400 | Loại phản ánh chỉ chấp nhận USER_REPORT hoặc ORDER_COMPLAINT. |
| 132 | `INVALID_REPORT_ID` | 400 | Mã phản ánh không hợp lệ. |
| 133 | `REPORT_NOT_FOUND` | 404 | Không tìm thấy báo cáo hoặc khiếu nại. |
| 134 | `REPORTED_USER_NOT_FOUND` | 404 | Không tìm thấy người dùng bị báo cáo. |
| 135 | `CANNOT_REPORT_SELF` | 403 | Bạn không thể tự báo cáo chính mình. |
| 136 | `REPORT_ALREADY_PENDING` | 409 | Bạn đã có phản ánh đang chờ xử lý cho đối tượng này. |
| 137 | `REPORT_EVIDENCE_REQUIRED` | 422 | Báo cáo người dùng phải có nội dung mô tả hoặc ít nhất một ảnh chứng cứ. |
| 138 | `COMPLAINT_CONTENT_REQUIRED` | 422 | Khiếu nại đơn hàng bắt buộc phải có nội dung mô tả. |
| 139 | `INVALID_REPORTED_USER` | 422 | Người bị phản ánh phải là bên còn lại của đơn hàng. |
| 140 | `EVIDENCE_LIMIT_EXCEEDED` | 422 | Chỉ được đính kèm tối đa 5 ảnh chứng cứ. |
| 141 | `REPORT_ALREADY_RESOLVED` | 409 | Phản ánh này đã được giải quyết với kết quả khác. |
| 142 | `RESOLUTION_REASON_REQUIRED` | 422 | Phải nhập lý do giải quyết phản ánh. |
| 143 | `INVALID_RESOLUTION_ACTION` | 422 | Kết quả giải quyết chỉ chấp nhận IGNORE hoặc RESTRICT_USER. |
| 144 | `TARGET_USER_REQUIRED` | 422 | Phải chỉ định người dùng bị hạn chế khi chọn RESTRICT_USER. |
| 145 | `TARGET_USER_MISMATCH` | 422 | Người dùng được chỉ định không khớp với đối tượng của phản ánh. |
| 146 | `TARGET_NOT_ORDER_PARTICIPANT` | 422 | Người bị hạn chế phải là bên còn lại của đơn hàng. |
| 147 | `INVALID_CURSOR` | 400 | Con trỏ phân trang không hợp lệ. |
| 148 | `INVALID_LIMIT` | 400 | Tham số giới hạn số lượng không hợp lệ. |
| 149 | `INVALID_CONVERSATION_ID` | 400 | Mã hội thoại không hợp lệ. |
| 150 | `INVALID_MESSAGE_ID` | 400 | Mã tin nhắn không hợp lệ. |
| 151 | `INVALID_CLIENT_MESSAGE_ID` | 400 | clientMessageId phải là chuỗi UUID hợp lệ. |
| 152 | `INVALID_TARGET` | 400 | Phải cung cấp chính xác một trong hai trường recipientId hoặc conversationId. |
| 153 | `CHAT_FORBIDDEN` | 403 | Hiện không thể gửi tin nhắn trong hội thoại này. |
| 154 | `CONVERSATION_NOT_FOUND` | 404 | Không tìm thấy hội thoại. |
| 155 | `RECIPIENT_NOT_FOUND` | 404 | Không tìm thấy người nhận. |
| 156 | `MESSAGE_NOT_IN_CONVERSATION` | 404 | Tin nhắn không thuộc hội thoại này. |
| 157 | `CLIENT_MESSAGE_ID_REUSED` | 409 | clientMessageId đã được sử dụng cho một tin nhắn khác. |
| 158 | `SELF_CHAT_NOT_ALLOWED` | 403 | Bạn không thể nhắn tin cho chính mình. |
| 159 | `MESSAGE_EMPTY` | 422 | Tin nhắn phải có nội dung văn bản, hình ảnh hoặc thẻ sản phẩm. |
| 160 | `MESSAGE_TOO_LONG` | 422 | Nội dung tin nhắn không được vượt quá 2000 ký tự. |
| 161 | `TOO_MANY_IMAGES` | 422 | Mỗi tin nhắn chỉ được đính kèm tối đa 5 ảnh. |
| 162 | `LISTING_NOT_SHAREABLE` | 422 | Bài đăng hiện không khả dụng để chia sẻ trong tin nhắn. |
| 163 | `INVALID_NOTIFICATION_ID` | 400 | Mã thông báo không hợp lệ. |
| 164 | `NOTIFICATION_NOT_FOUND` | 404 | Không tìm thấy thông báo. |
| 165 | `LOCATION_NOT_SUPPORTED` | 422 | Khu vực chưa nằm trong phạm vi phục vụ (102 phường/xã TP.HCM). |
| 166 | `CONTACT_INFO_NOT_ALLOWED` | 422 | Không được chia sẻ thông tin liên hệ hoặc địa chỉ chi tiết ngoài hệ thống. |
| 167 | `NEGOTIATION_NOT_ALLOWED` | 422 | Người bán không cho phép trả giá cho sản phẩm này. Vui lòng mua đúng giá niêm yết. |
| 168 | `INVALID_SELLER_RETURN_ACTION` | 422 | Hành động phản hồi trả hàng chỉ chấp nhận AGREE hoặc DISPUTE. |
| 169 | `RETURN_AWAITING_SELLER_RESPONSE` | 409 | Yêu cầu trả hàng đang trong thời gian chờ người bán phản hồi. |
| 170 | `RETURN_SELLER_RESPONSE_CLOSED` | 409 | Yêu cầu trả hàng không còn ở trạng thái chờ người bán phản hồi hoặc đã quá hạn. |
| 171 | `ORDER_NOT_SETTLABLE` | 409 | Đơn hàng chưa đủ điều kiện quyết toán COD. |
| 172 | `OFFERED_PRICE_EXCEEDS_LISTED_PRICE` | 422 | Giá đề xuất không được cao hơn giá niêm yết của sản phẩm. |
| 173 | `SELLER_CANNOT_CANCEL_PENDING_PAYMENT` | 403 | Người bán không thể hủy đơn hàng đang chờ người mua thanh toán trực tuyến. |
| 174 | `METHOD_NOT_ALLOWED` | 405 | Phương thức HTTP không được hỗ trợ cho đường dẫn này. |
| 175 | `UNSUPPORTED_MEDIA_TYPE` | 415 | Định dạng nội dung yêu cầu không được hỗ trợ. |
| 176 | `RESOURCE_NOT_FOUND` | 404 | Không tìm thấy đường dẫn hoặc tài nguyên yêu cầu. |
| 177 | `DATA_CONFLICT` | 409 | Dữ liệu bị xung đột hoặc vi phạm ràng buộc hệ thống. |
| 178 | `INTERNAL_SERVER_ERROR` | 500 | Đã xảy ra lỗi hệ thống. Vui lòng thử lại sau. |
| 179 | `INVALID_VIDEO` | 400 | Video không hợp lệ hoặc định dạng không được hỗ trợ. |
| 180 | `VIDEO_TOO_LARGE` | 413 | Video vượt quá dung lượng cho phép. |
| 181 | `VIDEO_TOO_LONG` | 422 | Video vượt quá thời lượng cho phép (phải dưới 30 giây). |

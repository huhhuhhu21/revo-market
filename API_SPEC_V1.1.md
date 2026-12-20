# REVO — TÀI LIỆU ĐẶC TẢ REST API & WEBSOCKET THỐNG NHẤT (V1.1)

**Phiên bản:** 1.1 (Bản hoàn chỉnh, đồng bộ 100% với mã nguồn Backend Spring Boot 4.1.2 / Java 25)  
**Ngày cập nhật:** 15/12/2026  
**Nền tảng:** Flutter Android · Spring Boot 4.1.2 (Java 25, Hibernate 7, Jackson 3 `tools.jackson.*`) · MySQL 8 (17 bảng, UTC) · Cloudflare R2 · VNPay Sandbox · DeepSeek AI (`deepseek-flash`) · Mailpit  
**Base URL REST:** `/api/v1`  
**WebSocket Endpoint:** `/ws/chat`  
**Tổng số endpoint:** **77 REST Endpoint + 1 WebSocket (`/ws/chat`)**  
**Swagger UI (Local):** `http://localhost:8080/swagger-ui/index.html` (bật/tắt qua `app.swagger.enabled`)

---

## Lịch sử thay đổi (Changelog)

| Phiên bản | Ngày | Tóm tắt thay đổi |
|---|---|---|
| **V1.0** | 10/12/2026 | Bản đặc tả thống nhất 74 REST endpoint + 1 WebSocket `/ws/chat`. |
| **V1.1** | 13/12/2026 | - **Thêm Nhóm L (Địa giới & Phí giao hàng — +2 REST endpoint, nâng tổng lên 76 REST + 1 WS):** `L01 GET /api/v1/locations/wards` (102 phường/xã TP.HCM) và `L02 GET /api/v1/locations/shipping-fee` (2 chế độ báo giá `15.000 / 25.000 / 35.000 VND`).<br>- **Cập nhật ràng buộc địa giới:** A11, B07, B08 (chỉ kiểm tra khi đổi địa giới), C01 trả `422 LOCATION_NOT_SUPPORTED` nếu ngoài 102 phường/xã TP.HCM đang active.<br>- **Cập nhật DTO giao dịch & phí:** Bổ sung `shippingFee`, `totalAmount` trên `C01–C04`; bổ sung `platformFeeRate`, `platformFeeAmount`, `sellerPayoutAmount` trên `C05`, `C08`, `C09`, `D03`; bổ sung `shippingFee`, `codAmount` trên `C08`, `D03`; bổ sung `cancelCode` (ban đầu 8 giá trị, mở rộng lên 9 giá trị ở V1.1.1) trên `C09`.<br>- **Cập nhật VNPay (`P01–P03`):** Thu đủ `codAmount = transactionPrice + shippingFee`; `P03 vnpay-return` bổ sung `paymentStatus` và `orderStatus`; `P02 vnpay-ipn` trả `RspCode: "99"` nếu gặp lỗi hệ thống.<br>- **Bổ sung Chỉ số uy tín công khai (`A14`):** Mở rộng `PublicUserProfileResponse` thêm khối `reputation` (`totalCompletedOrders`, `seller`, `buyer`).<br>- **Bổ sung Doanh thu sàn (`G04`):** Mở rộng `AdminStatisticsResponse` thêm khối `revenue` (`recognized`, `pendingSettlement`, `refunded`).<br>- **Đồng bộ toàn bộ hợp đồng sau rà soát Vòng 1–3:** Phân trang chuẩn `{ items, page, size, totalElements, hasNext }` cho `C02`, `C03`, `C08` (`size` `1..50`) và `B02/B04/B05` (`size` `1..50`); `B03` bổ sung quyền xem cho ADMIN ACTIVE và ghi chú `@JsonInclude(NON_NULL)`; `B06` trả `previewUrl` presigned 15 phút; `B13` đồng bộ thêm `listedPrice`, `itemCondition`; `C09` hỗ trợ ADMIN ACTIVE; WebSocket `/ws/chat` ngắt bằng mã `1008` khi thu hồi phiên/hết hạn JWT và chuẩn hóa ISO-8601 UTC; bổ sung bảng đối chiếu 1:1 toàn bộ **169 mã `ErrorCode`**. |
| **V1.1.1** | 15/12/2026 | - **Bổ sung endpoint `D04b POST /api/v1/admin/orders/{orderId}/pickup-failed` (+1 REST endpoint, nâng tổng lên 77 REST + 1 WS):** Cho phép `ADMIN ACTIVE` báo lấy hàng thất bại tại trạng thái `PENDING_PICKUP`, hủy đơn ngay (`CANCELED`, `cancelCode = PICKUP_FAILED`, hoàn `REFUNDED` nếu `ONLINE` đã `HELD`), giải phóng bài về `AVAILABLE`, ghi `PICKUP_FAILED` + `ORDER_CANCELED`, gửi thông báo `ORDER_PICKUP_FAILED` và tính lỗi người bán trên uy tín `A14`.<br>- Cập nhật enum `cancelCode` lên **9 giá trị** (thêm `PICKUP_FAILED`) và liệt kê đầy đủ `NotificationType` (gồm `ORDER_PICKUP_FAILED`). |

---

# PHẦN I — QUY ƯỚC CHUNG & DANH MỤC API

## 1. Hợp đồng kỹ thuật dùng chung

| Hạng mục | Quy ước áp dụng trong toàn bộ hệ thống |
|---|---|
| **Giao thức & JSON** | HTTPS (HTTP ở local); UTF-8; JSON `camelCase` (Jackson 3); upload ảnh `B06` dùng `multipart/form-data`. CORS cấu hình qua `app.cors.allowed-origin-patterns` và mở header `X-Request-ID`. |
| **Xác thực** | Header `Authorization: Bearer <accessToken>` (JWT chứa `sub` = `userId`, `sid` = `refresh_tokens.id`, `exp`). Backend kiểm tra `emailVerified`, trạng thái tài khoản (`ADMIN` phải `ACTIVE`) và phiên `sid` chưa bị thu hồi trên cả HTTP REST và WebSocket handshake. |
| **Phân quyền** | `PUBLIC` (không cần token), `AUTH` (USER hoặc ADMIN có phiên hợp lệ), `USER` (`role = USER`, chặn ADMIN bằng `403`), `ADMIN` (`role = ADMIN && status = ACTIVE`). Truy cập trái phép tài nguyên riêng tư (đơn hàng, yêu cầu mua, báo cáo, hội thoại, thông báo) luôn trả `404` để không lộ sự tồn tại bản ghi. |
| **Múi giờ** | Đồng bộ tuyệt đối **UTC (`+00:00`)** ở JVM, JDBC, Hibernate, Jackson và MySQL. Mọi thời điểm trên REST và WebSocket đều có kiểu `OffsetDateTime` chuẩn **ISO-8601 UTC đuôi `Z`** (ví dụ `2026-12-13T07:19:00Z`). Riêng `vnp_CreateDate`/`vnp_ExpireDate` gửi sang VNPay đổi sang `Asia/Ho_Chi_Minh`. |
| **Tiền tệ & Biểu phí** | Số nguyên VND (`long` / `BIGINT UNSIGNED`). Phí giao hàng: `15.000` (cùng phường/xã) / `25.000` (nội–nội) / `35.000` (có ngoại thành). Phí sàn trên `transactionPrice`: `<100k: 10.00%`, `100k..1M: 5.00%`, `>1M: 3.00%` (`HALF_UP`, trần `150.000 VND`). Tổng thanh toán (COD & VNPay): `codAmount = transactionPrice + shippingFee`. Phí chuyển hoàn = `0 VND`. |
| **Phân trang** | Danh sách thường: `{ items, page, size, totalElements, hasNext }` (`page >= 0`, chặn tràn `(long) page * size > Integer.MAX_VALUE` → `400 INVALID_PAGINATION`). Chat `F01` dùng opaque cursor (`hasNext`, `nextCursor`); Chat `F02` dùng `beforeId`/`afterId` (`hasMore`, `nextBeforeId`, `nextAfterId`, `lastId`). |
| **Response thành công** | Trả DTO trực tiếp (không bọc `data`); `204 No Content` không có body. |
| **Response lỗi chuẩn** | Mọi lỗi (kể cả lỗi khung Spring Security / `DispatcherType.ERROR` / lỗi hệ thống `500`) đều gắn header `X-Request-ID` và trả khung:<br>`{"error":{"code":"...","message":"...","details":[],"requestId":"..."}}` |
| **Thứ tự khóa DB** | C01: `User[S] (min -> max) → Listing[X]`; hủy/kiểm duyệt/hạn chế: `Order → Listing`; VNPay: `Order → PaymentTransaction`; Chat F03: `min(userId) → max(userId)`. |

## 2. Danh mục đầy đủ API (77 REST Endpoint + 1 WebSocket)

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
| 01 | A09 | `PATCH` | `/users/me/password` | AUTH |
| 01 | A10 | `GET` | `/users/me` | AUTH |
| 01 | A11 | `PATCH` | `/users/me` | AUTH |
| 01 | A14 | `GET` | `/users/{userId}/public-profile` | PUBLIC |
| 02 | B01 | `GET` | `/categories` | PUBLIC |
| 02 | B02 | `GET` | `/listings` | PUBLIC |
| 02 | B03 | `GET` | `/listings/{listingId}` | PUBLIC / Chủ bài / ADMIN |
| 02 | B04 | `GET` | `/users/me/listings` | USER |
| 02 | B05 | `GET` | `/users/{userId}/listings` | PUBLIC |
| 02 | B06 | `POST` | `/media/images` | USER theo `purpose` |
| 02 | B07 | `POST` | `/listings` | USER ACTIVE |
| 02 | B08 | `PATCH` | `/listings/{listingId}` | Chủ bài ACTIVE |
| 02 | B09 | `DELETE` | `/listings/{listingId}` | Chủ bài ACTIVE |
| 02 | B10 | `POST` | `/listings/{listingId}/hide` | Chủ bài ACTIVE |
| 02 | B11 | `POST` | `/listings/{listingId}/restore` | Chủ bài ACTIVE |
| 02 | B12 | `POST` | `/listings/{listingId}/mark-sold` | Chủ bài ACTIVE |
| 02 | B13 | `POST` | `/ai/listing-suggestions` | USER ACTIVE |
| **L** | **L01** | **`GET`** | **`/locations/wards`** | **PUBLIC** |
| **L** | **L02** | **`GET`** | **`/locations/shipping-fee`** | **PUBLIC (tùy chọn JWT)** |
| 03 | C01 | `POST` | `/purchase-requests` | USER ACTIVE |
| 03 | C02 | `GET` | `/purchase-requests/sent` | USER |
| 03 | C03 | `GET` | `/purchase-requests/received` | USER |
| 03 | C04 | `GET` | `/purchase-requests/{requestId}` | Buyer / Seller |
| 03 | C05 | `POST` | `/purchase-requests/{requestId}/accept` | Seller ACTIVE |
| 03 | C06 | `POST` | `/purchase-requests/{requestId}/reject` | Seller ACTIVE |
| 03 | C07 | `POST` | `/purchase-requests/{requestId}/withdraw` | Buyer |
| 03 | C08 | `GET` | `/orders` | USER |
| 03 | C09 | `GET` | `/orders/{orderId}` | Buyer / Seller / ADMIN |
| 03 | C10 | `POST` | `/orders/{orderId}/cancel` | Buyer / Seller |
| 03 | C11 | `POST` | `/orders/{orderId}/confirm-completion` | Buyer |
| 03 | P01 | `POST` | `/orders/{orderId}/payments/create` | Buyer ACTIVE |
| 03 | P02 | `GET` | `/payments/vnpay-ipn` | PUBLIC (HMAC-SHA512) |
| 03 | P03 | `GET` | `/payments/vnpay-return` | PUBLIC (HMAC-SHA512) |
| 04 | D01 | `POST` | `/orders/{orderId}/returns` | Buyer ACTIVE |
| 04 | D02 | `GET` | `/orders/{orderId}/returns` | Buyer / Seller / ADMIN |
| 04 | D03 | `GET` | `/admin/orders` | ADMIN ACTIVE |
| 04 | D04 | `POST` | `/admin/orders/{orderId}/pickup` | ADMIN ACTIVE |
| **04** | **D04b** | **`POST`** | **`/admin/orders/{orderId}/pickup-failed`** | **ADMIN ACTIVE** |
| 04 | D05 | `POST` | `/admin/orders/{orderId}/deliver` | ADMIN ACTIVE |
| 04 | D05b | `POST` | `/admin/orders/{orderId}/delivery-failed` | ADMIN ACTIVE |
| 04 | D06 | `POST` | `/admin/orders/{orderId}/return-shipping/complete` | ADMIN ACTIVE |
| 04 | D07 | `GET` | `/admin/returns` | ADMIN ACTIVE |
| 04 | D08 | `POST` | `/admin/returns/{returnId}/approve` | ADMIN ACTIVE |
| 04 | D09 | `POST` | `/admin/returns/{returnId}/reject` | ADMIN ACTIVE |
| 04 | D10 | `POST` | `/admin/returns/{returnId}/handover` | ADMIN ACTIVE |
| 04 | D11 | `POST` | `/admin/returns/{returnId}/receipt` | ADMIN ACTIVE |
| 05 | E01 | `POST` | `/reports` | USER (`RESTRICTED` chỉ `ORDER_COMPLAINT`) |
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

## Nhóm 01 — Xác thực, OTP, Hồ sơ & Uy tín công khai (`A01–A11`, `A14`)

- **A01 `POST /auth/register` (`201 Created`):** Body `{ "fullName", "contactType": "EMAIL", "contact", "password" }` (mật khẩu ≥8 ký tự, ≤72 byte UTF-8). Tạo tài khoản `PENDING_VERIFICATION` và gửi OTP 6 số qua SMTP. Trả `{ "userId", "status": "PENDING_VERIFICATION", "verification": { "channel": "EMAIL", "maskedTarget", "expiresInSeconds": 300, "resendAfterSeconds": 60 } }`.
- **A02 `POST /auth/register/verify` (`200 OK`):** Body `{ "userId", "otp" }`. Kích hoạt `ACTIVE`, bật `emailVerified = true`. Trả `{ "verified": true, "status": "ACTIVE" }`. Lỗi: `422 OTP_INVALID`/`OTP_EXPIRED`/`OTP_ALREADY_USED`, `429 OTP_ATTEMPTS_EXCEEDED`, `409 ACCOUNT_ALREADY_VERIFIED`.
- **A03 `POST /auth/register/resend` (`202 Accepted`):** Body `{ "userId" }`. Gửi lại OTP nếu đã qua 60 giây (ẩn tài khoản ADMIN bằng `404 ACCOUNT_NOT_FOUND`). Lỗi: `429 OTP_RESEND_TOO_SOON`, `409 ACCOUNT_ALREADY_VERIFIED`.
- **A04 `POST /auth/login` (`200 OK`):** Body `{ "login", "password" }`. Trả `AuthSessionResponse`:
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
      "emailVerified": true
    }
  }
  ```
  *(Lưu ý: không có trường `phoneVerified` do đã lược bỏ A12–A13.)* Sai 5 lần/15p → `429 LOGIN_TEMPORARILY_LOCKED`.
- **A05 `POST /auth/refresh` (`200 OK`):** Body `{ "refreshToken" }`. Xoay vòng `token_hash` trên cùng phiên `sid`, trả `AuthSessionResponse` mới.
- **A06 `POST /auth/logout` (`204 No Content`):** Thu hồi phiên `sid` hiện tại và ngắt các kết nối WebSocket `/ws/chat` thuộc đúng `sid` bằng mã `1008` sau commit.
- **A07 `POST /auth/password/forgot` (`202 Accepted`):** Body `{ "login" }`. Luôn trả thông báo trung tính `{ "message": "..." }`.
- **A08 `POST /auth/password/reset` (`204 No Content`):** Body `{ "login", "otp", "newPassword" }`. Đổi mật khẩu, xóa khóa đăng nhập tạm thời, thu hồi toàn bộ phiên và ngắt toàn bộ WebSocket của tài khoản (mã `1008`).
- **A09 `PATCH /users/me/password` (`204 No Content`):** Body `{ "currentPassword", "newPassword" }`. Đổi mật khẩu, xóa khóa đăng nhập tạm thời, thu hồi toàn bộ phiên và ngắt toàn bộ WebSocket (mã `1008`).
- **A10 `GET /users/me` (`200 OK`):** Trả `PrivateUserResponse`:
  ```json
  {
    "id": 12,
    "role": "USER",
    "status": "ACTIVE",
    "fullName": "Nguyễn Văn A",
    "email": "a@example.com",
    "phone": "0912345678",
    "emailVerified": true,
    "avatarUrl": null,
    "addressLine": "123 Lê Lợi",
    "province": "Thành phố Hồ Chí Minh",
    "ward": "Phường Bến Thành",
    "createdAt": "2026-12-13T07:00:00Z",
    "updatedAt": "2026-12-13T07:05:00Z"
  }
  ```
- **A11 `PATCH /users/me` (`200 OK`):** JSON patch whitelist gồm `fullName`, `phone`, `avatarUrl`, `addressLine`, `province`, `ward` (từ chối trường lạ hoặc body rỗng → `400 VALIDATION_ERROR`). Trùng SĐT trả `409 CONTACT_ALREADY_USED`.
  - **Ràng buộc địa giới (V1.1):** Chỉ kiểm tra khi patch có chứa `province` hoặc `ward`:
    - Ghép với giá trị hiện tại thành cặp hiệu lực `(effectiveProvince, effectiveWard)`.
    - Cả 2 là `null` → cho phép xóa địa chỉ.
    - Chỉ 1 trong 2 khác `null` → `400 VALIDATION_ERROR`.
    - Cả 2 khác `null` → bắt buộc khớp 102 phường/xã TP.HCM đang active (sai → `422 LOCATION_NOT_SUPPORTED`) và lưu tên chuẩn.
  - Trả `PrivateUserResponse` mới nhất.
- **A14 `GET /users/{userId}/public-profile` (`200 OK`):** Trả `PublicUserProfileResponse` (chỉ áp dụng cho `USER` đã kích hoạt; `ADMIN` hoặc `PENDING_VERIFICATION` trả `404 USER_NOT_FOUND`):
  ```json
  {
    "id": 12,
    "fullName": "Nguyễn Văn A",
    "avatarUrl": null,
    "joinedAt": "2026-12-13T07:00:00Z",
    "reputation": {
      "totalCompletedOrders": 2,
      "seller": {
        "completedSalesCount": 2,
        "returnedSalesCount": 1,
        "sellerFaultCanceledCount": 1,
        "fulfillmentRate": 50.0
      },
      "buyer": {
        "completedPurchasesCount": 0,
        "deliveryFailedCount": 0,
        "buyerFaultCanceledCount": 0,
        "receiveRate": null
      }
    }
  }
  ```
  - `fulfillmentRate` và `receiveRate` có kiểu số thập phân 1 chữ số (`BigDecimal`, làm tròn `HALF_UP`), trả `null` khi mẫu số = `0`.

---

## Nhóm L — Địa giới hành chính TP.HCM & Tính phí giao hàng (`L01–L02`) *(Mới V1.1)*

### L01 — `GET /api/v1/locations/wards` (`PUBLIC`, `200 OK`)
Trả danh sách phường/xã TP.HCM đang hoạt động (`is_active = true`), sắp xếp `name ASC, id ASC`.

- **Query parameters (tùy chọn):**
  - `zone` (`String`): `INNER` (78 Phường) hoặc `OUTER` (24 Xã), không phân biệt hoa/thường; bỏ trống trả đủ 102 đơn vị. Giá trị khác → `400 INVALID_FILTER`.
  - `q` (`String`, ≤100 ký tự): từ khóa tìm kiếm trong `name` (chuẩn hóa Unicode NFC, gom khoảng trắng, escape `!/%/_`). Dài >100 ký tự → `400 INVALID_FILTER`.
- **Response `200 OK` (`ServiceWardListResponse`):**
  ```json
  {
    "province": "Thành phố Hồ Chí Minh",
    "totalWards": 102,
    "items": [
      {
        "id": 12,
        "code": "phuong-an-dong",
        "name": "Phường An Đông",
        "unitType": "PHUONG",
        "zone": "INNER"
      },
      {
        "id": 83,
        "code": "xa-binh-chanh",
        "name": "Xã Bình Chánh",
        "unitType": "XA",
        "zone": "OUTER"
      }
    ]
  }
  ```
- **Mã lỗi:** `400 INVALID_FILTER`.

### L02 — `GET /api/v1/locations/shipping-fee` (`PUBLIC` / tùy chọn JWT, `200 OK`)
Ước tính phí giao hàng theo đúng **1 trong 2 chế độ** (truyền thiếu hoặc trộn tham số giữa 2 chế độ → `400 INVALID_FILTER`):

- **Chế độ (a) — Theo bài đăng:** `?listingId=15&deliveryWard=Xã Bình Chánh` (không truyền kèm `fromWard`/`toWard`).
  - Kiểm tra quyền xem bài giống `B03` (dùng JWT nếu client có gửi; ẩn/xóa/không đủ quyền trả `404 LISTING_NOT_FOUND`).
  - Lấy địa giới của bài qua `resolveWardForShipping` (không lọc `is_active` để bài cũ không lỗi) làm điểm đi; `deliveryWard` phải thuộc `"Thành phố Hồ Chí Minh"` và đang `is_active = true`.
- **Chế độ (b) — Theo cặp phường/xã:** `?fromWard=Phường Bến Thành&toWard=Xã Bình Chánh` (không truyền kèm `listingId`/`deliveryWard`).
  - Cả 2 đều phải thuộc `"Thành phố Hồ Chí Minh"` và đang `is_active = true`.
- **Response `200 OK` (`ShippingFeeQuoteResponse`):**
  ```json
  {
    "fromWard": "Phường Bến Thành",
    "fromZone": "INNER",
    "toWard": "Xã Bình Chánh",
    "toZone": "OUTER",
    "sameWard": false,
    "shippingFee": 35000
  }
  ```
- **Mã lỗi:** `400 INVALID_FILTER`, `400 INVALID_LISTING_ID`, `404 LISTING_NOT_FOUND`, `422 LOCATION_NOT_SUPPORTED`.

---

## Nhóm 02 — Danh mục công khai, Bài đăng, Ảnh & AI (`B01–B13`)

- **B01 `GET /categories` (`200 OK`):** Trả `{ "items": [{ "id": 1, "name": "Điện tử" }] }` (chỉ danh mục `ACTIVE`, sắp `name ASC`).
- **B02 `GET /listings` (`200 OK`):** Query `page` (≥0), `size` (`1..50`, mặc định `20`), `q` (≤100), `categoryId`, `minPrice`, `maxPrice`, `condition` (`NEW`/`USED`, không phân biệt hoa/thường), `province` (≤100), `ward` (≤100). Chỉ trả bài `AVAILABLE` công khai, sắp `createdAt DESC, id DESC`.
  - **Response (`ListingSearchResponse`):**
    ```json
    {
      "items": [
        {
          "id": 15,
          "title": "Tai nghe Sony WH-1000XM5",
          "listedPrice": 4500000,
          "itemCondition": "USED",
          "category": { "id": 1, "name": "Điện tử" },
          "province": "Thành phố Hồ Chí Minh",
          "ward": "Phường Bến Thành",
          "thumbnailUrl": "https://...",
          "status": "AVAILABLE",
          "createdAt": "2026-12-13T07:10:00Z"
        }
      ],
      "page": 0,
      "size": 20,
      "totalElements": 1,
      "hasNext": false
    }
    ```
- **B03 `GET /listings/{listingId}` (`200 OK`):** Chi tiết bài đăng (`ListingDetailResponse`). Cho phép công khai (bài `AVAILABLE`/`SOLD`, `!isAdminHidden`, seller `ACTIVE`), chủ bài, người mua có đơn xem được (`IN_TRANSACTION`/`SOLD` khi `!isAdminHidden`), và **ADMIN ACTIVE** (xem được mọi bài chưa xóa, kể cả bài ẩn). Bài `is_deleted = true` trả `404 LISTING_NOT_FOUND`.
  - *Hợp đồng JSON (`@JsonInclude(NON_NULL)`):* 9 trường quản lý chủ bài (`hiddenReasonType`, `isAdminHidden`, `isDeleted`, `canEdit`, `canHide`, `canRestore`, `canDelete`, `canMarkSold`, `lockReason`) **chỉ xuất hiện khi người xem là chủ bài**; bị lược bỏ khỏi JSON với khách, buyer khác và ADMIN.
  - **Response (`ListingDetailResponse` — góc nhìn chủ bài):**
    ```json
    {
      "id": 15,
      "seller": { "id": 12, "fullName": "Nguyễn Văn A", "avatarUrl": null },
      "category": { "id": 1, "name": "Điện tử", "status": "ACTIVE" },
      "title": "Tai nghe Sony WH-1000XM5",
      "description": "Còn bảo hành 6 tháng",
      "listedPrice": 4500000,
      "itemCondition": "USED",
      "province": "Thành phố Hồ Chí Minh",
      "ward": "Phường Bến Thành",
      "status": "AVAILABLE",
      "images": [{ "id": 101, "url": "https://...", "sortOrder": 1 }],
      "createdAt": "2026-12-13T07:10:00Z",
      "updatedAt": "2026-12-13T07:10:00Z",
      "isAdminHidden": false,
      "isDeleted": false,
      "canEdit": true,
      "canHide": true,
      "canRestore": false,
      "canDelete": true,
      "canMarkSold": true
    }
    ```
- **B04 `GET /users/me/listings` (`200 OK`, chỉ `USER`):** Query `page`, `size` (`1..50`, mặc định `20`), `status` (`ALL`/`AVAILABLE`/`IN_TRANSACTION`/`HIDDEN`/`SOLD`). Trả `MyListingsResponse` (`items[*]` là `OwnerListingCard` kèm đầy đủ cờ `canEdit`, `canHide`, `canRestore`, `canDelete`, `canMarkSold`, `lockReason`).
- **B05 `GET /users/{userId}/listings` (`200 OK`):** Query `page`, `size` (`1..50`, mặc định `20`), `status` (`ALL`/`AVAILABLE`/`SOLD`). Trả `ListingSearchResponse` (bài công khai của seller `ACTIVE`).
- **B06 `POST /media/images` (`201 Created`):** `multipart/form-data` với part `file` (≤3 MB, JPEG/PNG/WebP kiểm tra magic bytes) và query `purpose` (mặc định `LISTING_IMAGE`):
  - `LISTING_IMAGE`, `RETURN_EVIDENCE`, `CHAT_MESSAGE`: chỉ `USER ACTIVE`.
  - `REPORT_EVIDENCE`: `USER ACTIVE` và `USER RESTRICTED`.
  - Trả `MediaUploadResponse`: `{ "uploadToken", "previewUrl", "mimeType", "sizeBytes", "expiresAt" }` (`previewUrl` là Presigned URL staging 15 phút).
- **B07 `POST /listings` (`201 Created`):** Body `CreateListingRequest`:
  ```json
  {
    "title": "Tai nghe Sony WH-1000XM5",
    "description": "Còn mới 98%",
    "categoryId": 1,
    "listedPrice": 4500000,
    "itemCondition": "USED",
    "province": "Thành phố Hồ Chí Minh",
    "ward": "Phường Bến Thành",
    "images": [{ "uploadToken": "<token>", "sortOrder": 1 }]
  }
  ```
  - `listedPrice`: số nguyên VND `1 .. 100000000000`.
  - `(province, ward)` bắt buộc thuộc 102 phường/xã TP.HCM đang active (sai → `422 LOCATION_NOT_SUPPORTED`), lưu tên chuẩn.
  - Trả `ListingDetailResponse` (`201 Created` + header `Location`).
- **B08 `PATCH /listings/{listingId}` (`200 OK`):** JSON patch whitelist: `title`, `description`, `categoryId`, `listedPrice`, `itemCondition`, `province`, `ward`, `images` (`[{ "imageId": 101, "sortOrder": 1 }, { "uploadToken": "...", "sortOrder": 2 }]`).
  - Tự động chốt các yêu cầu `PENDING` quá hạn trước khi kiểm tra khóa (`409 LISTING_LOCKED`).
  - Chỉ kiểm tra danh mục `ACTIVE` nếu đổi sang `categoryId` khác hiện tại.
  - Chỉ gọi `requireActiveWard(...)` nếu patch có `province`/`ward` và cặp hiệu lực **khác** cặp đang lưu của bài (giữ nguyên địa giới cũ không bị chặn ngay cả khi phường/xã đó bị tắt về sau; đổi sang khu vực không hỗ trợ → `422 LOCATION_NOT_SUPPORTED`).
- **B09 `DELETE /listings/{listingId}` (`204 No Content`):** Xóa logic (`is_deleted = true`), idempotent; chủ bài chưa có SĐT vẫn xóa được.
- **B10 `POST /listings/{listingId}/hide` (`200 OK`):** Chủ bài tự ẩn (`status = HIDDEN`, `hiddenReasonType = SELLER`).
- **B11 `POST /listings/{listingId}/restore` (`200 OK`):** Khôi phục bài `HIDDEN (SELLER/RETURNED)` về `AVAILABLE` (danh mục phải `ACTIVE`, không bị ADMIN ẩn).
- **B12 `POST /listings/{listingId}/mark-sold` (`200 OK`):** Không nhận body (hoặc `{}`). Idempotent; chuyển `SOLD` và kết thúc (`ENDED`) các yêu cầu mua `PENDING` còn hạn trong cùng transaction.
- **B13 `POST /ai/listing-suggestions` (`200 OK`):** Body `{ "descriptionInput", "imageUploadTokens", "listingId" }`. Trả `ListingSuggestionResponse`: `{ "suggestedTitle", "suggestedCategory": { "id", "name" }, "listedPrice", "itemCondition", "warnings": [] }`. Fail-fast `503 AI_UNAVAILABLE` nếu thiếu API key.

---

## Nhóm 03 — Yêu cầu mua, Đơn hàng & Thanh toán VNPay (`C01–C11`, `P01–P03`)

- **C01 `POST /purchase-requests` (`201 Created`):**
  - Body `CreatePurchaseRequestRequest`:
    ```json
    {
      "listingId": 15,
      "offeredPrice": 500000,
      "paymentMethod": "COD",
      "note": "Giao giờ hành chính",
      "recipientName": "Trần Văn B",
      "recipientPhone": "0987654321",
      "deliveryAddressLine": "45 Phạm Hùng",
      "deliveryProvince": "Thành phố Hồ Chí Minh",
      "deliveryWard": "Phường Chánh Hưng"
    }
    ```
  - Xác thực `(deliveryProvince, deliveryWard)` thuộc 102 phường/xã TP.HCM đang active (`422 LOCATION_NOT_SUPPORTED`), tính `shippingFee` cố định theo tuyến `(listing.ward → deliveryWard)`, chặn tràn `offeredPrice + shippingFee` và `totalAmount * 100L` (`400 VALIDATION_ERROR`).
  - **Response `201 Created` (`PurchaseRequestResponse`):**
    ```json
    {
      "id": 40,
      "listing": { "id": 15, "currentTitle": "Tai nghe Sony WH-1000XM5", "detailAccessible": true },
      "buyer": { "id": 20, "fullName": "Trần Văn B" },
      "seller": { "id": 12, "fullName": "Nguyễn Văn A" },
      "offeredPrice": 500000,
      "shippingFee": 25000,
      "totalAmount": 525000,
      "paymentMethod": "COD",
      "note": "Giao giờ hành chính",
      "status": "PENDING",
      "deliveryContact": {
        "recipientName": "Trần Văn B",
        "recipientPhone": "0987654321",
        "deliveryAddressLine": "45 Phạm Hùng",
        "deliveryProvince": "Thành phố Hồ Chí Minh",
        "deliveryWard": "Phường Chánh Hưng"
      },
      "createdAt": "2026-12-13T07:15:00Z",
      "expiresAt": "2026-12-15T07:15:00Z",
      "respondedAt": null,
      "orderId": null,
      "canAccept": false,
      "canReject": false,
      "canWithdraw": true
    }
    ```
- **C02 `GET /purchase-requests/sent` (`200 OK`, chỉ `USER`):** Query `status` (`ALL`/enum), `page`, `size` (`1..50`, mặc định `20`). Trả `SentPurchaseRequestPage` (`{ items, page, size, totalElements, hasNext }`), mỗi phần tử `SentPurchaseRequestItem`:
  ```json
  {
    "id": 40,
    "listing": { "id": 15, "currentTitle": "Tai nghe Sony WH-1000XM5", "detailAccessible": true },
    "offeredPrice": 500000,
    "shippingFee": 25000,
    "totalAmount": 525000,
    "paymentMethod": "COD",
    "status": "PENDING",
    "createdAt": "2026-12-13T07:15:00Z",
    "expiresAt": "2026-12-15T07:15:00Z",
    "orderId": null,
    "canWithdraw": true
  }
  ```
- **C03 `GET /purchase-requests/received` (`200 OK`, chỉ `USER`):** Query `status`, `page`, `size` (`1..50`, mặc định `20`). Trả `ReceivedPurchaseRequestPage` (`{ items, page, size, totalElements, hasNext }`), mỗi phần tử `ReceivedPurchaseRequestItem`:
  ```json
  {
    "id": 40,
    "listing": { "id": 15, "currentTitle": "Tai nghe Sony WH-1000XM5", "detailAccessible": true },
    "buyer": { "id": 20, "fullName": "Trần Văn B" },
    "offeredPrice": 500000,
    "shippingFee": 25000,
    "totalAmount": 525000,
    "paymentMethod": "COD",
    "status": "PENDING",
    "createdAt": "2026-12-13T07:15:00Z",
    "expiresAt": "2026-12-15T07:15:00Z",
    "orderId": null,
    "canAccept": true,
    "canReject": true
  }
  ```
- **C04 `GET /purchase-requests/{requestId}` (`200 OK`):** Trả `PurchaseRequestResponse` đầy đủ (chỉ buyer/seller; người ngoài trả `404 PURCHASE_REQUEST_NOT_FOUND`).
- **C05 `POST /purchase-requests/{requestId}/accept` (`201 Created` / `200 OK` retry):** Không nhận body. Tạo đơn hàng snapshot `shippingFee`, `codAmount`, `platformFeeRate`, `platformFeeAmount`, `sellerPayoutAmount`. Trả `AcceptPurchaseRequestResponse`:
  ```json
  {
    "purchaseRequestId": 40,
    "purchaseRequestStatus": "ACCEPTED",
    "order": {
      "id": 31,
      "status": "PENDING_PICKUP",
      "codStatus": "NOT_COLLECTED",
      "paymentMethod": "COD",
      "transactionPrice": 500000,
      "shippingFee": 25000,
      "codAmount": 525000,
      "platformFeeRate": 5.00,
      "platformFeeAmount": 25000,
      "sellerPayoutAmount": 475000,
      "createdAt": "2026-12-13T07:20:00Z",
      "pickupDeadline": "2026-12-15T07:20:00Z",
      "paymentExpiresAt": null
    }
  }
  ```
  *(Đơn `ONLINE`: `status = PENDING_PAYMENT`, `pickupDeadline = null`, `paymentExpiresAt = createdAt + 15p`.)*
- **C06 `POST /purchase-requests/{requestId}/reject` (`200 OK`):** Không nhận body. Người ngoài trả `404`; buyer trả `403 NOT_LISTING_OWNER`. Trả `PurchaseRequestResponse`.
- **C07 `POST /purchase-requests/{requestId}/withdraw` (`200 OK`):** Không nhận body. Người ngoài trả `404`; seller trả `403 NOT_REQUEST_BUYER`. Trả `PurchaseRequestResponse`.
- **C08 `GET /orders` (`200 OK`, chỉ `USER`):** Query `role` (`ALL`/`BUYER`/`SELLER`), `status` (`ALL`/`PROCESSING`/`COMPLETED`/`CANCELED`/`RETURNED`), `page`, `size` (`1..50`, mặc định `20`). Trả `OrderPageResponse` (`{ items, page, size, totalElements, hasNext }`), mỗi phần tử `OrderCardResponse`:
  ```json
  {
    "id": 31,
    "listing": { "id": 15, "currentTitle": "Tai nghe Sony WH-1000XM5", "detailAccessible": true },
    "roleInOrder": "BUYER",
    "transactionPrice": 500000,
    "shippingFee": 25000,
    "codAmount": 525000,
    "platformFeeRate": 5.00,
    "platformFeeAmount": 25000,
    "sellerPayoutAmount": 475000,
    "paymentMethod": "COD",
    "status": "PENDING_PICKUP",
    "codStatus": "NOT_COLLECTED",
    "createdAt": "2026-12-13T07:20:00Z",
    "updatedAt": "2026-12-13T07:20:00Z",
    "canPay": false,
    "canCancel": true,
    "canConfirmCompletion": false
  }
  ```
- **C09 `GET /orders/{orderId}` (`200 OK`):** Cho phép `Buyer`, `Seller` hoặc `ADMIN ACTIVE` (với ADMIN mọi cờ thao tác mua/bán là `false`); người ngoài trả `404 ORDER_NOT_FOUND`. Trả `OrderDetailResponse`:
  ```json
  {
    "id": 31,
    "purchaseRequestId": 40,
    "listing": { "id": 15, "currentTitle": "Tai nghe Sony WH-1000XM5", "detailAccessible": true },
    "buyer": { "id": 20, "fullName": "Trần Văn B" },
    "seller": { "id": 12, "fullName": "Nguyễn Văn A" },
    "transactionPrice": 500000,
    "paymentMethod": "COD",
    "shippingFee": 25000,
    "codAmount": 525000,
    "platformFeeRate": 5.00,
    "platformFeeAmount": 25000,
    "sellerPayoutAmount": 475000,
    "status": "CANCELED",
    "codStatus": "NO_COLLECTION",
    "deliveryContact": {
      "recipientName": "Trần Văn B",
      "recipientPhone": "0987654321",
      "deliveryAddressLine": "45 Phạm Hùng",
      "deliveryProvince": "Thành phố Hồ Chí Minh",
      "deliveryWard": "Phường Chánh Hưng"
    },
    "pickupDeadline": "2026-12-15T07:20:00Z",
    "paymentExpiresAt": null,
    "pickedUpAt": null,
    "deliveredAt": null,
    "completedAt": null,
    "canceledAt": "2026-12-13T07:25:00Z",
    "cancelCode": "SELLER_CANCEL_BEFORE_PICKUP",
    "cancelReason": "Hết hàng",
    "canceledBy": { "id": 12, "actorType": "SELLER" },
    "codCollectedAt": null,
    "codSettledAt": null,
    "codRefundedAt": null,
    "cancellation": { "returnShippingPending": false, "requestedAt": null },
    "shippingTimeline": [
      {
        "eventType": "ORDER_CANCELED",
        "actualAt": "2026-12-13T07:25:00Z",
        "recordedAt": "2026-12-13T07:25:00Z",
        "actorType": "SELLER"
      }
    ],
    "returnRequestId": null,
    "createdAt": "2026-12-13T07:20:00Z",
    "updatedAt": "2026-12-13T07:25:00Z",
    "canPay": false,
    "canCancel": false,
    "canConfirmCompletion": false,
    "canRequestReturn": false
  }
  ```
  - `cancelCode` nhận `null` nếu đơn chưa hủy, hoặc 1 trong 9 giá trị: `BUYER_CANCEL_BEFORE_PICKUP`, `SELLER_CANCEL_BEFORE_PICKUP`, `BUYER_CANCEL_IN_TRANSIT`, `PAYMENT_EXPIRED`, `PICKUP_EXPIRED`, `PICKUP_FAILED`, `DELIVERY_FAILED`, `ADMIN_HIDE`, `USER_RESTRICTED`.
- **C10 `POST /orders/{orderId}/cancel` (`200 OK` / `202 Accepted`):** Body chỉ nhận duy nhất `{ "reason": "..." }` (1–2.000 ký tự).
  - Trước pickup (`PENDING_PAYMENT` / `PENDING_PICKUP`): hủy ngay (`200 OK`, trả `OrderDetailResponse`), gán `BUYER_CANCEL_BEFORE_PICKUP` hoặc `SELLER_CANCEL_BEFORE_PICKUP`; nếu đơn `ONLINE` đã `HELD` thì tự chuyển `REFUNDED`, ghi `COD_REFUNDED` và gửi thông báo hoàn tiền.
  - Khi `IN_TRANSIT`: chỉ buyer được gọi (`202 Accepted`, trả `CancelPendingResponse`), ghi sự kiện `CANCEL_REQUESTED` kèm `'cancel_code': 'BUYER_CANCEL_IN_TRANSIT'`, chờ `D06`.
- **C11 `POST /orders/{orderId}/confirm-completion` (`200 OK`):** Không nhận body (hoặc `{}`). Buyer xác nhận `COMPLETED` sau `DELIVERED` (COD giữ `HELD`). Trả `OrderDetailResponse`.
- **P01 `POST /orders/{orderId}/payments/create` (`200 OK`):** Chỉ Buyer `ACTIVE` của đơn `ONLINE` ở trạng thái `PENDING_PAYMENT` (bài không bị ADMIN ẩn, seller còn `ACTIVE`, còn >1 giây trước `paymentExpiresAt`; người ngoài trả `404`). Tạo giao dịch thu đủ `amount = order.codAmount`, gửi `vnp_Amount = codAmount * 100`. Trả `CreatePaymentResponse`:
  ```json
  {
    "orderId": 32,
    "txnRef": "REVO32T1765610400123Ra1b2c3d4",
    "provider": "VNPAY",
    "amount": 6035000,
    "paymentUrl": "https://sandbox.vnpayment.vn/paymentv2/vpcpay.html?...",
    "expiresAt": "2026-12-13T07:35:00Z"
  }
  ```
- **P02 `GET /payments/vnpay-ipn` (`200 OK`, `PUBLIC`):** Xác thực `vnp_SecureHash` (HMAC-SHA512 UTF-8) và `vnp_TmnCode`, khóa **`Order → PaymentTransaction`**, đối chiếu `vnp_Amount == tx.amount * 100` (`codAmount * 100`). Trả `{"RspCode": "00"|"01"|"02"|"04"|"97"|"99", "Message": "..."}`.
- **P03 `GET /payments/vnpay-return` (`200 OK`, `PUBLIC`):** Chạy chung lõi xác thực với `P02` và trả thêm `paymentStatus` & `orderStatus` để Flutter phân biệt `SUCCESS` với `REFUND_REQUIRED`:
  ```json
  {
    "rspCode": "00",
    "message": "Confirm Success",
    "txnRef": "REVO32T1765610400123Ra1b2c3d4",
    "responseCode": "00",
    "paymentStatus": "SUCCESS",
    "orderStatus": "PENDING_PICKUP"
  }
  ```

---

## Nhóm 04 — Trả hàng & Vận hành giao nhận ADMIN (`D01–D11`, `D04b`, `D05b`)

- **D01 `POST /orders/{orderId}/returns` (`201 Created` / `200 OK` retry):** Người ngoài trả `404 ORDER_NOT_FOUND`.
  - *Lưu ý hợp đồng JSON:* `evidenceImages` là mảng object `[{"uploadToken": "..."}]` (1–5 ảnh `RETURN_EVIDENCE`), khác với mảng chuỗi token của `E01`/`F03`:
    ```json
    {
      "reason": "Sản phẩm không đúng mô tả",
      "evidenceImages": [{ "uploadToken": "<token>" }]
    }
    ```
  - Trả `ReturnRequestResponse` (`evidenceImages` là mảng Presigned URL đã lọc bỏ `null`).
- **D02 `GET /orders/{orderId}/returns` (`200 OK`):** Buyer / Seller / ADMIN ACTIVE. Trả `{ "returnRequest": ReturnRequestResponse | null }`.
- **D03 `GET /admin/orders` (`200 OK`):** Query `status`, `codStatus`, `orderId`, `page`, `size` (`1..100`, mặc định `20`). Trả `AdminOrderPageResponse`, mỗi phần tử `AdminOrderItem`:
  ```json
  {
    "id": 32,
    "buyerId": 20,
    "sellerId": 12,
    "status": "PENDING_PICKUP",
    "codStatus": "HELD",
    "paymentMethod": "ONLINE",
    "transactionPrice": 6000000,
    "shippingFee": 35000,
    "codAmount": 6035000,
    "platformFeeRate": 3.00,
    "platformFeeAmount": 150000,
    "sellerPayoutAmount": 5850000,
    "pickedUpAt": null,
    "deliveredAt": null,
    "hasCancellationPending": false,
    "createdAt": "2026-12-13T07:20:00Z"
  }
  ```
- **D04 `POST /admin/orders/{orderId}/pickup` (`200 OK`):** Body `{ "actualAt", "note" }`. Chuyển `PENDING_PICKUP → IN_TRANSIT` (chặn nếu bài bị ADMIN ẩn).
- **D04b `POST /admin/orders/{orderId}/pickup-failed` (`200 OK`, `ADMIN ACTIVE`):** Báo lấy hàng từ người bán thất bại khi đơn còn ở `PENDING_PICKUP`.
  - **Request body (`AdminPickupFailedRequest`):**
    ```json
    {
      "actualAt": "2026-12-15T04:30:00Z",
      "reason": "Người bán không nghe máy 3 lần liên tiếp"
    }
    ```
    (`actualAt` bắt buộc `@NotNull` ISO-8601 UTC nằm trong `[pickupBaseTime, now]`; `reason` bắt buộc `@NotBlank`, 1–2.000 ký tự sau `trim()`).
  - **Nghiệp vụ:** Khóa theo thứ tự **`Order → Listing`** (`READ_COMMITTED`), chốt hủy đơn trực tiếp (`status = CANCELED`, `cancelCode = PICKUP_FAILED`, `canceledBy = admin`); nếu đơn `COD` chuyển `codStatus = NO_COLLECTION`, nếu đơn `ONLINE` đã `HELD` chuyển `codStatus = REFUNDED` + ghi `codRefundedAt` + nối sự kiện `COD_REFUNDED` + gửi `Notification.onlineOrderRefunded`; giải phóng bài từ `IN_TRANSACTION → AVAILABLE`; nối 2 sự kiện `PICKUP_FAILED` và `ORDER_CANCELED` vào `shipping_history`; gửi thông báo `ORDER_PICKUP_FAILED` cho buyer và seller; cộng vào `sellerFaultCanceledCount` của uy tín `A14`. Idempotent (`200 OK`) nếu cùng `ADMIN` gửi lại cùng `reason`.
  - **Response `200 OK` (`AdminPickupResponse`):**
    ```json
    {
      "id": 1041,
      "buyerId": 12,
      "sellerId": 4,
      "status": "CANCELED",
      "codStatus": "REFUNDED",
      "transactionPrice": 4850000,
      "pickedUpAt": null,
      "deliveredAt": null,
      "hasCancellationPending": false,
      "createdAt": "2026-12-15T02:30:00Z",
      "updatedAt": "2026-12-15T04:30:00Z",
      "shippingTimeline": [
        { "eventType": "PICKUP_FAILED", "actualAt": "2026-12-15T04:30:00Z", "recordedAt": "2026-12-15T04:30:00Z", "actorType": "ADMIN" },
        { "eventType": "ORDER_CANCELED", "actualAt": "2026-12-15T04:30:00Z", "recordedAt": "2026-12-15T04:30:00Z", "actorType": "ADMIN" },
        { "eventType": "COD_REFUNDED", "actualAt": "2026-12-15T04:30:00Z", "recordedAt": "2026-12-15T04:30:00Z", "actorType": "SYSTEM" }
      ]
    }
    ```
  - **Mã lỗi chính:** `400 INVALID_ORDER_ID`, `400 VALIDATION_ERROR`, `403 FORBIDDEN`, `404 ORDER_NOT_FOUND`, `409 PICKUP_ALREADY_RECORDED`, `409 ORDER_NOT_READY_FOR_PICKUP`, `422 PICKUP_TIME_INVALID`.
- **D05 `POST /admin/orders/{orderId}/deliver` (`200 OK`):** Body `{ "actualAt", "note" }`. Chuyển `IN_TRANSIT → DELIVERED`, `codStatus = HELD` (nếu COD).
- **D05b `POST /admin/orders/{orderId}/delivery-failed` (`200 OK`):** Body `{ "actualAt", "reason" }` (1–2.000 ký tự). Ghi sự kiện `DELIVERY_FAILED` + `CANCEL_REQUESTED` (`actor_type = ADMIN`, `cancel_code = DELIVERY_FAILED`), idempotent theo `actor_type == ADMIN` và cùng `reason`.
- **D06 `POST /admin/orders/{orderId}/return-shipping/complete` (`200 OK`):** Body `{ "actualAt", "note" }`. Chốt `CANCELED`, gán `cancelCode` từ JSON `'cancel_code'` (hoặc fallback `actor_type`), hoàn `REFUNDED` + ghi `COD_REFUNDED` nếu đơn `ONLINE` đã `HELD`, giải phóng bài về `AVAILABLE`.
- **D07 `GET /admin/returns` (`200 OK`):** Query `status`, `orderId`, `page`, `size` (`1..100`).
- **D08 `POST /admin/returns/{returnId}/approve` (`200 OK`):** Body tùy chọn `{ "note" }` → `AWAITING_HANDOVER` (`returnDeadline` động từ `OrderTimeoutConfig`).
- **D09 `POST /admin/returns/{returnId}/reject` (`200 OK`):** Body `{ "reason" }` (≤2.000 ký tự) → `REJECTED`.
- **D10 `POST /admin/returns/{returnId}/handover` (`200 OK`):** Body `{ "actualAt", "note" }` → `RETURNING` (lỗi mốc thời gian trả `422`).
- **D11 `POST /admin/returns/{returnId}/receipt` (`200 OK`):** Body `{ "actualAt", "note" }` → `return = RETURNED`, `order = RETURNED`, `codStatus = REFUNDED`, `listing = HIDDEN (RETURNED)` (lỗi mốc thời gian trả `422`).

---

## Nhóm 05 — Báo cáo, Khiếu nại, Hạn chế & Kiểm duyệt (`E01–E12`)

- **E01 `POST /reports` (`201 Created`):** Body `CreateReportRequest`:
  ```json
  {
    "type": "USER_REPORT",
    "reportedUserId": 20,
    "orderId": null,
    "content": "Lừa đảo",
    "evidenceUploadTokens": ["<token1>"]
  }
  ```
  - `USER RESTRICTED` chỉ được tạo `ORDER_COMPLAINT` cho đơn của mình. Trả `ReportResponse`.
- **E02 `GET /reports/mine` (`200 OK`, chỉ `USER`):** Query `type`, `status`, `page`, `size` (`1..50`).
- **E03 `GET /reports/{reportId}` (`200 OK`):** Chỉ người gửi hoặc ADMIN; người lạ trả `404 REPORT_NOT_FOUND`.
- **E04 `GET /admin/reports` (`200 OK`):** Query `type`, `status`, `reporterId`, `reportedUserId`, `orderId`, `page`, `size` (`1..100`).
- **E05 `POST /admin/reports/{reportId}/resolve` (`200 OK`):** Body `{ "resolutionAction": "IGNORE"|"RESTRICT_USER", "resolutionReason", "targetUserId" }`. Idempotent; trả `ResolveReportResponse` (`{ "report", "restrictionEffect": "NONE"|"CREATED"|"ALREADY_ACTIVE", "restrictionId" }`).
- **E06 `GET /admin/restrictions` (`200 OK`):** Query `userId`, `activeOnly`, `page`, `size` (`1..100`; lỗi phân trang trả `400 INVALID_PAGINATION`).
- **E07 `POST /admin/users/{userId}/restrictions` (`201 Created`):** Body `{ "reason" }` (≤2.000 ký tự). Hạn chế trực tiếp + thực thi FR-040 (`cancel_code = USER_RESTRICTED`).
- **E08 `POST /admin/restrictions/{restrictionId}/release` (`200 OK`):** Body `{ "releaseReason" }` (≤2.000 ký tự). Chặn `409 PENDING_USER_REPORTS_EXIST` nếu còn `USER_REPORT PENDING`.
- **E09 `GET /admin/listings` (`200 OK`):** Query `sellerId`, `status`, `adminHidden`, `includeDeleted`, `page`, `size` (`1..100`).
- **E10 `GET /admin/listings/{listingId}` (`200 OK`):** Chi tiết bài hiện hành (gồm bài ẩn/đã xóa) + toàn bộ `moderationHistory` + cờ `canHide`/`canUnhide`.
- **E11 `POST /admin/listings/{listingId}/hide` (`200 OK`):** Body `{ "reason" }` (≤2.000 ký tự). Idempotent; đặt `is_admin_hidden = true` + hiệu ứng giao dịch chỉ trên bài đó (`cancel_code = ADMIN_HIDE`).
- **E12 `POST /admin/listings/{listingId}/unhide` (`200 OK`):** Body `{ "reason" }` (≤2.000 ký tự). Idempotent; đặt `is_admin_hidden = false`, giữ nguyên `status` và `hiddenReasonType`.

---

## Nhóm 06 — Chat thời gian thực & Thông báo (`F01–F07`, `/ws/chat`)

- **F01 `GET /conversations` (`200 OK`, chỉ `USER` gồm `RESTRICTED`):** Query `limit` (`1..50`, mặc định `20`), `cursor` (opaque Base64 `(updatedAt|id)`, năm hợp lệ `1000..9999`). Trả `ConversationListResponse`: `{ "items": [ConversationItem], "hasNext": true, "nextCursor": "..." }`.
- **F02 `GET /conversations/{conversationId}/messages` (`200 OK`, thành viên `USER`):** Query `limit` (`1..100`, mặc định `30`), `beforeId` hoặc `afterId` (không truyền cả 2). Trả `MessageHistoryResponse`: `{ "items": [ChatMessageResponse], "hasMore": false, "nextBeforeId": null, "nextAfterId": null, "lastId": 10 }`. Không tự đánh dấu đã xem.
- **F03 `POST /messages` (`201 Created` / `200 OK` retry, chỉ `USER ACTIVE`):**
  - Body `SendMessageRequest`: truyền **đúng 1** trong `recipientId` hoặc `conversationId`:
    ```json
    {
      "recipientId": 12,
      "conversationId": null,
      "clientMessageId": "550e8400-e29b-41d4-a716-446655440000",
      "textContent": "Sản phẩm còn không bạn?",
      "imageUploadTokens": [],
      "listingId": 15
    }
    ```
  - Kiểm tra idempotency `(senderId, clientMessageId)` cả trước và sau khóa `min(userId) → max(userId)` (`PESSIMISTIC_READ`); khác nội dung/đích trả `409 CLIENT_MESSAGE_ID_REUSED`.
  - **Response (`SendMessageResponse`):**
    ```json
    {
      "conversationId": 1,
      "message": {
        "id": 10,
        "conversationId": 1,
        "senderId": 20,
        "clientMessageId": "550e8400-e29b-41d4-a716-446655440000",
        "textContent": "Sản phẩm còn không bạn?",
        "imageUrls": [],
        "listing": {
          "id": 15,
          "currentTitle": "Tai nghe Sony WH-1000XM5",
          "status": "AVAILABLE",
          "isAccessible": true,
          "thumbnailUrl": "https://..."
        },
        "sentAt": "2026-12-13T07:19:00Z",
        "seenAt": null,
        "status": "SENT"
      }
    }
    ```
  - *(Lưu ý hợp đồng: thẻ sản phẩm trong Chat dùng trường `isAccessible`, khác với `detailAccessible` ở PurchaseRequest/Order.)*
- **F04 `POST /conversations/{conversationId}/read` (`200 OK`, thành viên `USER`):** Body `{ "upToMessageId": 10 }`. Trả `MarkConversationReadResponse`: `{ "conversationId", "upToMessageId", "newlyMarkedCount", "remainingUnreadCount", "readAt" }`.
- **WebSocket `/ws/chat`:** Kết nối bằng header `Authorization: Bearer <accessToken>` (`ROLE_USER`, tối đa 10 kết nối đồng thời/user). Server chỉ đẩy JSON bất đồng bộ sau `afterCommit()` (thời gian ISO-8601 UTC đuôi `Z`):
  - `{"type":"message.created","conversationId":1,"messageId":10,"senderId":20,"sentAt":"2026-12-13T07:19:00Z"}`
  - `{"type":"conversation.updated","conversationId":1}`
  - `{"type":"message.seen","conversationId":1,"upToMessageId":10,"readerId":12,"seenAt":"2026-12-13T07:20:00Z"}`
  - Đóng kết nối với mã **`1008` (`POLICY_VIOLATION`)** khi: `logout` (đúng `sid`), `changePassword`/`resetPassword` (mọi kết nối của user), JWT quá hạn `exp` (quét 60s/lần hoặc khi gửi frame), hoặc vượt trần 10 kết nối/user.
- **F05 `GET /notifications` (`200 OK`):** Query `page`, `size` (`1..50`, mặc định `20`), `unreadOnly` (`true`/`false`). Sắp `createdAt DESC, id DESC`.
  - **Danh sách `NotificationType` (`notifications.type` — 24 giá trị):** `PURCHASE_REQUEST_RECEIVED`, `PURCHASE_REQUEST_UPDATED`, `ORDER_CANCEL_REQUESTED`, `ORDER_CANCELED`, `ORDER_DELIVERED`, `ORDER_COMPLETED`, `ORDER_DELIVERY_FAILED`, **`ORDER_PICKUP_FAILED`**, `PAYMENT_SUCCEEDED`, `PAYMENT_REFUND_REQUIRED`, `COD_SETTLED`, `COD_REFUNDED`, `RETURN_REQUEST_RECEIVED`, `RETURN_APPROVED`, `RETURN_HANDOVER_RECORDED`, `RETURN_REJECTED`, `RETURN_SHIPPING_COMPLETED`, `RETURN_HANDOVER_EXPIRED`, `LISTING_ADMIN_HIDDEN`, `LISTING_ADMIN_UNHIDDEN`, `ACCOUNT_RESTRICTED`, `ACCOUNT_RESTRICTION_RELEASED`, `REPORT_RECEIVED`, `REPORT_RESOLVED`.
- **F06 `PATCH /notifications/{notificationId}/read` (`200 OK`):** Idempotent, trả `{ "id", "readAt" }`; thông báo người khác trả `404 NOTIFICATION_NOT_FOUND`.
- **F07 `GET /notifications/unread-count` (`200 OK`):** Trả `{ "unreadCount": 3 }` (độc lập với Chat).

---

## Nhóm 07 — Quản lý danh mục & Thống kê / Doanh thu ADMIN (`G01–G04`)

- **G01 `GET /admin/categories` (`200 OK`):** Query `page`, `size` (`1..100`, mặc định `20`), `status` (`ALL`/`ACTIVE`/`INACTIVE`), `q` (NFC, escape `!/%/_`). Sắp `name ASC, id ASC`.
- **G02 `POST /admin/categories` (`201 Created`):** Body `{ "name" }` (1–120 ký tự sau chuẩn hóa NFC + gom khoảng trắng). Trùng → `409 CATEGORY_DUPLICATE_NAME`.
- **G03 `PATCH /admin/categories/{categoryId}` (`200 OK`):** Body chứa ít nhất 1 trong `name`, `status` (`ACTIVE`/`INACTIVE`). Body rỗng → `400 CATEGORY_PATCH_EMPTY`; trường lạ → `400 VALIDATION_ERROR`.
- **G04 `GET /admin/statistics` (`200 OK`):** Không nhận bất kỳ query param nào (truyền tham số lọc trả `400 UNSUPPORTED_STATISTICS_FILTER`). Chạy trong 1 transaction `readOnly = true`.
  - **Response `200 OK` (`AdminStatisticsResponse`):**
    ```json
    {
      "users": { "total": 120, "restricted": 8 },
      "listings": {
        "total": 130,
        "byStatus": { "AVAILABLE": 80, "IN_TRANSACTION": 10, "HIDDEN": 15, "SOLD": 25 },
        "deletedCount": 4
      },
      "orders": {
        "total": 130,
        "byGroup": { "PROCESSING": 15, "COMPLETED": 90, "CANCELED": 20, "RETURNED": 5 }
      },
      "cod": {
        "HELD": { "orderCount": 12, "amountVnd": 6700000 },
        "SETTLED": { "orderCount": 85, "amountVnd": 45200000 },
        "REFUNDED": { "orderCount": 5, "amountVnd": 1800000 }
      },
      "revenue": {
        "recognized": {
          "orderCount": 85,
          "gmvVnd": 43075000,
          "platformFeeVnd": 1850000,
          "shippingFeeVnd": 2125000,
          "sellerPayoutVnd": 41225000
        },
        "pendingSettlement": {
          "orderCount": 12,
          "gmvVnd": 6400000,
          "estimatedPlatformFeeVnd": 280000,
          "shippingFeeVnd": 300000,
          "estimatedSellerPayoutVnd": 6120000
        },
        "refunded": {
          "orderCount": 5,
          "refundedAmountVnd": 1800000
        }
      }
    }
    ```
  - **Bất biến kế toán:** `cod.SETTLED.amountVnd == revenue.recognized.platformFeeVnd + revenue.recognized.shippingFeeVnd + revenue.recognized.sellerPayoutVnd`; `cod.HELD.amountVnd == revenue.pendingSettlement.estimatedPlatformFeeVnd + revenue.pendingSettlement.shippingFeeVnd + revenue.pendingSettlement.estimatedSellerPayoutVnd`; `cod.REFUNDED.amountVnd == revenue.refunded.refundedAmountVnd`.

---

# PHẦN III — BẢNG MÃ LỖI `ErrorCode` ĐỐI CHIẾU 1:1 (169 MÃ)

Mọi mã lỗi dưới đây khớp chính xác 1:1 với enum `com.revo.backend.common.exception.ErrorCode`:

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
| 13 | `OTP_RESEND_TOO_SOON` | 429 | Vui lòng đợi ít nhất 60 giây trước khi gửi lại OTP. |
| 14 | `ACCOUNT_NOT_FOUND` | 404 | Không tìm thấy tài khoản. |
| 15 | `CONTACT_ALREADY_USED` | 409 | Email hoặc số điện thoại đã được sử dụng. |
| 16 | `OTP_DELIVERY_UNAVAILABLE` | 503 | Chưa thể gửi mã xác minh. Vui lòng thử lại. |
| 17 | `UNAUTHORIZED` | 401 | Bạn cần đăng nhập để thực hiện thao tác này. |
| 18 | `FORBIDDEN` | 403 | Bạn không có quyền thực hiện thao tác này. |
| 19 | `VALIDATION_ERROR` | 400 | Dữ liệu không hợp lệ. |
| 20 | `LISTING_LOCKED` | 409 | Bài đăng đang có giao dịch chưa hoàn tất. |
| 21 | `CATEGORY_INACTIVE` | 409 | Danh mục đã ngừng sử dụng. |
| 22 | `INVALID_FILTER` | 400 | Bộ lọc tìm kiếm không hợp lệ. |
| 23 | `INVALID_PAGINATION` | 400 | Tham số phân trang không hợp lệ. |
| 24 | `INVALID_PRICE_RANGE` | 400 | Khoảng giá không hợp lệ. |
| 25 | `INVALID_LISTING_ID` | 400 | Mã bài đăng không hợp lệ. |
| 26 | `LISTING_NOT_FOUND` | 404 | Không tìm thấy bài đăng. |
| 27 | `INVALID_IMAGE` | 400 | Hình ảnh không hợp lệ. |
| 28 | `IMAGE_TOO_LARGE` | 413 | Hình ảnh vượt quá dung lượng cho phép. |
| 29 | `MEDIA_STORAGE_UNAVAILABLE` | 503 | Không thể lưu hình ảnh. Vui lòng thử lại. |
| 30 | `ACCOUNT_RESTRICTED` | 403 | Tài khoản đang bị hạn chế thực hiện thao tác này. |
| 31 | `CATEGORY_NOT_FOUND` | 404 | Danh mục không tồn tại. |
| 32 | `INVALID_IMAGE_SET` | 422 | Danh sách hình ảnh không hợp lệ. |
| 33 | `UPLOAD_TOKEN_INVALID` | 422 | Upload token không hợp lệ hoặc đã được sử dụng. |
| 34 | `UPLOAD_TOKEN_EXPIRED` | 422 | Upload token đã hết hạn. |
| 35 | `NOT_LISTING_OWNER` | 403 | Bạn không phải chủ sở hữu bài đăng. |
| 36 | `LISTING_ADMIN_HIDDEN` | 409 | Bài đăng đang bị quản trị viên ẩn. |
| 37 | `LISTING_NOT_EDITABLE` | 409 | Trạng thái bài đăng không cho phép chỉnh sửa. |
| 38 | `SOLD_LISTING_IMMUTABLE` | 409 | Bài đăng đã bán không thể xóa hoặc chỉnh sửa. |
| 39 | `INVALID_AI_INPUT` | 400 | Dữ liệu yêu cầu gợi ý AI không hợp lệ. |
| 40 | `AI_UNAVAILABLE` | 503 | Dịch vụ AI tạm thời không khả dụng. |
| 41 | `AI_TIMEOUT` | 504 | AI phản hồi quá thời gian cho phép. |
| 42 | `LISTING_NOT_AVAILABLE` | 409 | Bài đăng hiện không nhận yêu cầu mua. |
| 43 | `CANNOT_BUY_OWN_LISTING` | 403 | Bạn không thể mua bài đăng của chính mình. |
| 44 | `PURCHASE_REQUEST_ALREADY_PENDING` | 409 | Bạn đã có yêu cầu mua đang chờ cho bài này. |
| 45 | `DELIVERY_ADDRESS_REQUIRED` | 422 | Vui lòng bổ sung địa chỉ nhận hàng hợp lệ. |
| 46 | `INVALID_DELIVERY_CONTACT` | 422 | Số điện thoại người nhận không hợp lệ. |
| 47 | `CONTACT_PHONE_REQUIRED` | 403 | Cần có số điện thoại liên hệ để giao dịch. |
| 48 | `INVALID_REQUEST_ID` | 400 | ID yêu cầu mua không hợp lệ. |
| 49 | `PURCHASE_REQUEST_NOT_FOUND` | 404 | Không tìm thấy yêu cầu mua. |
| 50 | `PURCHASE_REQUEST_NOT_PENDING` | 409 | Yêu cầu mua không còn ở trạng thái chờ xác nhận. |
| 51 | `PURCHASE_REQUEST_EXPIRED` | 409 | Yêu cầu mua đã hết thời hạn xử lý. |
| 52 | `ORDER_ALREADY_EXISTS` | 409 | Sản phẩm đã có đơn hàng đang xử lý. |
| 53 | `PARTICIPANT_NOT_ELIGIBLE` | 409 | Người mua hoặc người bán không đủ điều kiện giao dịch. |
| 54 | `INVALID_REQUEST_BODY` | 400 | Yêu cầu này không chấp nhận dữ liệu trong body. |
| 55 | `INVALID_ROLE_FILTER` | 400 | Vai trò lọc đơn hàng không hợp lệ. |
| 56 | `INVALID_ORDER_ID` | 400 | ID đơn hàng không hợp lệ. |
| 57 | `ORDER_NOT_FOUND` | 404 | Không tìm thấy đơn hàng. |
| 58 | `OTP_INVALID_OR_EXPIRED` | 422 | Mã xác minh không hợp lệ hoặc đã hết hạn. |
| 59 | `NEW_PASSWORD_SAME_AS_CURRENT` | 422 | Mật khẩu mới không được trùng với mật khẩu hiện tại. |
| 60 | `CURRENT_PASSWORD_INCORRECT` | 422 | Mật khẩu hiện tại không chính xác. |
| 61 | `LISTING_NOT_HIDEABLE` | 409 | Trạng thái bài đăng không cho phép ẩn. |
| 62 | `USER_NOT_FOUND` | 404 | Không tìm thấy người dùng. |
| 63 | `LISTING_NOT_RESTORABLE` | 409 | Bài đăng chưa đủ điều kiện khôi phục. |
| 64 | `NOT_REQUEST_BUYER` | 403 | Bạn không phải người gửi yêu cầu mua này. |
| 65 | `PURCHASE_REQUEST_ALREADY_ACCEPTED` | 409 | Yêu cầu mua đã được chấp nhận. Vui lòng sử dụng chức năng hủy đơn hàng. |
| 66 | `ORDER_NOT_CANCELLABLE` | 409 | Trạng thái đơn hàng không cho phép hủy. |
| 67 | `SELLER_CANNOT_CANCEL_IN_TRANSIT` | 403 | Người bán không thể hủy đơn đang vận chuyển. |
| 68 | `CANCELLATION_ALREADY_PENDING` | 409 | Đã có yêu cầu hủy với lý do khác đang chờ xử lý. |
| 69 | `INVALID_STATUS_FILTER` | 400 | Trạng thái lọc không hợp lệ. |
| 70 | `ORDER_NOT_READY_FOR_PICKUP` | 409 | Đơn hàng không ở trạng thái chờ tiếp nhận hợp lệ. |
| 71 | `PICKUP_ALREADY_RECORDED` | 409 | Đơn hàng đã ghi nhận thời điểm tiếp nhận khác. |
| 72 | `PICKUP_TIME_INVALID` | 422 | Thời điểm tiếp nhận không hợp lệ. |
| 73 | `PICKUP_DEADLINE_EXPIRED` | 409 | Thời điểm tiếp nhận đã quá hạn. |
| 74 | `ORDER_NOT_READY_FOR_DELIVERY` | 409 | Đơn hàng chưa đủ điều kiện xác nhận giao. |
| 75 | `DELIVERY_TIME_INVALID` | 422 | Thời điểm giao hàng không hợp lệ. |
| 76 | `DELIVERY_ALREADY_RECORDED` | 409 | Đơn hàng đã ghi nhận thời điểm giao khác. |
| 77 | `DELIVERY_HAS_PENDING_CANCELLATION` | 409 | Đơn hàng đang có yêu cầu hủy chờ chuyển hoàn. |
| 78 | `ONLY_BUYER_CAN_RETURN` | 403 | Chỉ người mua của đơn mới được yêu cầu trả hàng. |
| 79 | `RETURN_REQUEST_ALREADY_EXISTS` | 409 | Đơn hàng đã có yêu cầu trả hàng. |
| 80 | `ORDER_NOT_ELIGIBLE_FOR_RETURN` | 409 | Đơn hàng chưa đủ điều kiện trả hàng. |
| 81 | `RETURN_REQUEST_WINDOW_EXPIRED` | 422 | Đã quá thời hạn gửi yêu cầu trả hàng. |
| 82 | `INVALID_RETURN_EVIDENCE` | 422 | Hình ảnh bằng chứng trả hàng không hợp lệ. |
| 83 | `RETURN_REQUEST_NOT_FOUND` | 404 | Không tìm thấy yêu cầu trả hàng. |
| 84 | `RETURN_NOT_PENDING` | 409 | Yêu cầu trả hàng không còn ở trạng thái chờ xử lý. |
| 85 | `RETURN_NOT_AWAITING_HANDOVER` | 409 | Yêu cầu trả hàng chưa đủ điều kiện ghi nhận bàn giao. |
| 86 | `RETURN_HANDOVER_DEADLINE_EXPIRED` | 422 | Thời điểm bàn giao thực tế vượt quá hạn cho phép. |
| 87 | `RETURN_HANDOVER_TIME_INVALID` | 422 | Thời điểm bàn giao hàng trả không hợp lệ. |
| 88 | `COD_NOT_HELD` | 409 | COD không ở trạng thái đang giữ. |
| 89 | `RETURN_NOT_RETURNING` | 409 | Yêu cầu trả hàng chưa ở trạng thái đang chuyển hoàn. |
| 90 | `RETURN_RECEIPT_TIME_INVALID` | 422 | Thời điểm người bán nhận hàng trả không hợp lệ. |
| 91 | `COD_ALREADY_SETTLED` | 409 | COD đã được quyết toán, không thể hoàn trực tiếp. |
| 92 | `RETURN_LISTING_STATE_INVALID` | 409 | Trạng thái bài đăng không phù hợp để hoàn tất trả hàng. |
| 93 | `ONLY_BUYER_CAN_CONFIRM` | 403 | Chỉ người mua của đơn hàng được xác nhận hoàn thành. |
| 94 | `ORDER_NOT_DELIVERED` | 409 | Đơn hàng chưa được giao thành công hoặc không thể xác nhận. |
| 95 | `ORDER_HAS_ACTIVE_RETURN` | 409 | Đơn hàng đang có yêu cầu trả hàng chưa kết thúc. |
| 96 | `ORDER_NOT_COMPLETABLE` | 409 | Đơn hàng không đủ điều kiện hoàn thành. |
| 97 | `RETURN_SHIPPING_DELIVERY_CONFLICT` | 409 | Đơn hàng đã có dấu hiệu giao thành công hoặc thu COD, không thể hủy theo luồng chuyển hoàn. |
| 98 | `RETURN_SHIPPING_NOT_READY` | 409 | Đơn hàng chưa đủ điều kiện hoàn tất chuyển hoàn. |
| 99 | `RETURN_SHIPPING_CANCEL_BASIS_MISSING` | 409 | Không tìm thấy căn cứ hủy khi đang vận chuyển. |
| 100 | `RETURN_SHIPPING_TIME_INVALID` | 422 | Thời điểm người bán nhận lại hàng không hợp lệ. |
| 101 | `RETURN_SHIPPING_ALREADY_COMPLETED` | 409 | Đã ghi nhận chuyển hoàn với thời điểm khác. |
| 102 | `LISTING_ALREADY_ADMIN_HIDDEN` | 409 | Bài đăng đã bị ADMIN ẩn với một lý do khác. |
| 103 | `LISTING_ALREADY_DELETED` | 422 | Không thể kiểm duyệt bài đã bị xóa. |
| 104 | `MODERATION_REASON_REQUIRED` | 422 | Phải nhập lý do kiểm duyệt. |
| 105 | `MODERATION_CONCURRENT_CHANGE` | 409 | Trạng thái giao dịch vừa thay đổi. Vui lòng thử lại. |
| 106 | `CANNOT_RESTRICT_SELF` | 403 | Không thể hạn chế chính tài khoản của mình. |
| 107 | `USER_ALREADY_RESTRICTED` | 409 | Tài khoản đã bị hạn chế. |
| 108 | `INVALID_RESTRICTION_TARGET` | 422 | Tài khoản không đủ điều kiện để hạn chế. |
| 109 | `RESTRICTION_REASON_REQUIRED` | 422 | Phải nhập lý do hạn chế tài khoản. |
| 110 | `INVALID_USER_ID` | 400 | Mã người dùng không hợp lệ. |
| 111 | `INVALID_RESTRICTION_ID` | 400 | Mã hạn chế tài khoản không hợp lệ. |
| 112 | `RESTRICTION_NOT_FOUND` | 404 | Không tìm thấy lịch sử hạn chế. |
| 113 | `PENDING_USER_REPORTS_EXIST` | 409 | Tài khoản còn báo cáo vi phạm đang chờ xử lý, chưa thể gỡ hạn chế. |
| 114 | `RESTRICTION_ALREADY_RELEASED` | 409 | Hạn chế này đã được gỡ trước đó. |
| 115 | `RELEASE_REASON_REQUIRED` | 422 | Phải nhập lý do gỡ hạn chế. |
| 116 | `RESTRICTION_STATE_CONFLICT` | 409 | Trạng thái tài khoản không khớp với lịch sử hạn chế đang hiệu lực. |
| 117 | `ONLY_BUYER_CAN_PAY` | 403 | Chỉ người mua của đơn hàng mới được thanh toán. |
| 118 | `ORDER_NOT_PENDING_PAYMENT` | 409 | Đơn hàng không ở trạng thái chờ thanh toán. |
| 119 | `PAYMENT_EXPIRED` | 409 | Đơn hàng đã hết thời hạn thanh toán. |
| 120 | `ACTIVE_ORDER_EXISTS` | 409 | Bài đăng đang có đơn hàng xử lý, không thể đánh dấu đã bán. |
| 121 | `LISTING_NOT_MARKABLE_SOLD` | 409 | Trạng thái bài đăng không cho phép đánh dấu đã bán. |
| 122 | `LISTING_NOT_ADMIN_HIDDEN` | 409 | Bài đăng hiện không bị ADMIN ẩn. |
| 123 | `INVALID_CATEGORY_ID` | 400 | Mã danh mục không hợp lệ. |
| 124 | `CATEGORY_INVALID_NAME` | 400 | Tên danh mục phải từ 1 đến 120 ký tự và không được để trống. |
| 125 | `CATEGORY_INVALID_STATUS` | 400 | Trạng thái danh mục chỉ chấp nhận ACTIVE hoặc INACTIVE. |
| 126 | `CATEGORY_PATCH_EMPTY` | 400 | Vui lòng cung cấp ít nhất một trường cần cập nhật (name hoặc status). |
| 127 | `CATEGORY_DUPLICATE_NAME` | 409 | Tên danh mục đã tồn tại. |
| 128 | `INVALID_CATEGORY_STATUS_FILTER` | 400 | Bộ lọc trạng thái danh mục không hợp lệ. |
| 129 | `UNSUPPORTED_STATISTICS_FILTER` | 400 | Thống kê chỉ hỗ trợ dữ liệu toàn thời gian và không nhận tham số lọc. |
| 130 | `REPORT_TYPE_INVALID` | 400 | Loại phản ánh chỉ chấp nhận USER_REPORT hoặc ORDER_COMPLAINT. |
| 131 | `INVALID_REPORT_ID` | 400 | Mã phản ánh không hợp lệ. |
| 132 | `REPORT_NOT_FOUND` | 404 | Không tìm thấy báo cáo hoặc khiếu nại. |
| 133 | `REPORTED_USER_NOT_FOUND` | 404 | Không tìm thấy người dùng bị báo cáo. |
| 134 | `CANNOT_REPORT_SELF` | 403 | Bạn không thể tự báo cáo chính mình. |
| 135 | `REPORT_ALREADY_PENDING` | 409 | Bạn đã có phản ánh đang chờ xử lý cho đối tượng này. |
| 136 | `REPORT_EVIDENCE_REQUIRED` | 422 | Báo cáo người dùng phải có nội dung mô tả hoặc ít nhất một ảnh chứng cứ. |
| 137 | `COMPLAINT_CONTENT_REQUIRED` | 422 | Khiếu nại đơn hàng bắt buộc phải có nội dung mô tả. |
| 138 | `INVALID_REPORTED_USER` | 422 | Người bị phản ánh phải là bên còn lại của đơn hàng. |
| 139 | `EVIDENCE_LIMIT_EXCEEDED` | 422 | Chỉ được đính kèm tối đa 5 ảnh chứng cứ. |
| 140 | `REPORT_ALREADY_RESOLVED` | 409 | Phản ánh này đã được giải quyết với kết quả khác. |
| 141 | `RESOLUTION_REASON_REQUIRED` | 422 | Phải nhập lý do giải quyết phản ánh. |
| 142 | `INVALID_RESOLUTION_ACTION` | 422 | Kết quả giải quyết chỉ chấp nhận IGNORE hoặc RESTRICT_USER. |
| 143 | `TARGET_USER_REQUIRED` | 422 | Phải chỉ định người dùng bị hạn chế khi chọn RESTRICT_USER. |
| 144 | `TARGET_USER_MISMATCH` | 422 | Người dùng được chỉ định không khớp với đối tượng của phản ánh. |
| 145 | `TARGET_NOT_ORDER_PARTICIPANT` | 422 | Người bị hạn chế phải là bên còn lại của đơn hàng. |
| 146 | `INVALID_CURSOR` | 400 | Con trỏ phân trang không hợp lệ. |
| 147 | `INVALID_LIMIT` | 400 | Tham số giới hạn số lượng không hợp lệ. |
| 148 | `INVALID_CONVERSATION_ID` | 400 | Mã hội thoại không hợp lệ. |
| 149 | `INVALID_MESSAGE_ID` | 400 | Mã tin nhắn không hợp lệ. |
| 150 | `INVALID_CLIENT_MESSAGE_ID` | 400 | clientMessageId phải là chuỗi UUID hợp lệ. |
| 151 | `INVALID_TARGET` | 400 | Phải cung cấp chính xác một trong hai trường recipientId hoặc conversationId. |
| 152 | `CHAT_FORBIDDEN` | 403 | Hiện không thể gửi tin nhắn trong hội thoại này. |
| 153 | `CONVERSATION_NOT_FOUND` | 404 | Không tìm thấy hội thoại. |
| 154 | `RECIPIENT_NOT_FOUND` | 404 | Không tìm thấy người nhận. |
| 155 | `MESSAGE_NOT_IN_CONVERSATION` | 404 | Tin nhắn không thuộc hội thoại này. |
| 156 | `CLIENT_MESSAGE_ID_REUSED` | 409 | clientMessageId đã được sử dụng cho một tin nhắn khác. |
| 157 | `SELF_CHAT_NOT_ALLOWED` | 403 | Bạn không thể nhắn tin cho chính mình. |
| 158 | `MESSAGE_EMPTY` | 422 | Tin nhắn phải có nội dung văn bản, hình ảnh hoặc thẻ sản phẩm. |
| 159 | `MESSAGE_TOO_LONG` | 422 | Nội dung tin nhắn không được vượt quá 2000 ký tự. |
| 160 | `TOO_MANY_IMAGES` | 422 | Mỗi tin nhắn chỉ được đính kèm tối đa 5 ảnh. |
| 161 | `LISTING_NOT_SHAREABLE` | 422 | Bài đăng hiện không khả dụng để chia sẻ trong tin nhắn. |
| 162 | `INVALID_NOTIFICATION_ID` | 400 | Mã thông báo không hợp lệ. |
| 163 | `NOTIFICATION_NOT_FOUND` | 404 | Không tìm thấy thông báo. |
| 164 | `LOCATION_NOT_SUPPORTED` | 422 | Khu vực chưa nằm trong phạm vi phục vụ (102 phường/xã TP.HCM). |
| 165 | `METHOD_NOT_ALLOWED` | 405 | Phương thức HTTP không được hỗ trợ cho đường dẫn này. |
| 166 | `UNSUPPORTED_MEDIA_TYPE` | 415 | Định dạng nội dung yêu cầu không được hỗ trợ. |
| 167 | `RESOURCE_NOT_FOUND` | 404 | Không tìm thấy đường dẫn hoặc tài nguyên yêu cầu. |
| 168 | `DATA_CONFLICT` | 409 | Dữ liệu bị xung đột hoặc vi phạm ràng buộc hệ thống. |
| 169 | `INTERNAL_SERVER_ERROR` | 500 | Đã xảy ra lỗi hệ thống. Vui lòng thử lại sau. |

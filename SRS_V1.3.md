# ĐẶC TẢ YÊU CẦU PHẦN MỀM (SRS) — V1.3

## Ứng dụng mua bán sản phẩm cá nhân tích hợp AI (Revo)

**Phiên bản:** 1.3 (Bản hoàn chỉnh, đồng bộ 100% với Backend Spring Boot 4.1.2 / Java 25 & MySQL 8 — 17 bảng)  
**Ngày cập nhật:** 15/12/2026  
**Trạng thái:** Hoàn thiện đặc tả và triển khai Backend đầy đủ 4 trụ cột mới (Địa giới 102 phường/xã TP.HCM, Phí giao hàng & Phí sàn theo bậc giá có trần, Mã lý do hủy `cancel_code` & Chỉ số uy tín công khai A14, Doanh thu sàn Dashboard ADMIN G04), bổ sung thao tác lấy hàng thất bại `D04b pickup-failed` (`PICKUP_FAILED`) cùng toàn bộ bản vá rà soát Vòng 1–3; đã kiểm thử 42/42 unit/MockMvc/integration test PASS trên MySQL 8.  
**Phạm vi:** Ứng dụng Android mua bán hàng hóa vật lý giữa các cá nhân (C2C) thí điểm tại **102 phường/xã khu vực đô thị trung tâm TP.HCM** (theo Nghị quyết 1685/NQ-UBTVQH15: 78 Phường nội thành `INNER` và 24 Xã ngoại thành `OUTER`); giao vận mô phỏng do ADMIN thao tác có tính **phí giao hàng cố định theo tuyến** (`15.000 / 25.000 / 35.000 VND`) và **phí sàn theo bậc giá có trần** (`10% / 5% / 3%`, trần `150.000 VND`); hỗ trợ **COD mô phỏng** và **thanh toán trực tuyến VNPay Sandbox**; AI hỗ trợ người bán gợi ý tiêu đề và danh mục.

---

## Lịch sử thay đổi (Changelog)

| Phiên bản | Ngày | Tóm tắt thay đổi |
|---|---|---|
| **V1.2** | 10/12/2026 | Đồng bộ đặc tả với Backend Spring Boot 4 (16 bảng MySQL), tích hợp VNPay Sandbox (`REFUND_REQUIRED`), Cloudflare R2, DeepSeek AI, WebSocket thuần `/ws/chat`, bỏ A12–A13 và `order_exceptions`. |
| **V1.3** | 13/12/2026 | - **Phạm vi địa lý TP.HCM (102 phường/xã):** Bổ sung bảng `service_wards` (78 Phường `INNER`, 24 Xã `OUTER`), API công khai L01–L02 và xác thực địa giới bắt buộc trên A11, B07, B08, C01.<br>- **Phí giao hàng cố định theo tuyến:** Loại bỏ giả định "phí vận chuyển bằng 0 VND"; áp dụng biểu phí cấu hình động `15.000 / 25.000 / 35.000 VND`, snapshot `shipping_fee` tại `purchase_requests` và `orders`, tổng thu `cod_amount = transaction_price + shipping_fee` (bao gồm VNPay Sandbox).<br>- **Phí sàn theo bậc giá có trần:** Áp dụng 3 bậc `< 100.000: 10%`, `100.000–1.000.000: 5%`, `> 1.000.000: 3%`, làm tròn `HALF_UP`, trần `150.000 VND`, snapshot `platform_fee_rate`, `platform_fee_amount`, `seller_payout_amount` trên `orders` với bất biến `codAmount = sellerPayoutAmount + platformFeeAmount + shippingFee`.<br>- **Mã lý do hủy & Chỉ số uy tín (A14):** Bổ sung `orders.cancel_code` (ban đầu 8 giá trị, cập nhật lên **9 giá trị** kèm `PICKUP_FAILED`) và khối `reputation` (`fulfillmentRate`, `receiveRate`) trên `GET /users/{userId}/public-profile`.<br>- **Doanh thu sàn Dashboard ADMIN (G04):** Bổ sung khối `revenue` (`recognized`, `pendingSettlement`, `refunded`) trên `GET /admin/statistics`.<br>- **Đồng bộ kết quả rà soát Vòng 1–3:** Hủy đơn `ONLINE` đã thanh toán chuyển `cod_status = REFUNDED` + ghi sự kiện `COD_REFUNDED` + thông báo hoàn tiền; chuẩn hóa tên ràng buộc `uq_request_pending_buyer`; B08 cho phép giữ danh mục `INACTIVE` hoặc phường cũ nếu không thay đổi; thông báo thời lượng động qua `OrderTimeoutConfig.formatDuration()`; ngắt WebSocket mã `1008` (`POLICY_VIOLATION`) khi logout/đổi mật khẩu/đặt lại mật khẩu/hết hạn JWT; đồng bộ `detailAccessible` theo B03 (gồm quyền xem cho ADMIN ACTIVE); nâng mô hình dữ liệu lên **17 bảng MySQL 8**. |
| **V1.3.1** | 15/12/2026 | - **Bổ sung thao tác ADMIN lấy hàng thất bại (`D04b` — `POST /api/v1/admin/orders/{orderId}/pickup-failed`):** Nâng `orders.cancel_code` (`chk_orders_cancel_code`) từ 8 lên **9 giá trị** (bổ sung `PICKUP_FAILED`); chốt hủy trực tiếp đơn `PENDING_PICKUP` (`NO_COLLECTION` với COD, tự động hoàn `REFUNDED` + ghi `COD_REFUNDED` + thông báo hoàn tiền với đơn `ONLINE` đã `HELD`), giải phóng bài về `AVAILABLE`, ghi sự kiện `PICKUP_FAILED` + `ORDER_CANCELED`, gửi thông báo `ORDER_PICKUP_FAILED` cho hai bên, và cộng `PICKUP_FAILED` vào `sellerFaultCanceledCount` trong chỉ số uy tín công khai `A14`. |

---

# 1. Giới thiệu

## 1.1. Mục tiêu
Xây dựng ứng dụng Android hỗ trợ người dùng đăng bán và mua hàng hóa cá nhân mới hoặc đã qua sử dụng trong phạm vi TP.HCM; trao đổi trực tiếp qua Chat thời gian thực; ước tính phí giao hàng theo địa giới; gửi yêu cầu mua với mức giá đề xuất; lựa chọn thanh toán COD mô phỏng hoặc VNPay Sandbox; theo dõi đơn hàng, phí giao hàng, phí sàn, doanh thu thực nhận, yêu cầu trả hàng, khiếu nại, chỉ số uy tín công khai và quản trị nghiệp vụ. AI hỗ trợ gợi ý tiêu đề và danh mục bài đăng, không thay người bán ra quyết định.

## 1.2. Phạm vi V1.3
- **Phạm vi địa lý thí điểm:** Phục vụ trong **102 đơn vị hành chính cấp xã thuộc khu vực đô thị trung tâm TP.HCM** theo Nghị quyết 1685/NQ-UBTVQH15, gồm **78 Phường** (phân vùng nội thành `INNER`) và **24 Xã** (phân vùng ngoại thành `OUTER`), tên tỉnh/thành chuẩn `"Thành phố Hồ Chí Minh"`.
- **Tài khoản & vai trò:** USER có thể vừa mua vừa bán; ADMIN có tài khoản và quyền quản trị riêng; khách chưa đăng nhập chỉ xem nội dung công khai (danh mục, địa giới/phí giao hàng, tìm kiếm/chi tiết bài công khai, hồ sơ & uy tín người dùng công khai).
- **Hai cách giao dịch:** (1) tự thỏa thuận qua Chat và giao dịch hoàn toàn ngoài ứng dụng; (2) giao dịch qua yêu cầu mua được người bán chấp thuận, tạo đơn và theo dõi giao vận do ADMIN thao tác.
- **Thanh toán & biểu phí:** Hỗ trợ 2 phương thức thanh toán: **COD mô phỏng** và **thanh toán trực tuyến qua cổng VNPay Sandbox**. Không tích hợp đơn vị vận chuyển thật; **phí giao hàng** được hệ thống tính tự động theo tuyến phường/xã (`15.000 / 25.000 / 35.000 VND`, cấu hình động); **phí sàn** tính theo bậc giá giao dịch có trần `150.000 VND`; **phí chuyển hoàn hàng khi hủy/trả = 0 VND**.
- Không giỏ hàng, không tồn kho nhiều đơn vị trên cùng bài, không người giao hàng thật, không đa cấp ADMIN, không hệ thống bồi thường/trọng tài.
- **Ngoài phạm vi V1.3:** Xóa tài khoản (FR-010), lưu bản nháp bài đăng (FR-016), kháng nghị hạn chế tài khoản (FR-058/FR-059), ngoại lệ đơn hàng độc lập (`order_exceptions` — thay bằng thao tác `delivery-failed` của ADMIN), OTP đổi email/SĐT (`A12–A13` — cập nhật SĐT trực tiếp qua hồ sơ), rút tiền thật qua ngân hàng, lọc thống kê theo khoảng thời gian, chế độ offline đầy đủ, thông báo đẩy (push notification) khi ứng dụng đóng.

## 1.3. Thuật ngữ

| Thuật ngữ | Ý nghĩa |
|---|---|
| USER | Người dùng đã có tài khoản; có thể vừa là người bán vừa là người mua |
| ADMIN | Người quản trị xử lý danh mục, kiểm duyệt, hạn chế, báo cáo/khiếu nại, giao nhận mô phỏng, duyệt trả hàng và xem thống kê/doanh thu |
| Địa giới phục vụ (`service_wards`) | Danh mục 102 phường/xã TP.HCM đang áp dụng, phân loại `unit_type` (`PHUONG`/`XA`) và `zone` (`INNER`/`OUTER`) |
| Phí giao hàng (`shipping_fee`) | Khoản phí vận chuyển cố định theo tuyến phường/xã (`15.000 / 25.000 / 35.000 VND`), cộng vào số tiền người mua thanh toán (`cod_amount`) |
| Phí sàn (`platform_fee_amount`) | Phí dịch vụ nền tảng tính trên giá sản phẩm `transaction_price` theo bậc giá (`10% / 5% / 3%`), có trần tối đa `150.000 VND`, khấu trừ từ phần tiền quyết toán cho người bán |
| Tiền thực nhận người bán (`seller_payout_amount`) | Số tiền người bán thực nhận khi quyết toán COD: `transaction_price - platform_fee_amount` |
| Tổng tiền đơn hàng (`cod_amount` / `totalAmount`) | Tổng số tiền người mua phải thanh toán (COD hoặc VNPay): `transaction_price + shipping_fee` |
| Yêu cầu mua | Đề nghị mua một bài đăng theo giá người mua nhập và phương thức thanh toán (`COD`/`ONLINE`), có snapshot `shipping_fee`, đang chờ người bán quyết định |
| Đơn hàng | Giao dịch chính thức chỉ phát sinh khi người bán chấp nhận yêu cầu mua; snapshot cố định giá, phí giao hàng, phí sàn, tiền thực nhận và địa chỉ giao hàng |
| COD mô phỏng | Số tiền giả định thu khi giao thành công (hoặc tiền thanh toán VNPay được tạm giữ `HELD`), được hệ thống quyết toán (`SETTLED`) hoặc hoàn (`REFUNDED`) theo nghiệp vụ |
| VNPay Sandbox | Cổng thanh toán trực tuyến môi trường kiểm thử cho đơn hàng `ONLINE`, thu đủ `cod_amount`, cửa sổ thanh toán 15 phút |
| `REFUND_REQUIRED` | Trạng thái giao dịch VNPay ghi nhận đã trừ tiền thành công (`00/00`) nhưng đơn hàng không còn ở `PENDING_PAYMENT`, cần ADMIN đối soát hoàn tiền |
| `cancel_code` | Mã phân loại nguyên nhân hủy đơn (9 giá trị) dùng cho đối soát vận hành và tính chỉ số uy tín công khai |
| Chỉ số uy tín (`reputation`) | Thống kê minh bạch trên hồ sơ công khai A14 gồm tỷ lệ giao thành công phía người bán (`fulfillmentRate`) và tỷ lệ nhận hàng phía người mua (`receiveRate`) |
| Trả hàng | Quy trình sau khi người mua đã nhận hàng và yêu cầu trả lại trong thời hạn quy định (mặc định 48 giờ) |
| Chuyển hoàn | Quy trình trả hàng từ vận chuyển về người bán khi hủy đơn đang vận chuyển (`IN_TRANSIT`) hoặc khi yêu cầu trả hàng được phê duyệt |
| Ẩn bài | Không hiển thị công khai, phân biệt rõ nguyên nhân: người bán tự ẩn (`SELLER`), sau trả hàng (`RETURNED`), hoặc ADMIN ẩn vi phạm (`is_admin_hidden`) |

---

# 2. Tổng quan hệ thống & Kiến trúc triển khai

## 2.1. Tác nhân

| Tác nhân | Quyền chính |
|---|---|
| Khách | Xem danh mục, tra cứu 102 phường/xã (L01), ước tính phí giao hàng (L02), tìm kiếm/xem bài công khai, xem hồ sơ & chỉ số uy tín công khai (A14) |
| USER | Đăng ký (Email OTP), đăng nhập, quản lý hồ sơ, đăng bán, mua (COD/VNPay), Chat thời gian thực, trả hàng, khiếu nại và báo cáo theo điều kiện |
| ADMIN | Quản trị danh mục, kiểm duyệt bài đăng, hạn chế/gỡ hạn chế USER, xử lý báo cáo/khiếu nại, cập nhật giao vận (`pickup`/`deliver`/`delivery-failed`/chuyển hoàn), duyệt trả hàng, xem thống kê & doanh thu sàn |
| Hệ thống tự động | 6 Cron job chạy trên `spring.task.scheduling.pool.size=6` (chu kỳ `60.000 ms`, keyset cursor tránh poison-pill) xử lý: hết hạn thanh toán (15 phút), hết hạn yêu cầu mua, hết hạn bàn giao lấy hàng, hết hạn bàn giao trả hàng, tự hoàn thành đơn, tự quyết toán COD (72 giờ); và job định kỳ dọn phiên WebSocket quá hạn JWT |
| Dịch vụ ngoài | Cloudflare R2 (lưu trữ ảnh & Presigned URL ngắn hạn 15 phút), VNPay Sandbox (thanh toán online theo `cod_amount`), DeepSeek AI (`deepseek-flash` gợi ý đăng bài), Mailpit (SMTP gửi OTP) |

## 2.2. Kiến trúc công nghệ đã triển khai
- **Client:** Flutter (Android 10 / API 29 trở lên).
- **Backend:** Java 25 + Spring Boot 4.1.2 + Hibernate 7 + Spring Data JPA + Spring Security (JWT + kiểm tra phiên `sid` chủ động) + Jackson 3 (`tools.jackson.*`).
- **Database:** MySQL 8 (**17 bảng**, `utf8mb4_0900_as_ci`, `spring.jpa.hibernate.ddl-auto=none`, `spring.jpa.open-in-view=false`, `hibernate.default_batch_fetch_size=20`, toàn bộ múi giờ đồng bộ **UTC `+00:00`** ở JVM `@PostConstruct`, JDBC `connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true`, Hibernate `jdbc.time_zone=UTC`, Jackson `spring.jackson.time-zone=UTC` và MySQL).
- **Realtime:** WebSocket thuần `/ws/chat` (server-push bất đồng bộ qua `ConcurrentWebSocketSessionDecorator` và `ThreadPoolExecutor` sau khi DB transaction `afterCommit()`, không dùng STOMP).

## 2.3. Tham số cấu hình nghiệp vụ (`application.properties`)

| Nhóm | Property | Mặc định | Ràng buộc fail-fast khi khởi động |
|---|---|---:|---|
| Thời hạn (`OrderTimeoutConfig`) | `app.timeout.purchase-request-minutes` | `2880` (48h) | `> 0` |
| | `app.timeout.pickup-deadline-minutes` | `2880` (48h) | `> 0` |
| | `app.timeout.return-window-minutes` | `2880` (48h) | `> 0` |
| | `app.timeout.return-handover-minutes` | `2880` (48h) | `> 0` |
| | `app.timeout.auto-complete-minutes` | `2880` (48h) | `> 0` |
| | `app.timeout.cod-settle-minutes` | `4320` (72h) | `> 0` |
| | `app.timeout.payment-minutes` | `15` (15p) | `> 0` |
| Phí giao hàng (`ShippingPricingConfig`) | `app.pricing.shipping.same-ward-vnd` | `15000` | `> 0` |
| | `app.pricing.shipping.inner-vnd` | `25000` | `> 0` |
| | `app.pricing.shipping.outer-vnd` | `35000` | `> 0` |
| Phí sàn (`PlatformFeeConfig`) | `app.pricing.platform-fee.low-threshold-vnd` | `100000` | `> 0` |
| | `app.pricing.platform-fee.high-threshold-vnd` | `1000000` | `> low-threshold-vnd` |
| | `app.pricing.platform-fee.low-rate-percent` | `10.00` | `(0, 100]`, tối đa 2 chữ số thập phân |
| | `app.pricing.platform-fee.mid-rate-percent` | `5.00` | `(0, 100]`, tối đa 2 chữ số thập phân |
| | `app.pricing.platform-fee.high-rate-percent` | `3.00` | `(0, 100]`, tối đa 2 chữ số thập phân |
| | `app.pricing.platform-fee.max-fee-vnd` | `150000` | `> 0` |
| Cron & Bảo mật | `app.jobs.fixed-delay-ms` / `spring.task.scheduling.pool.size` | `60000` / `6` | — |
| | `app.cors.allowed-origin-patterns` / `app.ws.allowed-origin-patterns` | `*` / `*` | Cấu hình được qua `.env` |
| | `app.swagger.enabled` | `true` | Tắt được ở môi trường production |

---

# 3. Yêu cầu chức năng (FR)

## 3.1. Quản lý tài khoản, phân quyền & Chỉ số uy tín công khai (FR-001–FR-009, A14)
- **Đăng ký & Kích hoạt:** Đăng ký bằng **Email** (kiểm tra định dạng chặt bằng regex + `InternetAddress`) và mật khẩu (tối thiểu 8 ký tự, tối đa 72 byte UTF-8 cho BCrypt). Tài khoản ở trạng thái `PENDING_VERIFICATION` cho đến khi xác minh thành công OTP 6 chữ số gửi qua email. OTP có hiệu lực 5 phút, tối đa 5 lần nhập sai, giãn cách gửi lại tối thiểu 60 giây. Mã OTP chỉ lưu dạng băm (`code_hash`) trong `otp_codes`. Endpoint gửi lại OTP (`A03`) ẩn sự tồn tại của tài khoản `ADMIN` bằng `404 ACCOUNT_NOT_FOUND`.
- **Đăng nhập & Khóa tạm thời:** Đăng nhập bằng email/SĐT và mật khẩu. Sai mật khẩu 5 lần trong 15 phút dẫn đến khóa đăng nhập tạm thời 15 phút (`429 LOGIN_TEMPORARILY_LOCKED`, tách biệt với trạng thái `RESTRICTED`). Đổi mật khẩu (`A09`) hoặc đặt lại mật khẩu (`A08`) sẽ xóa trạng thái khóa đăng nhập tạm thời (`clearLoginFailures()`).
- **Quản lý phiên (`refresh_tokens`) & Ngắt WebSocket:** Access Token là JWT chứa `sub` (`userId`) và `sid` (`refresh_tokens.id`). Refresh Token lưu dạng băm (`token_hash`), xoay vòng khi gia hạn. Backend kiểm tra `emailVerified`, trạng thái tài khoản (`ADMIN` phải `ACTIVE`) và phiên `sid` chưa bị thu hồi trên mỗi request bảo vệ. Khi `logout` (`A06`), hệ thống đóng các kết nối WebSocket `/ws/chat` thuộc đúng `sid` bằng mã đóng `1008` (`CloseStatus.POLICY_VIOLATION`) sau `afterCommit()`; khi `changePassword` (`A09`) hoặc `resetPassword` (`A08`), hệ thống thu hồi toàn bộ phiên và đóng toàn bộ kết nối WebSocket của tài khoản đó bằng mã `1008`.
- **Hồ sơ cá nhân (`A10`, `A11`):** Cập nhật một phần `fullName`, `phone` (bắt xung đột `uq_users_phone` → `409 CONTACT_ALREADY_USED`), `avatarUrl`, `addressLine`, `province`, `ward` trực tiếp qua `PATCH /users/me` (không yêu cầu OTP xác minh SĐT).
  - **Quy tắc địa giới trên `A11`:** Chỉ kích hoạt kiểm tra địa giới khi JSON patch có chứa trường `province` hoặc `ward`. Ghép với giá trị hiện tại của user để lấy cặp hiệu lực `(effectiveProvince, effectiveWard)`:
    - Cả hai đều `null`: hợp lệ (cho phép xóa địa chỉ đã lưu).
    - Chỉ 1 trong 2 khác `null`: trả `400 VALIDATION_ERROR`.
    - Cả hai đều khác `null`: xác thực qua `LocationService.requireActiveWard(...)` (không thuộc 102 phường/xã TP.HCM đang active → `422 LOCATION_NOT_SUPPORTED`) và lưu đúng tên chuẩn hóa trong `service_wards`.
- **Hồ sơ công khai & Chỉ số uy tín (`A14` — `GET /api/v1/users/{userId}/public-profile`):**
  - Chỉ công khai hồ sơ `role = USER` đã kích hoạt (`status != PENDING_VERIFICATION`); không lộ email, SĐT, địa chỉ riêng tư.
  - Trả `id`, `fullName`, `avatarUrl`, `joinedAt` cùng khối `reputation` tổng hợp bằng **đúng 1 truy vấn SQL** (tận dụng covering index `idx_orders_seller_status` và `idx_orders_buyer_status`, không nạp danh sách `Order` vào bộ nhớ):
    - `totalCompletedOrders` = `seller.completedSalesCount + buyer.completedPurchasesCount`.
    - **Vai trò Người bán (`seller`):**
      - `completedSalesCount`: số đơn `seller_id = :userId AND status = 'COMPLETED'`.
      - `returnedSalesCount`: số đơn `seller_id = :userId AND status = 'RETURNED'`.
      - `sellerFaultCanceledCount`: số đơn `seller_id = :userId AND status = 'CANCELED' AND cancel_code IN ('SELLER_CANCEL_BEFORE_PICKUP', 'PICKUP_EXPIRED', 'PICKUP_FAILED')`.
      - `fulfillmentRate` (`BigDecimal` nullable, scale 1, `RoundingMode.HALF_UP`): nếu mẫu số `completedSalesCount + returnedSalesCount + sellerFaultCanceledCount == 0` trả `null`; ngược lại tính `(completedSalesCount * 100) / denominator`.
    - **Vai trò Người mua (`buyer`):**
      - `completedPurchasesCount`: số đơn `buyer_id = :userId AND status = 'COMPLETED'`.
      - `deliveryFailedCount`: số đơn `buyer_id = :userId AND status = 'CANCELED' AND cancel_code = 'DELIVERY_FAILED'`.
      - `buyerFaultCanceledCount`: số đơn `buyer_id = :userId AND status = 'CANCELED' AND cancel_code IN ('DELIVERY_FAILED', 'BUYER_CANCEL_IN_TRANSIT', 'PAYMENT_EXPIRED')`.
      - `receiveRate` (`BigDecimal` nullable, scale 1, `RoundingMode.HALF_UP`): nếu mẫu số `completedPurchasesCount + buyerFaultCanceledCount == 0` trả `null`; ngược lại tính `(completedPurchasesCount * 100) / denominator`.
    - **Nguyên tắc không phạt hủy khách quan / lỗi phía đối tác:**
      - Người bán **không** bị trừ `fulfillmentRate` khi người mua hủy (`BUYER_CANCEL_BEFORE_PICKUP`, `BUYER_CANCEL_IN_TRANSIT`), quá hạn thanh toán (`PAYMENT_EXPIRED`), giao thất bại do người mua (`DELIVERY_FAILED`), hay hủy do xử lý kiểm duyệt/hạn chế (`ADMIN_HIDE`, `USER_RESTRICTED`).
      - Người mua **không** bị trừ `receiveRate` khi người mua tự hủy sớm trước lúc bàn giao (`BUYER_CANCEL_BEFORE_PICKUP`), khi người bán hủy/quá hạn bàn giao/lấy hàng thất bại (`SELLER_CANCEL_BEFORE_PICKUP`, `PICKUP_EXPIRED`, `PICKUP_FAILED`), khi trả hàng hợp lệ (`RETURNED`), hay khi hủy do `ADMIN_HIDE`/`USER_RESTRICTED`.
      - Tài khoản mới chưa phát sinh đơn kết thúc có mẫu số = `0` → `fulfillmentRate = null`, `receiveRate = null` (client hiển thị "Chưa có dữ liệu" thay vì 0% hay 100%).
- **Tài khoản `RESTRICTED`:** Vẫn đăng nhập, xem lịch sử, đọc Chat (`F01–F02`), đánh dấu xem Chat (`F04`), đọc/đánh dấu Thông báo (`F05–F07`), upload ảnh `REPORT_EVIDENCE` và gửi khiếu nại đơn (`ORDER_COMPLAINT`). Bị chặn đăng bán, sửa/xóa bài, mua mới, nhắn tin Chat mới (`F03`), upload `LISTING_IMAGE`/`RETURN_EVIDENCE`/`CHAT_MESSAGE`, và tố cáo USER mới (`USER_REPORT`).
- **FR-010 (Xóa tài khoản):** Ngoài phạm vi V1.3.

## 3.2. Danh mục Địa giới TP.HCM (102 phường/xã) & Tính phí giao hàng (`L01–L02`)
- **Danh mục địa giới (`service_wards`):**
  - Lưu chính xác 102 đơn vị hành chính cấp xã thuộc TP.HCM (`province = 'Thành phố Hồ Chí Minh'`), gồm **78 Phường** (`unit_type = 'PHUONG'`, `zone = 'INNER'`) và **24 Xã** (`unit_type = 'XA'`, `zone = 'OUTER'`).
  - Mọi dữ liệu đầu vào `(province, ward)` được chuẩn hóa Unicode NFC, cắt khoảng trắng đầu/cuối và gom nhiều khoảng trắng liên tiếp thành 1 dấu cách trước khi đối chiếu theo collation `utf8mb4_0900_as_ci` (không phân biệt hoa/thường, phân biệt dấu tiếng Việt).
  - Hỗ trợ 2 chế độ tra cứu ở tầng Service:
    - `requireActiveWard(province, ward)`: bắt buộc khớp bản ghi `is_active = 1` (dùng cho mọi luồng ghi mới A11, B07, B08 khi đổi địa giới, C01 và đích đến trong L02); không khớp → `422 LOCATION_NOT_SUPPORTED`.
    - `resolveWardForShipping(province, ward)`: tra cứu bất kể `is_active` để bài đăng cũ vẫn tính được phí giao hàng ngay cả khi một phường/xã bị tắt phục vụ sau này; không khớp → `422 LOCATION_NOT_SUPPORTED`.
- **Tra cứu phường/xã công khai (`L01` — `GET /api/v1/locations/wards`):**
  - Công khai (`permitAll`), trả danh sách các bản ghi `is_active = 1`, hỗ trợ lọc tùy chọn `zone` (`INNER`/`OUTER`, sai trả `400 INVALID_FILTER`) và từ khóa `q` (chuẩn hóa NFC, escape `!/%/_`, tối đa 100 ký tự), sắp xếp `name ASC, id ASC`.
- **Biểu phí giao hàng (`ShippingFeeService`) & Báo giá (`L02` — `GET /api/v1/locations/shipping-fee`):**
  - Quy tắc tính phí cố định giữa 2 đơn vị địa giới `(from, to)`:
    - Cùng phường/xã (`from.id == to.id`): **`15.000 VND`** (`app.pricing.shipping.same-ward-vnd`).
    - Khác phường nhưng cả 2 đều `INNER`: **`25.000 VND`** (`app.pricing.shipping.inner-vnd`).
    - Còn lại (khác phường/xã và có ít nhất 1 đầu `OUTER`): **`35.000 VND`** (`app.pricing.shipping.outer-vnd`).
  - `L02` công khai (`permitAll`), hỗ trợ **đúng 1 trong 2 chế độ** (thiếu hoặc truyền lẫn lộn tham số giữa 2 chế độ → `400 INVALID_FILTER`):
    - **Chế độ (a) theo bài đăng (`listingId` + `deliveryWard`):** Kiểm tra quyền xem bài tương tự `B03` (bài bị ẩn/xóa/không đủ quyền truy cập trả `404 LISTING_NOT_FOUND`), lấy `(listing.province, listing.ward)` qua `resolveWardForShipping` làm `fromWard` và `deliveryWard` (thuộc TP.HCM, `is_active = 1`) làm `toWard`.
    - **Chế độ (b) theo cặp phường/xã (`fromWard` + `toWard`):** Cả 2 đều thuộc `"Thành phố Hồ Chí Minh"` và đang `is_active = 1`.
  - **Thời điểm snapshot phí giao hàng:** Phí giao hàng được tính và lưu cố định (`purchase_requests.shipping_fee`) ngay tại thời điểm người mua tạo yêu cầu mua (`C01`), sau đó sao chép nguyên vẹn sang `orders.shipping_fee` khi người bán chấp nhận (`C05`), bảo đảm không đổi nếu bảng giá cấu hình thay đổi sau này.

## 3.3. Sản phẩm, bài đăng, ảnh và danh mục (FR-011–FR-022, FR-060, FR-062)
- **Đăng bán (`B07`) & Dữ liệu bắt buộc:** Một bài tương ứng 1 đơn vị giao dịch. Bắt buộc: tiêu đề ≤100 ký tự, mô tả ≤2.000 ký tự, 1–8 ảnh (≤3 MB/ảnh, kiểm tra magic bytes JPEG/PNG/WebP, ảnh hỏng trả `400 INVALID_IMAGE`), danh mục `ACTIVE`, giá niêm yết số nguyên VND dương (`1 .. 100.000.000.000 VND`), tình trạng (`NEW`/`USED`), và `(province, ward)` phải hợp lệ qua `LocationService.requireActiveWard(...)` (lưu đúng tên chuẩn).
- **Lưu trữ ảnh (Cloudflare R2):** Upload từng ảnh lên `staging/` qua `POST /media/images?purpose=...` (`B06`), nhận vé `uploadToken` ký HMAC-SHA256 ràng buộc chủ sở hữu/mục đích và `previewUrl` ký ngắn hạn 15 phút. Khi lưu nghiệp vụ thành công, backend copy từ `staging/` sang thư mục chính thức (chống race condition: chỉ đăng ký xóa rollback sau khi `copyObject` thành công và kiểm tra object đích chưa tồn tại). Khi sửa bài gỡ ảnh cũ (`B08`), dọn best-effort object `listings/` không còn tham chiếu sau `afterCommit()`.
- **Trạng thái & Hiển thị bài đăng:**
  - `status`: `AVAILABLE`, `IN_TRANSACTION`, `HIDDEN`, `SOLD`.
  - `hidden_reason_type`: chỉ nhận `SELLER`, `RETURNED`, `NULL`.
  - `is_admin_hidden` và `is_deleted`: hai cờ độc lập với `status`.
  - Hiển thị công khai (`B02`) khi: `status = AVAILABLE`, `hidden_reason_type IS NULL`, `is_admin_hidden = false`, `is_deleted = false` và chủ bài `ACTIVE`; sắp `created_at DESC, id DESC`; `size` linh hoạt `1..50` (mặc định `20`).
  - Bài `SOLD` không xuất hiện ở tìm kiếm (`B02`), chỉ xuất hiện trên hồ sơ người bán (`B05`) nếu chưa bị ADMIN ẩn/xóa.
  - **Quyền xem chi tiết (`B03` & `detailAccessible`):**
    - Bài `is_deleted = true`: trả `404 LISTING_NOT_FOUND` trên `B03` (ADMIN xem bài đã xóa qua `E10`).
    - Chủ bài và **ADMIN ACTIVE** xem được bài chưa xóa (kể cả khi `is_admin_hidden = true` hoặc `HIDDEN`); các trường quyền quản lý chủ bài gắn `@JsonInclude(NON_NULL)` chỉ xuất hiện khi người xem là chủ bài.
    - Người mua có đơn xem được (`PENDING_PAYMENT`/`PENDING_PICKUP`/`IN_TRANSIT`/`DELIVERED`/`COMPLETED`) trên bài `IN_TRANSACTION` hoặc `SOLD` (và `!is_admin_hidden`) vẫn xem được chi tiết kể cả khi người bán bị `RESTRICTED`. Quy tắc `detailAccessible` được đồng bộ nhất quán trên `B03`, `C02`, `C04`, `C08`, `C09`, `F02`, `F03`.
- **Chỉnh sửa (`B08`), ẩn (`B10`), khôi phục (`B11`), xóa logic (`B09`) & đánh dấu đã bán (`B12`):**
  - Trước khi kiểm tra điều kiện khóa giao dịch ở `B08–B11`, backend chủ động chốt hết hạn các yêu cầu `PENDING` đã quá `expires_at` (`expirePendingForListing`) để yêu cầu quá hạn chưa kịp sweep không khóa nhầm thao tác.
  - Chỉ được sửa/ẩn/xóa bài `AVAILABLE` hoặc `HIDDEN (SELLER/RETURNED)` khi không còn yêu cầu mua `PENDING` còn hạn hoặc đơn đang xử lý. Bài `SOLD` bị khóa với USER. Cờ `canEdit` trên `B03`/`B04` yêu cầu đủ `emailVerified` và đã có SĐT liên hệ.
  - **Giữ nguyên danh mục `INACTIVE` & địa giới cũ trên `B08`:**
    - Nếu không thay đổi `categoryId`, bài thuộc danh mục `INACTIVE` vẫn được sửa các trường khác; nếu đổi sang `categoryId` khác thì danh mục mới bắt buộc `ACTIVE`.
    - Nếu patch không chứa `province`/`ward` hoặc cặp hiệu lực `(effectiveProvince, effectiveWard)` trùng với cặp hiện tại của bài thì không bị chặn (kể cả khi phường/xã cũ bị tắt về sau); nếu đổi sang địa giới khác thì bắt buộc qua `requireActiveWard(...)` và lưu tên chuẩn.
  - Xóa bài (`B09`) là xóa logic (`is_deleted = true`); chủ bài vẫn xóa được bài dù chưa cập nhật SĐT (`canDelete` tách khỏi `canEdit`). Kiểm tra `isDeleted()` trả `404` trước `403 NOT_LISTING_OWNER`.
  - **Đánh dấu đã bán ngoài ứng dụng (`B12`):** Idempotent; chỉ thực hiện khi không có đơn đang xử lý; chốt các yêu cầu `PENDING` quá hạn rồi chuyển phần còn lại sang `ENDED` và gửi thông báo trong cùng transaction.
- **FR-062 (ADMIN quản lý danh mục `G01–G03`):** Danh mục phẳng; xem cả `ACTIVE`/`INACTIVE` (`q` chuẩn hóa Unicode NFC, escape `!/%/_`), thêm mới (mặc định `ACTIVE`), đổi tên (Unicode NFC + gom khoảng trắng, không trùng), đổi trạng thái; không xóa danh mục.

## 3.4. Yêu cầu mua, Phí giao hàng & Phí sàn (FR-023–FR-027, FR-039)
- **Tạo yêu cầu mua (`C01` — `READ_COMMITTED`):**
  - Khóa chia sẻ `User[S]` theo thứ tự `min(buyerId, sellerId) → max(buyerId, sellerId)` **trước** khi khóa `ProductListing[X]` để đồng bộ tuyệt đối với FR-040 (`AdminRestrictionService`) mà không tạo deadlock.
  - Kiểm tra người mua `ACTIVE`, đã có SĐT và có địa chỉ đã lưu; kiểm tra 5 trường giao nhận hợp lệ; xác thực `(deliveryProvince, deliveryWard)` qua `LocationService.requireActiveWard(...)` (lưu tên chuẩn).
  - Sau khi khóa `listing` và xác minh bài `AVAILABLE`, tra cứu `fromWard = locationService.resolveWardForShipping(listing.province, listing.ward)` và tính `shippingFee = shippingFeeService.calculateFee(fromWard, toWard)`.
  - Chặn tràn số nguyên trước khi lưu: `Math.addExact(offeredPrice, shippingFee)` và `Math.multiplyExact(totalAmount, 100L)` (nếu tràn → `400 VALIDATION_ERROR`).
  - Chốt các yêu cầu quá hạn trước khi kiểm tra trùng `PENDING` (`uq_request_pending_buyer`, mỗi người mua tối đa 1 yêu cầu `PENDING` trên cùng 1 bài).
  - Lưu cố định `offered_price` và `shipping_fee` vào `purchase_requests`; trả thêm `shippingFee` và `totalAmount = offeredPrice + shippingFee` trên `C01`, `C02`, `C03`, `C04`.
- **Biểu phí sàn theo bậc giá (`PlatformFeeService`):**
  - Áp dụng trên `transactionPrice` (chỉ tính trên giá sản phẩm, **không** tính trên `shipping_fee`):

| Bậc giá giao dịch (`transactionPrice`) | Tỷ lệ phí sàn (`platform_fee_rate`) | Trần phí (`maxFeeVnd`) |
|---|---:|---:|
| `< 100.000 VND` | **10.00%** | `150.000 VND` |
| `100.000 VND` đến `1.000.000 VND` | **5.00%** | `150.000 VND` |
| `> 1.000.000 VND` | **3.00%** | `150.000 VND` |

  - Công thức chuẩn:
    - `rawFee = BigDecimal.valueOf(transactionPrice).multiply(rate).divide(100, 0, RoundingMode.HALF_UP).longValueExact()`
    - `platformFeeAmount = min(min(rawFee, maxFeeVnd), transactionPrice)` (chạm trần `150.000 VND` từ mốc `5.000.000 VND` và các mức làm tròn lên `150.000` như `4.999.999 VND`)
    - `sellerPayoutAmount = transactionPrice - platformFeeAmount`
  - **Bất biến kế toán bắt buộc (cả tầng Java lẫn CHECK constraint MySQL 8):**
    - `codAmount == transactionPrice + shippingFee` (`chk_orders_cod_amount`)
    - `sellerPayoutAmount + platformFeeAmount == transactionPrice` (`chk_orders_seller_payout`)
    - Suy ra: **`codAmount == sellerPayoutAmount + platformFeeAmount + shippingFee`**
- **Chấp nhận yêu cầu mua (`C05` — `READ_COMMITTED`):**
  - Khóa `Listing[X] → PurchaseRequest[X]`; chốt các yêu cầu quá hạn về `EXPIRED` trước khi lấy danh sách từ chối; tính `PlatformFeeBreakdown` từ `request.offeredPrice`.
  - Tạo duy nhất 1 đơn hàng snapshot cố định: `transaction_price = offered_price`, `shipping_fee = request.shipping_fee`, `cod_amount = offered_price + shipping_fee`, `platform_fee_rate`, `platform_fee_amount`, `seller_payout_amount`, cùng 5 trường giao nhận.
  - Nếu `COD`: `status = PENDING_PICKUP`, `cod_status = NOT_COLLECTED`.
  - Nếu `ONLINE`: `status = PENDING_PAYMENT`, `cod_status = NOT_COLLECTED`, `payment_expires_at = now + 15 phút`.
  - Bài chuyển `IN_TRANSACTION`; mọi yêu cầu `PENDING` khác của cùng bài chuyển `REJECTED` kèm thông báo.

## 3.5. Đơn hàng, Thanh toán VNPay, Giao nhận, Hủy (`cancel_code`) & Dòng tiền (FR-028–FR-032, FR-040, FR-043–FR-047)
- **Luồng trạng thái chuẩn:**
  - Đơn `COD`: `PENDING_PICKUP → IN_TRANSIT → DELIVERED → COMPLETED`.
  - Đơn `ONLINE`: `PENDING_PAYMENT → PENDING_PICKUP → IN_TRANSIT → DELIVERED → COMPLETED`.
- **Thanh toán VNPay Sandbox (`ONLINE`, `P01–P03`):**
  - `P01` khóa `Order`, kiểm tra `ONLINE`, `PENDING_PAYMENT`, `!listing.isAdminHidden()`, cả `buyer` và `seller` còn `ACTIVE`, và còn ít nhất 1 giây trước `payment_expires_at`. Tạo `payment_transactions(PENDING)` với `amount = order.codAmount` (`transactionPrice + shippingFee`), sinh `txnRef` gắn hậu tố 8 ký tự hex ngẫu nhiên chống trùng cùng mili-giây, gửi `vnp_Amount = codAmount * 100`.
  - `P02` (`vnpay-ipn`) và `P03` (`vnpay-return`): xác thực HMAC-SHA512 (UTF-8) và `vnp_TmnCode`, khóa theo thứ tự **`Order → PaymentTransaction`**, đối chiếu `vnp_Amount == tx.amount * 100` (khớp tự động với `codAmount`).
    - Nếu `00/00` và đơn còn `PENDING_PAYMENT`: `tx → SUCCESS`, các `tx PENDING` khác của đơn → `EXPIRED`, đơn → `PENDING_PICKUP`, `cod_status = HELD`, `cod_collected_at = now`, ghi `PAYMENT_SUCCEEDED` và thông báo hai bên. Mốc hạn tiếp nhận hàng (`pickupDeadline`) của đơn `ONLINE` tính từ `cod_collected_at` (`order.getPickupBaseTime()`).
    - Không chốt `FAILED` sớm khi `vnp_TransactionStatus == "01"`. Nếu callback `00/00` hợp lệ đến sau khi `tx` từng bị đánh dấu `FAILED`/`EXPIRED` vẫn đi tiếp nhánh xử lý / `REFUND_REQUIRED` (không nuốt giao dịch đã trừ tiền).
    - **Thanh toán muộn/trùng (`REFUND_REQUIRED`):** Nếu `00/00` đến khi đơn không còn `PENDING_PAYMENT`: `tx → REFUND_REQUIRED`, lưu `gateway_txn_no` và `paid_at`, ghi `LATE_PAYMENT_RECEIVED`, gửi thông báo `PAYMENT_REFUND_REQUIRED` cho buyer và mọi `ADMIN ACTIVE`, trả `RspCode=02`. Riêng `P03` (`vnpay-return`) trả thêm `paymentStatus` và `orderStatus` để Flutter phân biệt rõ `SUCCESS` với `REFUND_REQUIRED`.
    - Nếu quá 15 phút chưa thanh toán: `PaymentExpirationJob` hủy đơn (`CANCELED`, `NO_COLLECTION`, `cancel_code = PAYMENT_EXPIRED`), giải phóng bài và chuyển các `tx PENDING` sang `EXPIRED`.
- **Vận hành giao nhận (ADMIN, `READ_COMMITTED`):**
  - `D04 pickup`: ADMIN xác nhận tiếp nhận trong hạn bàn giao (có kiểm tra phòng thủ `!listing.isAdminHidden()`) → đơn chuyển thẳng `IN_TRANSIT`.
  - `D04b pickup-failed` (`AdminPickupService.markPickupFailed`): ADMIN báo lấy hàng từ người bán thất bại khi đơn còn ở `PENDING_PICKUP` (chưa `pickedUpAt`, `pickupBaseTime <= actualAt <= now`, lý do bắt buộc 1–2.000 ký tự). Khóa theo thứ tự **`Order → Listing`**, chốt `CANCELED` trực tiếp tại chỗ (không cần qua `D06` vì hàng chưa rời tay người bán), gán `cancel_code = PICKUP_FAILED`, chuyển `cod_status = NO_COLLECTION` với đơn `COD` hoặc tự động hoàn `REFUNDED` (kèm ghi `COD_REFUNDED` + thông báo `Notification.onlineOrderRefunded`) với đơn `ONLINE` đã `HELD`, giải phóng bài về `AVAILABLE` (`releaseAfterCancellation()`, không tự gỡ cờ ẩn/xóa), ghi đồng thời sự kiện `PICKUP_FAILED` và `ORDER_CANCELED` vào `shipping_history`, và gửi thông báo `ORDER_PICKUP_FAILED` cho cả người mua lẫn người bán (idempotent khi cùng `ADMIN` gửi lại cùng `reason`).
  - `D05 deliver`: ADMIN xác nhận giao thành công → đơn `DELIVERED`; với `COD` chuyển `cod_status = HELD` và ghi `cod_collected_at` (với `ONLINE` đã `HELD` từ lúc thanh toán).
  - `D05b delivery-failed`: ADMIN xác nhận giao thất bại → ghi đồng thời sự kiện `DELIVERY_FAILED` và `CANCEL_REQUESTED` (`actor_type = ADMIN`, `cancel_code = DELIVERY_FAILED`) vào `shipping_history` để chờ chuyển hoàn (idempotent theo đúng `actor_type == ADMIN` và cùng `reason`).
  - `D06 return-shipping/complete`: Chỉ áp dụng cho đơn đã rời tay người bán (`IN_TRANSIT`, không áp dụng cho `D04b pickup-failed`). ADMIN xác nhận hàng chuyển hoàn đã về người bán (`actualAt >= cancelRequestedAt` theo `COALESCE(actual_at, recorded_at)`) → chốt `CANCELED`, gán `cancel_code` (ưu tiên đọc `'cancel_code'` từ JSON `CANCEL_REQUESTED`, fallback theo `actor_type`: `BUYER → BUYER_CANCEL_IN_TRANSIT`, `ADMIN → DELIVERY_FAILED`, `SYSTEM` chứa `"ADMIN ẩn"` → `ADMIN_HIDE`, ngược lại `USER_RESTRICTED`).
  - `shipping_history` (JSON): đọc timeline sắp theo `jt.seq_no ASC` để bảo đảm thứ tự chính xác tuyệt đối.
- **Mã lý do hủy `orders.cancel_code` (9 giá trị tại 8 nguồn hủy):**

| STT | Nguồn hủy | Trạng thái lúc kích hoạt | Giá trị `cancel_code` |
|---:|---|---|---|
| 1 | `OrderService.cancelOrder` (`C10`, người mua hủy) | `PENDING_PAYMENT` / `PENDING_PICKUP` | `BUYER_CANCEL_BEFORE_PICKUP` |
| 2 | `OrderService.cancelOrder` (`C10`, người bán hủy) | `PENDING_PAYMENT` / `PENDING_PICKUP` | `SELLER_CANCEL_BEFORE_PICKUP` |
| 3 | `PaymentExpirationService.cancelIfExpired` (Cron 15p) | `PENDING_PAYMENT` quá hạn | `PAYMENT_EXPIRED` |
| 4 | `PickupExpirationService.cancelIfExpired` (Cron bàn giao) | `PENDING_PICKUP` quá hạn | `PICKUP_EXPIRED` |
| 5 | `AdminPickupService.markPickupFailed` (`D04b`, ADMIN báo lấy thất bại) | `PENDING_PICKUP` | `PICKUP_FAILED` |
| 6 | `ListingTransactionEffectService.applyLocked` (`E11` ẩn bài) | Trước pickup hoặc `IN_TRANSIT → D06` | `ADMIN_HIDE` |
| 7 | `AdminRestrictionService.executeRestrictionLocked` (`E05`/`E07`) | Trước pickup hoặc `IN_TRANSIT → D06` | `USER_RESTRICTED` |
| 8a | `OrderService.cancelOrder` (`C10`, buyer) → `D06` | `IN_TRANSIT` → hoàn tất chuyển hoàn | `BUYER_CANCEL_IN_TRANSIT` |
| 8b | `AdminDeliveryService.markDeliveryFailed` (`D05b`) → `D06` | `IN_TRANSIT` → hoàn tất chuyển hoàn | `DELIVERY_FAILED` |

- **Ma trận dòng tiền theo mọi kết cục đơn hàng:**

| Kết cục đơn hàng | Phương thức | `cod_status` cuối | Dòng tiền thực tế / mô phỏng | Sự kiện & Thông báo |
|---|---|---|---|---|
| **Hoàn thành & quyết toán (`COMPLETED` + ≥72h)** | `COD` hoặc `ONLINE` | `SETTLED` | Người mua trả `codAmount = price + ship`; người bán nhận `sellerPayoutAmount = price - platformFee`; sàn ghi nhận `platformFeeAmount` và `shippingFee` | Ghi `COD_SETTLED` (kèm `platform_fee_amount`, `seller_payout_amount`); thông báo người bán ghi rõ số tiền thực nhận và phí sàn (VND) |
| **Đã giao, chờ quyết toán (`DELIVERED` / `COMPLETED` <72h)** | `COD` hoặc `ONLINE` | `HELD` | Tiền `codAmount` đang tạm giữ, chờ hết cửa sổ trả hàng & 72h quyết toán | Thống kê ở `revenue.pendingSettlement` |
| **Hủy trước giao (chưa thu tiền)** | `COD` (mọi nhánh hủy trước `DELIVERED`) hoặc `ONLINE` lúc `PENDING_PAYMENT` | `NO_COLLECTION` | Không phát sinh thu/hoàn tiền | Ghi `ORDER_CANCELED` (hoặc `RETURN_SHIPPING_COMPLETED`), thông báo hai bên |
| **Hủy sau khi đã thanh toán `ONLINE`** | `ONLINE` lúc `PENDING_PICKUP` hoặc `IN_TRANSIT → D06` | `REFUNDED` | Hoàn toàn bộ `codAmount` (gồm cả `shippingFee`) cho người mua | Ghi thêm sự kiện `COD_REFUNDED` + gửi `Notification.onlineOrderRefunded` cho người mua |
| **Trả hàng thành công (`RETURNED` qua `D11`)** | `COD` hoặc `ONLINE` | `REFUNDED` | Hoàn toàn bộ `codAmount` cho người mua; bài chuyển `HIDDEN (RETURNED)` | Ghi `RETURN_RECEIVED` + `COD_REFUNDED`; gửi `Notification.codRefunded` cho người mua |
| **Thanh toán VNPay muộn/trùng** | `ONLINE` (đơn không còn `PENDING_PAYMENT`) | Giữ nguyên trạng thái đơn | Giao dịch `payment_transactions` → `REFUND_REQUIRED` để ADMIN đối soát hoàn tiền thủ công | Ghi `LATE_PAYMENT_RECEIVED`; thông báo `PAYMENT_REFUND_REQUIRED` cho người mua & mọi ADMIN ACTIVE |

- **Tác động khi hạn chế tài khoản (FR-040 trong `AdminRestrictionService`):**
  - Duy trì thứ tự khóa toàn hệ thống **`User[X] → Order[X] → Listing[X] → PaymentTransaction`** trước, sau đó mới khóa `Listing[X] → PurchaseRequest[X]` (chống deadlock hoàn toàn).
  - Yêu cầu mua `PENDING`: nếu đã quá hạn chốt `EXPIRED`, ngược lại chuyển `ENDED`.
  - Đơn `PENDING_PAYMENT`/`PENDING_PICKUP`: tự hủy (`cancel_code = USER_RESTRICTED`, hoàn `REFUNDED` + ghi `COD_REFUNDED` nếu `ONLINE` đã `HELD`, hết hạn `tx` nếu `PENDING_PAYMENT`).
  - Đơn `IN_TRANSIT`: ghi `CANCEL_REQUESTED` (`cancel_code = USER_RESTRICTED`) và `RETURN_SHIPPING_STARTED` để chờ chuyển hoàn `D06`.
  - Đơn `DELIVERED`/`COMPLETED`: giữ nguyên nghĩa vụ trả hàng/quyết toán COD.

## 3.6. Trả hàng và Quyết toán COD (FR-033–FR-038)
- **Yêu cầu trả hàng (`D01`):** Chỉ người mua `ACTIVE`, trong thời hạn cấu hình (`return-window-minutes`, mặc định 48h) kể từ `delivered_at` (kể cả đơn đã `COMPLETED` sớm), nhập lý do và 1–5 ảnh chứng cứ (`RETURN_EVIDENCE`). Mỗi đơn tối đa **1 bản ghi `return_requests`** (`uq_returns_order`). Người ngoài đơn nhận `404 ORDER_NOT_FOUND`.
- **Quy trình xử lý (`D08–D11`):**
  - `D08 approve`: ADMIN duyệt → `AWAITING_HANDOVER` (`return_deadline = now + return-handover-minutes`), thông báo dùng thời lượng động `OrderTimeoutConfig.formatDuration(...)`.
  - `D09 reject`: từ chối (`REJECTED`), bắt buộc lý do (≤2.000 ký tự).
  - `D10 handover`: ADMIN xác nhận người mua bàn giao hàng trả (`RETURNING`, lỗi mốc thời gian trả `422`). Quá hạn bàn giao → `ReturnHandoverExpirationJob` chuyển `HANDOVER_EXPIRED`, không hoàn COD.
  - `D11 receipt`: ADMIN xác nhận người bán nhận lại hàng (`RETURNED`, lỗi mốc thời gian trả `422`) → đơn `RETURNED`, `cod_status = REFUNDED`, bài chuyển `HIDDEN (RETURNED)`.
- **Quyết toán COD (`CodSettlementService` — FR-038):**
  - Chuyển `cod_status` từ `HELD → SETTLED` khi đơn `COMPLETED`, đủ ≥ `cod-settle-minutes` (mặc định 72h) từ `delivered_at`, không có `return_requests` đang xử lý (`PENDING`/`AWAITING_HANDOVER`/`RETURNING`), và thỏa mãn kiểm tra nhất quán tài chính:
    - `shippingFee >= 0`
    - `codAmount == transactionPrice + shippingFee`
    - `sellerPayoutAmount == transactionPrice - platformFeeAmount`
  - Ghi sự kiện `COD_SETTLED` (kèm `amount = codAmount`, `platform_fee_amount`, `seller_payout_amount`) và gửi thông báo cho người bán nêu rõ số tiền thực nhận (`sellerPayoutAmount`) và phí sàn đã trừ (`platformFeeAmount`).

## 3.7. Báo cáo USER, Khiếu nại đơn, Hạn chế và Kiểm duyệt (FR-048–FR-050, FR-055–FR-060)
- **Báo cáo & Khiếu nại (`reports`, `E01–E05`):**
  - Kiểm tra quyền `Role.USER`, `emailVerified`, trạng thái `RESTRICTED` và tính hợp lệ nhẹ **trước** khi gọi R2 kiểm tra `evidenceUploadTokens`.
  - `USER_REPORT`: chỉ `USER ACTIVE`, tố cáo USER khác đã xác minh, cần mô tả hoặc ≥1 ảnh (`REPORT_EVIDENCE`, tối đa 5 ảnh), `order_id = NULL`, chống trùng `PENDING` theo cặp `(reporter, reported_user)` (`uq_reports_open_user`).
  - `ORDER_COMPLAINT`: `USER ACTIVE` hoặc `RESTRICTED` là buyer/seller của đơn, bắt buộc mô tả, không giới hạn thời gian, chống trùng `PENDING` theo cặp `(reporter, order)` (`uq_reports_open_order`).
  - `E05 resolve` (`READ_COMMITTED`): chỉ chấp nhận `IGNORE` hoặc `RESTRICT_USER`, bắt buộc `resolutionReason`. Nếu chọn `RESTRICT_USER`, thực thi chung lõi FR-040 trong cùng transaction (`CREATED` hoặc `ALREADY_ACTIVE`). Không tự giữ/hoàn/thu hồi COD hay đảo trạng thái đơn.
- **Hạn chế & Gỡ hạn chế (`account_restrictions`, `E06–E08`):** Mỗi USER tối đa 1 hạn chế đang hiệu lực (`uq_restrictions_active_user`). Gỡ hạn chế (`E08`, `READ_COMMITTED`) yêu cầu đã xử lý hết mọi `USER_REPORT PENDING` nhắm vào user đó. Lý do hạn chế/gỡ hạn chế tối đa 2.000 ký tự.
- **Kiểm duyệt bài đăng (`listing_moderations`, `E09–E12`):** `E09` nạp ảnh bìa và lịch sử mới nhất theo lô (không N+1); `E10` xem được cả bài ẩn/đã xóa kèm toàn bộ lịch sử kiểm duyệt; `E11` (`READ_COMMITTED`) chống TOCTOU đơn thay thế (`MODERATION_CONCURRENT_CHANGE`), ẩn vi phạm + áp dụng hiệu ứng giao dịch chỉ trên bài đó (`cancel_code = ADMIN_HIDE`); `E12` gỡ cờ `is_admin_hidden = false`, giữ nguyên `status` và `hidden_reason_type`.

## 3.8. Chat thời gian thực & Thông báo (FR-051–FR-053)
- **Chat C2C (`F01–F04`):** Chặn `ADMIN` ngay ở tầng `SecurityConfig` (`.hasRole("USER")`). Mỗi cặp USER có duy nhất 1 hội thoại (`user1_id < user2_id`), tạo khi tin đầu tiên lưu thành công.
  - `F01`: phân trang cursor Base64 `(updatedAt|id)` (chặn năm ngoài miền MySQL `1000..9999` → `400 INVALID_CURSOR`), trả `{ items, hasNext, nextCursor }`.
  - `F02`: phân trang hai chiều `beforeId`/`afterId`, trả `{ items, hasMore, nextBeforeId, nextAfterId, lastId }`; không tự đánh dấu đã xem.
  - `F03`: gửi văn bản (≤2.000 ký tự), 0–5 ảnh (`CHAT_MESSAGE`) và/hoặc 0–1 thẻ bài (`listingId`). Chống trùng bằng `(sender_id, client_message_id)` kiểm tra cả trước và **sau khi khóa 2 user theo thứ tự `min(userId) → max(userId)`** (`PESSIMISTIC_READ`) để retry song song vẫn trả `200 OK`; dùng projection scalar lấy `(user1Id, user2Id)` tránh stale Hibernate L1 cache.
  - `F04`: đánh dấu `seen_at` cho tin đối phương có `id <= upToMessageId`, không đổi `conversations.updated_at`.
- **WebSocket `/ws/chat`:** Xác thực JWT qua header `Authorization` (`ROLE_USER`); giới hạn tối đa 10 kết nối đồng thời/user; lưu `sid` & `exp` để ngắt kết nối (`CloseStatus.POLICY_VIOLATION` — mã `1008`) khi logout, đổi/đặt lại mật khẩu hoặc hết hạn JWT (quét định kỳ 60 giây). Gửi sự kiện JSON (`message.created`, `conversation.updated`, `message.seen`) bất đồng bộ qua `ConcurrentWebSocketSessionDecorator` (5s, 64KB) sau `afterCommit()`, format thời gian chuẩn ISO-8601 UTC (`2026-12-13T07:19:00Z`).
- **Thông báo trong ứng dụng (`notifications`, `F05–F07`):** Lưu thông báo nghiệp vụ (`ref_type`, `ref_id`, `read_at`), sử dụng thời lượng động từ `OrderTimeoutConfig.formatDuration(...)`, độc lập với Chat.

## 3.9. AI hỗ trợ đăng bán (FR-054) & Thống kê / Doanh thu ADMIN (FR-061, G04)
- **AI (DeepSeek `deepseek-flash`, `B13`):** Fail-fast `503 AI_UNAVAILABLE` nếu `DEEPSEEK_API_KEY` rỗng trước khi tải ảnh từ R2; gợi ý tiêu đề (≤100 ký tự UTF-16) và 1 danh mục `ACTIVE` (bóc markdown code fence nếu có), không tự đăng bài; lỗi/timeout không cản đăng thủ công.
- **Thống kê & Doanh thu sàn ADMIN (`G04` — `GET /api/v1/admin/statistics`):**
  - Toàn thời gian, từ chối mọi query param lọc (`400 UNSUPPORTED_STATISTICS_FILTER`), chạy trong 1 transaction `@Transactional(readOnly = true)` với đúng 3 truy vấn tổng hợp (1 lần quét mỗi bảng `users`, `product_listings`, `orders`):
  - `users`: `total` (USER `email_verified = 1` và `status IN ('ACTIVE','RESTRICTED')`), `restricted`.
  - `listings`: `byStatus` (`AVAILABLE`, `IN_TRANSACTION`, `HIDDEN`, `SOLD` cho `is_deleted = 0`), tách riêng `deletedCount`.
  - `orders`: `total` và `byGroup` (`PROCESSING` gồm `PENDING_PAYMENT`/`PENDING_PICKUP`/`IN_TRANSIT`/`DELIVERED`, `COMPLETED`, `CANCELED`, `RETURNED`).
  - `cod`: `orderCount` và `amountVnd` cho `HELD`, `SETTLED`, `REFUNDED`.
  - **`revenue` (Khối Doanh thu sàn mới trong V1.3):**
    - `recognized` (các đơn `cod_status = 'SETTLED'`): `orderCount`, `gmvVnd` (`SUM(transaction_price)`), `platformFeeVnd` (`SUM(platform_fee_amount)`), `shippingFeeVnd` (`SUM(shipping_fee)`), `sellerPayoutVnd` (`SUM(seller_payout_amount)`).
    - `pendingSettlement` (các đơn `cod_status = 'HELD'`): `orderCount`, `gmvVnd`, `estimatedPlatformFeeVnd`, `shippingFeeVnd`, `estimatedSellerPayoutVnd`.
    - `refunded` (các đơn `cod_status = 'REFUNDED'`): `orderCount`, `refundedAmountVnd`.
  - **Bất biến toàn cục trên G04:**
    - `cod.SETTLED.amountVnd == revenue.recognized.platformFeeVnd + revenue.recognized.shippingFeeVnd + revenue.recognized.sellerPayoutVnd`
    - `revenue.recognized.gmvVnd == revenue.recognized.platformFeeVnd + revenue.recognized.sellerPayoutVnd`
    - `cod.HELD.amountVnd == revenue.pendingSettlement.estimatedPlatformFeeVnd + revenue.pendingSettlement.shippingFeeVnd + revenue.pendingSettlement.estimatedSellerPayoutVnd`
    - `cod.REFUNDED.amountVnd == revenue.refunded.refundedAmountVnd`

---

# 4. Quy tắc nghiệp vụ tổng hợp (BR)

| Mã | Quy tắc |
|---|---|
| BR-01 | Hệ thống chỉ phục vụ giao dịch trong **102 phường/xã TP.HCM** (`service_wards` active); mọi thao tác ghi địa chỉ mới (A11, B07, B08 đổi địa chỉ, C01) đều chuẩn hóa NFC và lưu đúng tên chuẩn, từ chối khu vực ngoài phạm vi bằng `422 LOCATION_NOT_SUPPORTED` |
| BR-02 | Phí giao hàng tính theo 3 mức cấu hình động (`15.000` cùng phường / `25.000` nội–nội / `35.000` có ngoại thành), snapshot ngay khi tạo `PurchaseRequest` (`C01`) và cố định trên `Order` (`C05`) |
| BR-03 | Giá niêm yết chỉ tham khảo; giá người bán chấp nhận (`offered_price`) là `transaction_price` cố định. Phí sàn tính theo bậc giá (`10% / 5% / 3%`, `HALF_UP`, trần `150.000 VND`) trên `transaction_price`; tổng thu COD/VNPay là `cod_amount = transaction_price + shipping_fee` |
| BR-04 | Bảo toàn bất biến kế toán trên mọi đơn: `seller_payout_amount + platform_fee_amount == transaction_price` và `cod_amount == seller_payout_amount + platform_fee_amount + shipping_fee` |
| BR-05 | Mỗi bài tối đa 1 đơn đang xử lý tại một thời điểm (`uq_orders_active_listing`) và mỗi buyer tối đa 1 yêu cầu `PENDING` trên cùng bài (`uq_request_pending_buyer`) |
| BR-06 | Các mốc timeout (phản hồi yêu cầu, bàn giao, trả hàng, tự hoàn thành, quyết toán COD, thanh toán VNPay 15p) quản lý tập trung qua `OrderTimeoutConfig`; mọi thông báo dùng `formatDuration()`, không hardcode `"48 giờ"` |
| BR-07 | ADMIN tiếp nhận hàng (`D04`) → đơn chuyển thẳng `IN_TRANSIT`; không có trạng thái `PICKED_UP` |
| BR-08 | Hủy đơn khi `IN_TRANSIT` chỉ chốt `CANCELED` sau khi ADMIN xác nhận chuyển hoàn về người bán (`D06`); hủy do lấy hàng thất bại tại `PENDING_PICKUP` (`D04b`) chốt `CANCELED` trực tiếp; mọi đơn `CANCELED` đều phải gán chính xác 1 trong 9 mã `cancel_code` |
| BR-09 | Chỉ số uy tín công khai A14 chỉ tính lỗi về đúng bên gây hủy (`sellerFault`: `SELLER_CANCEL_BEFORE_PICKUP`, `PICKUP_EXPIRED`, `PICKUP_FAILED` + `RETURNED`; `buyerFault`: `DELIVERY_FAILED`, `BUYER_CANCEL_IN_TRANSIT`, `PAYMENT_EXPIRED`); không phạt hủy khách quan; mẫu số = `0` trả `null` |
| BR-10 | Mỗi đơn tối đa 1 yêu cầu trả hàng (`uq_returns_order`), gửi trong thời hạn trả hàng từ `delivered_at` (kể cả khi đã `COMPLETED` sớm) |
| BR-11 | Không đồng thời `SETTLED` và `REFUNDED`; COD chỉ quyết toán khi `COMPLETED`, đủ ≥72h từ `delivered_at`, không có trả hàng đang xử lý và thỏa mãn kiểm tra nhất quán `codAmount` / `sellerPayoutAmount` |
| BR-12 | Đơn `ONLINE` đã thanh toán (`HELD`) nếu bị hủy ở bất kỳ nhánh nào đều chuyển `cod_status = REFUNDED`, ghi sự kiện `COD_REFUNDED` và thông báo hoàn tiền; callback VNPay `00/00` muộn/trùng khi đơn không còn `PENDING_PAYMENT` → `REFUND_REQUIRED` + cảnh báo buyer và ADMIN |
| BR-13 | Khiếu nại đơn không giới hạn thời gian, chỉ giải quyết bằng `IGNORE` hoặc `RESTRICT_USER` kèm lý do bắt buộc; không tự giữ/hoàn/thu hồi COD |
| BR-14 | `is_admin_hidden` độc lập với `status`; danh mục `INACTIVE` hoặc phường/xã đã tắt vẫn được giữ nguyên trên bài cũ khi sửa trường khác (`B08`) và vẫn tính được phí giao hàng (`resolveWardForShipping`) |
| BR-15 | Mọi thao tác ghi đa bảng tuân thủ thứ tự khóa nhất quán (`User[S] → Listing[X]` ở C01; `Order → Listing` ở hủy/kiểm duyệt/hạn chế; `Order → PaymentTransaction` ở VNPay; `min(userId) → max(userId)` ở Chat) và dùng `READ_COMMITTED` ở các luồng ghi nhạy cảm |
| BR-16 | Toàn bộ hệ thống đồng bộ múi giờ UTC `+00:00` (ISO-8601 đuôi `Z`); chỉ chuyển sang `Asia/Ho_Chi_Minh` khi tạo tham số thời gian gửi sang cổng VNPay |

---

# 5. Yêu cầu phi chức năng (NFR)

- **NFR-001 (Bảo mật):** HTTPS/TLS, mật khẩu và OTP/refresh token chỉ lưu dạng băm; kiểm tra quyền, `emailVerified`, trạng thái tài khoản và phiên `sid` tại backend trên mọi request REST & WebSocket; trả `404` khi người ngoài truy cập tài nguyên riêng tư (đơn hàng, yêu cầu mua, báo cáo, hội thoại, thông báo); ảnh riêng tư cấp qua Presigned URL 15 phút trên R2; không nhúng secret AI/VNPay/R2 ở client; ngắt WebSocket mã `1008` ngay sau `afterCommit()` khi thu hồi phiên; `DispatcherType.ERROR` được `permitAll()` để lỗi nội bộ luôn qua `GlobalExceptionHandler` trả JSON chuẩn gắn `X-Request-ID` mà không lộ chi tiết SQL/stacktrace.
- **NFR-002 (Hiệu suất & Ổn định):** API thông thường ≤2 giây, danh sách/tìm kiếm/Chat ≤3 giây, AI gợi ý ≤15 giây; SMTP timeout 5s, R2 `apiCallTimeout` 10s / `apiCallAttemptTimeout` 4s; chống N+1 query bằng `@EntityGraph`, `default_batch_fetch_size=20` và truy vấn theo lô; chặn tràn phân trang (`page * size > Integer.MAX_VALUE` → `400 INVALID_PAGINATION`); 6 Cron job chạy song song trên pool 6 luồng với keyset cursor; chỉ số uy tín A14 và doanh thu G04 tính bằng 1 truy vấn SQL tổng hợp tận dụng covering index.
- **NFR-003 (Idempotency & Realtime):** Các thao tác quan trọng (accept, reject, withdraw, mark-sold, hide/unhide, resolve report, gửi tin Chat theo `clientMessageId` có re-check sau khóa, đánh dấu đã đọc, VNPay callback IPN/Return, pickup, pickup-failed, delivery-failed, return-shipping/complete) đều đảm bảo idempotent; sự kiện WebSocket chỉ phát bất đồng bộ sau `afterCommit()`.
- **NFR-004 (Khả năng sử dụng):** Ngôn ngữ tiếng Việt nhất quán, mã lỗi `ErrorCode` rõ ràng (169 mã) kèm `requestId`.
- **NFR-005 (Toàn vẹn dữ liệu):** Kết hợp ràng buộc tầng MySQL 8 (FK, UNIQUE, generated columns, CHECK) với khóa bi quan (`PESSIMISTIC_WRITE` / `PESSIMISTIC_READ`) và mức cô lập `READ_COMMITTED` ở tầng Service.
- **NFR-006 (Tương thích):** Hỗ trợ Android 10 (API 29) trở lên; cung cấp OpenAPI/Swagger UI (bật/tắt qua `app.swagger.enabled`) và tài liệu đặc tả đồng bộ 1:1 với mã nguồn.

---

# 6. Phụ lục A — Mô hình dữ liệu 17 bảng (MySQL 8 hiện hành)

| STT | Bảng | Các cột chính & Ràng buộc / Index nổi bật |
|---:|---|---|
| 1 | `users` | `id`, `role`, `full_name`, `email` (`uq_users_email`), `phone` (`uq_users_phone`), `password_hash`, `avatar_url`, `status` (`PENDING_VERIFICATION`/`ACTIVE`/`RESTRICTED`), `email_verified`, `address_line`, `province`, `ward`, `failed_login_count`, `login_locked_until`, `created_at`, `updated_at`; `chk_users_contact`, `chk_users_role`, `chk_users_status` |
| 2 | `service_wards` | ***(Mới V1.3)*** `id`, `code` (`uq_service_wards_code`), `province` (mặc định `'Thành phố Hồ Chí Minh'`), `name` (`uq_service_wards_province_name`), `unit_type` (`PHUONG`/`XA`), `zone` (`INNER`/`OUTER`), `is_active`, `created_at`, `updated_at`; `idx_service_wards_active_zone (is_active, zone, name)`; `chk_service_wards_name`, `chk_service_wards_unit_type`, `chk_service_wards_zone` |
| 3 | `categories` | `id`, `name` (`uq_categories_name`), `status` (`ACTIVE`/`INACTIVE`), `created_at`, `updated_at`; `chk_categories_name`, `chk_categories_status` |
| 4 | `product_listings` | `id`, `seller_id`, `category_id`, `title`, `description`, `listed_price` (>0), `item_condition` (`NEW`/`USED`), `province`, `ward`, `status`, `hidden_reason_type` (`SELLER`/`RETURNED`/NULL), `is_admin_hidden`, `is_deleted`, `created_at`, `updated_at`; `chk_listings_price`, `chk_listings_condition`, `chk_listings_status`, `chk_listings_hide_reason` |
| 5 | `listing_images` | `id`, `listing_id`, `image_url`, `sort_order` (1–8, `uq_images_listing_order`), `created_at`; `chk_images_order` |
| 6 | `listing_moderations` | `id`, `listing_id`, `admin_id`, `action` (`HIDE`/`UNHIDE`), `reason`, `created_at`; `chk_moderations_action`, `chk_moderations_reason` |
| 7 | `purchase_requests` | `id`, `listing_id`, `buyer_id`, `offered_price`, **`shipping_fee`** *(mới V1.3, `>= 0`)*, `payment_method` (`COD`/`ONLINE`), `recipient_name`, `recipient_phone`, `delivery_address_line`, `delivery_province`, `delivery_ward`, `note`, `status`, `created_at`, `responded_at`, `expires_at`, generated column `pending_buyer_id`; `uq_request_pending_buyer`, `chk_requests_price`, `chk_requests_shipping_fee`, `chk_requests_expiry`, `chk_requests_payment_method`, `chk_requests_status` |
| 8 | `orders` | `id`, `purchase_request_id` (`uq_orders_request`), `listing_id`, `buyer_id`, `seller_id`, `transaction_price`, `shipping_fee` (`>= 0`), **`platform_fee_rate`** (`DECIMAL(5,2)`), **`platform_fee_amount`**, **`seller_payout_amount`**, `cod_amount`, `payment_method`, `payment_expires_at`, 5 cột giao nhận cố định, `status`, `cod_status`, `picked_up_at`, `delivered_at`, `completed_at`, `canceled_by`, **`cancel_code`** (`VARCHAR(32)`), `cancel_reason`, `canceled_at`, `cod_collected_at`, `cod_settled_at`, `cod_refunded_at`, `shipping_history` (JSON), generated column `active_listing_id`; `uq_orders_active_listing`, `uq_orders_id_buyer`, **`idx_orders_seller_status (seller_id, status, cancel_code)`**, **`idx_orders_buyer_status (buyer_id, status, cancel_code)`**, **`chk_orders_cod_amount`** (`cod_amount = transaction_price + shipping_fee`), **`chk_orders_shipping_fee`** (`>= 0`), **`chk_orders_platform_fee_rate`** (`0..100`), **`chk_orders_platform_fee_amount`** (`<= transaction_price`), **`chk_orders_seller_payout`** (`= transaction_price - platform_fee_amount`), **`chk_orders_cancel_code`** (9 giá trị enum, gồm `PICKUP_FAILED`), `chk_orders_pending_payment`, `chk_orders_date_order`, `chk_orders_cod_events`, `chk_orders_no_double_cod`, `chk_orders_canceled_at`, `chk_orders_canceled_cod`, `chk_orders_returned_cod`, `chk_orders_distinct_users` |
| 9 | `payment_transactions` | `id`, `order_id`, `txn_ref` (`uq_payment_transactions_txn_ref`), `provider`, `amount` (>0), `status` (`PENDING`/`SUCCESS`/`FAILED`/`EXPIRED`/`REFUND_REQUIRED`), `gateway_txn_no`, `gateway_response_code`, `expires_at`, `paid_at`, `created_at`, `updated_at`; `uq_payment_transactions_success_order`, `chk_payment_tx_amount`, `chk_payment_tx_status`, `chk_payment_tx_paid_at` |
| 10 | `return_requests` | `id`, `order_id` (`uq_returns_order`), `buyer_id`, `reason`, `evidence_images` (JSON), `status`, `processed_by`, `admin_reason`, `created_at`, `processed_at`, `return_deadline`, `handed_over_at`, `returned_at`; `chk_returns_reason`, `chk_returns_images`, `chk_returns_status`, `chk_returns_decision` |
| 11 | `conversations` | `id`, `user1_id`, `user2_id` (`chk_conversations_sorted`: `user1_id < user2_id`, `uq_conversations_pair`), `created_at`, `updated_at` |
| 12 | `messages` | `id`, `conversation_id`, `sender_id`, `text_content`, `image_urls` (JSON), `listing_id`, `client_message_id` (`CHAR(36)`, `uq_messages_sender_client`), `sent_at`, `seen_at`; `chk_messages_payload`, `chk_messages_images`, `chk_messages_seen_at` |
| 13 | `reports` | `id`, `reporter_id`, `reported_user_id`, `order_id`, `type` (`USER_REPORT`/`ORDER_COMPLAINT`), `content`, `evidence_images` (JSON), `status`, `resolution_action`, `resolution_reason`, `resolved_by`, `created_at`, `resolved_at`; `uq_reports_open_user`, `uq_reports_open_order`, `chk_reports_type`, `chk_reports_target_type`, `chk_reports_content`, `chk_reports_images`, `chk_reports_status`, `chk_reports_resolution` |
| 14 | `account_restrictions` | `id`, `user_id`, `report_id` (`uq_restrictions_report`), `reason` (`chk_restrictions_reason`), `restricted_by`, `restricted_at`, `released_by`, `released_at`, `release_reason`; `uq_restrictions_active_user`, `chk_restrictions_lifecycle` |
| 15 | `notifications` | `id`, `user_id`, `type`, `content`, `ref_id`, `ref_type`, `read_at`, `created_at`; `chk_notifications_ref` |
| 16 | `otp_codes` | `id`, `user_id`, `target_otp`, `purpose`, `code_hash`, `expires_at`, `failed_attempts`, `last_sent_at`, `consumed_at`; `chk_otp_attempts`, `chk_otp_target` |
| 17 | `refresh_tokens` | `id`, `user_id`, `token_hash` (`uq_refresh_token_hash`), `expires_at`, `revoked_at`, `device_info`, `created_at`; `chk_refresh_expiry` |

# ĐẶC TẢ YÊU CẦU PHẦN MỀM (SRS) — V1.4

## Ứng dụng mua bán sản phẩm cá nhân tích hợp AI (Revo)

**Phiên bản:** 1.4.2 (Bản hoàn chỉnh, đồng bộ 100% với Backend Spring Boot 4.1.2 / Java 25 & MySQL 8 — 17 bảng, 84 REST Endpoint + 1 WebSocket `/ws/chat`)  
**Ngày cập nhật:** 25/12/2026  
**Trạng thái:** Hoàn thiện toàn bộ 9 đợt nâng cấp V1.4 (Bảo vệ cửa sổ 48h/72h theo `delivered_recorded_at`, mở trả hàng cho tài khoản `RESTRICTED`, che SĐT & ẩn địa chỉ chi tiết phía người bán; Bộ lọc chống rò rỉ liên hệ & địa chỉ `ContactLeakFilter` — tự che `***` ở Chat và chặn cứng 422 ở tin đăng/ghi chú mua; Xác minh OTP SĐT qua Mailpit `A12–A13` & `users.phone_verified`; 8 trường mô tả chi tiết bài đăng + địa chỉ lấy hàng chi tiết `pickup_address_line`, tìm kiếm theo `brand`, nhúng uy tín & dự tính phí sàn vào `B03`/`C03`/`C04`; Cơ chế phản biện người bán khi trả hàng `D01b`, Cron 24h và quyết toán COD thủ công `D06b`; VNPay 15p/12h, mua ngay `ONLINE` tự động chấp nhận `C01`, email thanh toán bất đồng bộ sau commit và uy tín `A14` chỉ tính đơn đã quyết toán `SETTLED`; Thống kê người dùng cá nhân `U01` và danh sách/tìm kiếm người dùng phục vụ kiểm duyệt `E13`; Hỗ trợ Video `<30s` cho 3 luồng; Lọc `CANCEL_PENDING` phía ADMIN `D03`, chỉ người mua được tạo `ORDER_COMPLAINT`).  
**Phạm vi:** Ứng dụng Android mua bán hàng hóa vật lý giữa các cá nhân (C2C) thí điểm tại **102 phường/xã khu vực đô thị trung tâm TP.HCM** (theo Nghị quyết 1685/NQ-UBTVQH15: 78 Phường nội thành `INNER` và 24 Xã ngoại thành `OUTER`); định hướng giao dịch tập trung trong nền tảng với cơ chế tạm giữ tiền (`HELD`), phí giao hàng cố định theo tuyến (`15.000 / 25.000 / 35.000 VND`), phí sàn theo bậc giá có trần (`10% / 5% / 3%`, trần `150.000 VND`), COD mô phỏng, thanh toán trực tuyến VNPay Sandbox, bộ lọc chống rò rỉ liên hệ, xác minh OTP Email/SĐT và AI hỗ trợ gợi ý đăng bài.

---

## Lịch sử thay đổi (Changelog)

| Phiên bản | Ngày | Tóm tắt thay đổi |
|---|---|---|
| **V1.2** | 10/12/2026 | Đồng bộ đặc tả với Backend Spring Boot 4 (16 bảng MySQL), tích hợp VNPay Sandbox (`REFUND_REQUIRED`), Cloudflare R2, DeepSeek AI, WebSocket thuần `/ws/chat`. |
| **V1.3** | 13/12/2026 | Bổ sung 4 trụ cột: Địa giới 102 phường/xã TP.HCM (`service_wards`, L01–L02), Phí giao hàng cố định theo tuyến & Phí sàn theo bậc giá có trần, Mã lý do hủy `cancel_code` & Chỉ số uy tín công khai A14, Doanh thu sàn Dashboard ADMIN G04; nâng lên 17 bảng MySQL 8. |
| **V1.3.1** | 15/12/2026 | Bổ sung `D04b POST /api/v1/admin/orders/{orderId}/pickup-failed` (`cancel_code = PICKUP_FAILED`, tổng 9 mã lý do hủy), tính lỗi người bán trên uy tín A14. |
| **V1.4.1** | 23/12/2026 | - **Đợt 8 (Hỗ trợ Video <30s cho 3 luồng & Sửa lỗi đồng nhất):** Thêm `B06b POST /api/v1/media/videos` (MP4/MOV/WebM, tối đa 30 MB, thời lượng `< 30 giây`, kiểm tra magic bytes & metadata thuần Java, Presigned URL 30 phút) tích hợp vào **Bài đăng** (`product_listings.video_url`), **Trả hàng & Phản biện** (`return_requests.evidence_video_url`, `seller_evidence_video_url`), và **Báo cáo/Khiếu nại** (`reports.evidence_video_url`); **Chat không cho phép gửi video**. Cập nhật tổng lên **84 REST Endpoint + 1 WebSocket** và **181 mã `ErrorCode`** (thêm `INVALID_VIDEO`, `VIDEO_TOO_LARGE`, `VIDEO_TOO_LONG`); sửa các điểm chưa đồng nhất trên `OrderService.cancelOrder()`, `ReportService.createReport()`, `ListingService.update()/delete()`, `DeepSeekSuggestionClient`/`AiSuggestionService`, và `GlobalExceptionHandler`. |
| **V1.4.2** | 25/12/2026 | - **Đợt 9 (Hoàn thiện nghiệp vụ giao dịch, bảo mật địa chỉ, che `***` Chat & UX quản trị):**<br>  1. **Địa chỉ chi tiết lấy hàng & yêu cầu mua đang chờ:** Thêm cột `product_listings.pickup_address_line` (`migration_step9_add_listing_pickup_address.sql`), bắt buộc khi đăng bán (`B07`), hỗ trợ sửa (`B08`), chỉ trả cho chủ bài và ADMIN (`B03`, `E10`, ẩn với người xem công khai); bổ sung `myPendingPurchaseRequestId` trên `B03` để người mua rút yêu cầu trực tiếp từ bài đăng; ẩn nút đóng tin `B12` trên giao diện ứng dụng.<br>  2. **Bộ lọc liên hệ `ContactLeakFilter`:** Đổi luồng Chat (`F03`) từ chặn cứng `422` sang **tự động che `***`** (`mask()`) và vẫn gửi bình thường (bỏ banner báo lỗi trên màn Chat); giữ nguyên chặn cứng `422` trên bài đăng (`B07`, `B08`) và ghi chú đặt mua (`C01`).<br>  3. **Uy tín, Khiếu nại & Tài khoản `RESTRICTED`:** Chỉ số uy tín (`A14`, `B03`, `C03`, `C04`) chỉ cộng `completedSalesCount` và `completedPurchasesCount` khi đơn **`COMPLETED` VÀ `SETTLED`**; chặn người bán tạo `ORDER_COMPLAINT` (`E01` chỉ dành cho người mua); siết quyền `RESTRICTED` chặn sửa hồ sơ (`A11`), đổi mật khẩu (`A09`) và xác minh SĐT (`A12–A13`) bằng `403 ACCOUNT_RESTRICTED`; công khai `status`/`isRestricted` trên `A14` & `B03`.<br>  4. **Theo dõi chuyển hoàn & trả hàng:** `C08` (`OrderCardResponse`) trả thêm `returnRequestId`, `returnStatus`, `hasCancellationPending`; `D03` (`GET /admin/orders`) hỗ trợ lọc `status=CANCEL_PENDING` (đơn `IN_TRANSIT` đang chờ chuyển hoàn); client phân biệt rõ sự kiện `CANCEL_REQUESTED` theo `actorType` (`ADMIN`/`SYSTEM`/`BUYER`). |

---

# 1. Giới thiệu

## 1.1. Mục tiêu
Xây dựng ứng dụng Android hỗ trợ người dùng đăng bán và mua hàng hóa cá nhân mới hoặc đã qua sử dụng trong phạm vi TP.HCM; trao đổi trực tiếp qua Chat thời gian thực có bảo vệ chống rò rỉ liên hệ; ước tính phí giao hàng theo địa giới; đặt mua ngay hoặc gửi yêu cầu trả giá; lựa chọn thanh toán COD mô phỏng hoặc VNPay Sandbox; theo dõi đơn hàng, phí giao hàng, phí sàn, doanh thu thực nhận, yêu cầu trả hàng hai chiều có phản biện người bán, khiếu nại, chỉ số uy tín công khai, thống kê cá nhân và quản trị nghiệp vụ. AI hỗ trợ gợi ý tiêu đề và danh mục bài đăng, không thay người bán ra quyết định.

## 1.2. Phạm vi V1.4
- **Phạm vi địa lý thí điểm:** Phục vụ trong **102 đơn vị hành chính cấp xã thuộc khu vực đô thị trung tâm TP.HCM** theo Nghị quyết 1685/NQ-UBTVQH15, gồm **78 Phường** (`INNER`) và **24 Xã** (`OUTER`), tên tỉnh/thành chuẩn `"Thành phố Hồ Chí Minh"`.
- **Tài khoản & vai trò:** USER có thể vừa mua vừa bán (bắt buộc xác minh cả Email OTP và SĐT OTP để giao dịch); ADMIN có tài khoản và quyền quản trị riêng; khách chưa đăng nhập chỉ xem nội dung công khai (danh mục, địa giới/phí giao hàng, tìm kiếm/chi tiết bài công khai, hồ sơ & uy tín người dùng công khai).
- **Định hướng giao dịch tập trung trong nền tảng:** Revo hướng tới việc thực hiện toàn bộ giao dịch thông qua quy trình đặt mua / yêu cầu mua, tạo đơn hàng, tạm giữ tiền (`HELD`), vận chuyển mô phỏng do ADMIN xác nhận và cơ chế bảo vệ trả hàng 48 giờ ngay trên nền tảng nhằm bảo vệ quyền lợi cả người mua lẫn người bán. Hệ thống áp dụng `ContactLeakFilter` để **chặn cứng** chia sẻ thông tin liên hệ và địa chỉ chi tiết trên tin đăng/ghi chú mua (`422`) và **tự động che thành `***`** trong tin nhắn Chat (`F03`); đồng thời che SĐT và ẩn địa chỉ giao nhận chi tiết ở phía người bán (`C04`, `C09`), ẩn địa chỉ chi tiết lấy hàng (`pickupAddressLine`) với người xem công khai (`B03`). Endpoint đóng tin `B12 (mark-sold)` chỉ giữ ở tầng API cho tình huống sản phẩm đơn chiếc không còn sẵn có trước khi phát sinh đơn và đã được bỏ khỏi giao diện ứng dụng.
- **Thanh toán & biểu phí:** Hỗ trợ 2 phương thức thanh toán: **COD mô phỏng** và **thanh toán trực tuyến qua cổng VNPay Sandbox** (hạn 15 phút cho mua ngay đúng giá `C01 ONLINE`, hạn 12 giờ cho yêu cầu trả giá được duyệt `C05 ONLINE`, tuổi thọ tối đa mỗi link VNPay là 15 phút). **Phí giao hàng** cố định theo tuyến (`15.000 / 25.000 / 35.000 VND`, cấu hình động); **phí sàn** theo bậc giá giao dịch có trần `150.000 VND`; **phí chuyển hoàn hàng khi hủy/trả = 0 VND**.
- Không giỏ hàng, không tồn kho nhiều đơn vị trên cùng bài, không người giao hàng thật, không đa cấp ADMIN, không hệ thống bồi thường tài chính bên ngoài.
- **Ngoài phạm vi V1.4:** Xóa tài khoản (FR-010), lưu bản nháp bài đăng (FR-016), kháng nghị hạn chế tài khoản (FR-058/FR-059), ngoại lệ đơn hàng độc lập (`order_exceptions` — thay bằng `delivery-failed` của ADMIN), gửi SMS qua nhà mạng thật (dùng Mailpit giả lập `sms.<phone>@revo.local`), rút tiền thật qua ngân hàng, lọc thống kê ADMIN `G04` theo ngày (chỉ `U01` của USER hỗ trợ lọc kỳ `period`), chế độ offline đầy đủ, thông báo đẩy (push notification) khi ứng dụng đóng.

## 1.3. Thuật ngữ

| Thuật ngữ | Ý nghĩa |
|---|---|
| USER | Người dùng đã có tài khoản; có thể vừa là người bán vừa là người mua |
| ADMIN | Người quản trị xử lý danh mục, kiểm duyệt, hạn chế, báo cáo/khiếu nại, giao nhận mô phỏng, phân xử trả hàng, quyết toán COD thủ công và xem thống kê/doanh thu |
| Địa giới phục vụ (`service_wards`) | Danh mục 102 phường/xã TP.HCM đang áp dụng, phân loại `unit_type` (`PHUONG`/`XA`) và `zone` (`INNER`/`OUTER`) |
| Phí giao hàng (`shipping_fee`) | Khoản phí vận chuyển cố định theo tuyến phường/xã (`15.000 / 25.000 / 35.000 VND`), cộng vào số tiền người mua thanh toán (`cod_amount`) |
| Phí sàn (`platform_fee_amount`) | Phí dịch vụ nền tảng tính trên `transaction_price` theo bậc giá (`10% / 5% / 3%`), trần tối đa `150.000 VND`, khấu trừ từ phần quyết toán cho người bán |
| Tiền thực nhận người bán (`seller_payout_amount`) | Số tiền người bán thực nhận khi quyết toán COD: `transaction_price - platform_fee_amount` |
| Tổng tiền đơn hàng (`cod_amount` / `totalAmount`) | Tổng số tiền người mua phải thanh toán (COD hoặc VNPay): `transaction_price + shipping_fee` |
| Mua ngay trực tuyến (`Instant Online Buy`) | Trường hợp `C01` chọn `paymentMethod = ONLINE` với `offeredPrice == listedPrice`: tự động chấp nhận (`ACCEPTED`) và tạo đơn `PENDING_PAYMENT` hạn 15 phút ngay lập tức |
| `ContactLeakFilter` | Bộ lọc 5 luật chống rò rỉ thông tin liên hệ ngoài hệ thống (SĐT, STK, email, link, nền tảng ngoài, địa chỉ chi tiết, tọa độ): **chặn cứng `422 CONTACT_INFO_NOT_ALLOWED`** trên tin đăng/ghi chú mua (`B07`, `B08`, `C01`) và **tự động che thành `***`** trên tin nhắn Chat (`F03`) |
| `delivered_recorded_at` | Thời điểm hệ thống ghi nhận thao tác giao hàng `D05`; là mốc chuẩn tính cửa sổ 48h trả hàng/tự hoàn thành và 72h quyết toán COD |
| Phản biện trả hàng (`D01b`) | Cửa sổ 24 giờ cho người bán phản hồi `AGREE` (đồng ý nhận lại hàng ngay) hoặc `DISPUTE` (phản biện kèm lý do và 0–5 ảnh để chuyển ADMIN phân xử) |
| VNPay Sandbox | Cổng thanh toán trực tuyến môi trường kiểm thử thu đủ `cod_amount`, tuổi thọ mỗi link tối đa 15 phút |
| `REFUND_REQUIRED` | Trạng thái giao dịch VNPay đã trừ tiền thành công (`00/00`) nhưng đơn không còn `PENDING_PAYMENT`, cần ADMIN đối soát hoàn tiền |
| `cancel_code` | Mã phân loại nguyên nhân hủy đơn (9 giá trị) dùng cho đối soát vận hành và tính chỉ số uy tín công khai |
| Chỉ số uy tín (`reputation`) | Thống kê minh bạch trên `A14`, `B03`, `C03`, `C04` gồm `fulfillmentRate` (bán) và `receiveRate` (mua) |
| Thống kê cá nhân (`U01`) | Tổng hợp tình trạng bài đăng, yêu cầu mua đang chờ, nhóm đơn hàng và dòng tiền bán/mua cá nhân theo kỳ (`ALL`, `7D`, `30D`, `THIS_MONTH`) |

---

# 2. Tổng quan hệ thống & Kiến trúc triển khai

## 2.1. Tác nhân

| Tác nhân | Quyền chính |
|---|---|
| Khách | Xem danh mục, tra cứu 102 phường/xã (L01), ước tính phí giao hàng (L02), tìm kiếm/xem bài công khai (gồm uy tín người bán trên B03), xem hồ sơ & uy tín công khai (A14) |
| USER | Đăng ký (Email OTP), xác minh SĐT (Mailpit SMS OTP `A12–A13`), đăng nhập, quản lý hồ sơ, đăng bán chi tiết 8 trường, mua ngay/trả giá (COD/VNPay), Chat thời gian thực, trả hàng/phản biện (`D01`/`D01b`), khiếu nại, báo cáo và xem thống kê cá nhân (`U01`) |
| ADMIN | Quản trị danh mục, liệt kê/tìm kiếm người dùng (`E13`), kiểm duyệt bài đăng, hạn chế/gỡ hạn chế USER, xử lý báo cáo/khiếu nại, cập nhật giao vận (`D04`/`D04b`/`D05`/`D05b`/`D06`), phân xử trả hàng (`D07–D11`), quyết toán COD thủ công (`D06b`), xem thống kê & doanh thu sàn (`G04`) |
| Hệ thống tự động | **7 Cron job** chạy trên `spring.task.scheduling.pool.size=7` (chu kỳ `60.000 ms`, keyset cursor tránh poison-pill): hết hạn thanh toán `PENDING_PAYMENT`, hết hạn yêu cầu mua, hết hạn bàn giao lấy hàng, hết hạn phản hồi người bán trả hàng (24h), hết hạn bàn giao trả hàng, tự hoàn thành đơn (48h từ `delivered_recorded_at`), tự quyết toán COD (72h từ `delivered_recorded_at`); job dọn phiên WebSocket quá hạn JWT; và thread pool `emailTaskExecutor` gửi email thanh toán bất đồng bộ sau `afterCommit()` |
| Dịch vụ ngoài | Cloudflare R2 (lưu trữ ảnh Presigned URL 15 phút & video `<30s` Presigned URL 30 phút), VNPay Sandbox (thanh toán online theo `cod_amount`), DeepSeek AI (`deepseek-flash`), Mailpit (SMTP gửi Email OTP, SMS OTP giả lập `sms.<phone>@revo.local` và email thông báo thanh toán) |

## 2.2. Kiến trúc công nghệ đã triển khai
- **Client:** Flutter (Android 10 / API 29 trở lên), hiển thị trực tiếp nội dung Chat đã che `***`, trạng thái trả hàng/chờ chuyển hoàn trên thẻ đơn hàng và bộ lọc nhanh `Chờ chuyển hoàn` phía ADMIN.
- **Backend:** Java 25 + Spring Boot 4.1.2 + Hibernate 7 + Spring Data JPA + Spring Security (JWT + kiểm tra phiên `sid` chủ động) + Jackson 3 (`tools.jackson.*`).
- **Database:** MySQL 8 (**17 bảng**, `utf8mb4_0900_as_ci`, `spring.jpa.hibernate.ddl-auto=none`, `spring.jpa.open-in-view=false`, `hibernate.default_batch_fetch_size=20`, toàn bộ múi giờ đồng bộ **UTC `+00:00`** ở JVM, JDBC, Hibernate, Jackson và MySQL).
- **Realtime & Async:** WebSocket thuần `/ws/chat` (server-push bất đồng bộ sau `afterCommit()`, không dùng STOMP) và `OrderPaymentEmailService` chạy trên bean `emailTaskExecutor` (`corePoolSize=2`, `maxPoolSize=4`, `queueCapacity=200`, best-effort sau `afterCommit()`).

## 2.3. Tham số cấu hình nghiệp vụ (`application.properties`)

| Nhóm | Property | Mặc định | Ràng buộc fail-fast khi khởi động |
|---|---|---:|---|
| Thời hạn (`OrderTimeoutConfig`) | `app.timeout.purchase-request-minutes` | `2880` (48h) | `> 0` |
| | `app.timeout.pickup-deadline-minutes` | `2880` (48h) | `> 0` |
| | `app.timeout.return-window-minutes` | `2880` (48h) | `> 0` |
| | `app.timeout.return-seller-response-minutes` | `1440` (24h) | `> 0` |
| | `app.timeout.return-handover-minutes` | `2880` (48h) | `> 0` |
| | `app.timeout.auto-complete-minutes` | `2880` (48h) | `> 0` |
| | `app.timeout.cod-settle-minutes` | `4320` (72h) | `> 0` |
| | `app.timeout.payment-minutes` | `720` (12h — C05 `ONLINE`) | `> 0` |
| | `app.timeout.instant-buy-payment-minutes` | `15` (15p — C01 mua ngay `ONLINE`) | `> 0` |
| | `app.timeout.vnpay-link-minutes` | `15` (15p — tuổi thọ tối đa link P01) | `> 0` |
| Phí giao hàng (`ShippingPricingConfig`) | `app.pricing.shipping.same-ward-vnd` | `15000` | `> 0` |
| | `app.pricing.shipping.inner-vnd` | `25000` | `> 0` |
| | `app.pricing.shipping.outer-vnd` | `35000` | `> 0` |
| Phí sàn (`PlatformFeeConfig`) | `app.pricing.platform-fee.low-threshold-vnd` | `100000` | `> 0` |
| | `app.pricing.platform-fee.high-threshold-vnd` | `1000000` | `> low-threshold-vnd` |
| | `app.pricing.platform-fee.low-rate-percent` | `10.00` | `(0, 100]`, tối đa 2 chữ số thập phân |
| | `app.pricing.platform-fee.mid-rate-percent` | `5.00` | `(0, 100]`, tối đa 2 chữ số thập phân |
| | `app.pricing.platform-fee.high-rate-percent` | `3.00` | `(0, 100]`, tối đa 2 chữ số thập phân |
| | `app.pricing.platform-fee.max-fee-vnd` | `150000` | `> 0` |
| Media Video (`MediaService`) | `spring.servlet.multipart.max-file-size` / `max-request-size` | `35MB` / `40MB` | Giới hạn ảnh giữ nguyên `3 MB` trong `MediaService` |
| | `app.media.video.max-bytes` | `31457280` (30 MB) | `> 0` |
| | `app.media.video.max-duration-seconds` | `30` (`< 30s`) | `> 0` |
| Cron & Bảo mật | `app.jobs.fixed-delay-ms` / `spring.task.scheduling.pool.size` | `60000` / `7` | — |
| | `app.cors.allowed-origin-patterns` / `app.ws.allowed-origin-patterns` | `*` / `*` | Cấu hình được qua `.env` |
| | `app.swagger.enabled` | `true` *(mặc định qua `@Value`)* | Tắt được ở môi trường production qua `application.properties` / biến môi trường |

---

# 3. Yêu cầu chức năng (FR)

## 3.1. Quản lý tài khoản, OTP SĐT, Phân quyền & Chỉ số uy tín công khai (FR-001–FR-009, A12–A14)
- **Đăng ký & Kích hoạt Email (`A01–A03`):** Đăng ký bằng **Email** và mật khẩu (8 ký tự đến 72 byte UTF-8 cho BCrypt). OTP 6 chữ số gửi qua SMTP (hiệu lực 5 phút, tối đa 5 lần sai, giãn cách 60 giây, chỉ lưu dạng băm `code_hash`). `A03` ẩn tài khoản `ADMIN` bằng `404 ACCOUNT_NOT_FOUND`.
- **Xác minh SĐT bằng OTP giả lập Mailpit (`A12–A13`, Đợt 3):**
  - Bảng `users` bổ sung cột `phone_verified TINYINT(1) NOT NULL DEFAULT 0` kèm ràng buộc `chk_users_phone_verified` (`phone_verified = 0 OR (phone IS NOT NULL AND TRIM(phone) <> '')`).
  - `SmsOtpSender` triển khai qua `MailpitSmsOtpSender`: gửi email giả lập SMS tới địa chỉ `sms.<phone-khong-dau-cong>@revo.local` trên Mailpit, tiêu đề `"Revo SMS - Xac minh so dien thoai <phone>"`, hiệu lực 5 phút, tối đa 5 lần nhập sai (persist `failed_attempts` nhờ `@Transactional(noRollbackFor = OtpAttemptException.class)`), giãn cách gửi lại 60 giây.
  - `A12 POST /api/v1/users/me/phone/send-otp` (`202 Accepted`): chỉ cho phép `USER ACTIVE` đã xác minh email (tài khoản `RESTRICTED` bị chặn `403 ACCOUNT_RESTRICTED`); kiểm tra định dạng SĐT VN (`0[0-9]{9}` hoặc `+84[0-9]{9}`), từ chối số đã xác minh của chính user (`409 PHONE_ALREADY_VERIFIED`) hoặc số đang thuộc user khác (`409 CONTACT_ALREADY_USED` với thông điệp `"Số điện thoại đã được sử dụng."`); **không ghi trước `users.phone`** để chống chiếm dụng SĐT trước khi verify.
  - `A13 POST /api/v1/users/me/phone/verify-otp` (`200 OK`): chỉ cho phép `USER ACTIVE` đã xác minh email (`RESTRICTED` bị chặn `403 ACCOUNT_RESTRICTED`); xác thực `target_otp` khớp SĐT gửi lên, mã OTP khớp `code_hash`, kiểm tra lại xung đột `CONTACT_ALREADY_USED` (`"Số điện thoại đã được sử dụng."`), đánh dấu `consumed_at` và gọi `user.verifyPhone(phone)` (`phone = ..., phone_verified = true`).
  - **Khóa sửa `phone` trực tiếp tại `A11`:** `PATCH /api/v1/users/me` bỏ `"phone"` khỏi whitelist (gửi `phone` trả `400 VALIDATION_ERROR`).
  - **Ràng buộc `hasVerifiedPhone()` (`phone != null && !blank && phoneVerified`):** Bắt buộc trên `B07`, `B08`, `B11`, `C01`, `B13` (thiếu trả `403 CONTACT_PHONE_REQUIRED`), trên `C05`, `C06` (kiểm tra `isEligible`, thiếu trả `409 PARTICIPANT_NOT_ELIGIBLE`) và khi đăng nhập bằng SĐT ở `A04` (chưa `phoneVerified` trả `401 INVALID_CREDENTIALS`).
  - **Quy tắc hiển thị `phoneVerified`:** Chỉ trả trong `AuthSessionResponse.UserInfo` (`A04`/`A05`) và `PrivateUserResponse` (`A10`/`A11`/`A13`); **tuyệt đối không** thêm vào `PublicUserProfileResponse` (`A14`), `ListingDetailResponse.SellerInfo` (`B03`), `ReceivedPurchaseRequestItem` (`C03`) hay `PurchaseRequestResponse` (`C04`).
- **Đăng nhập, Khóa tạm thời & Quản lý phiên (`A04–A09`):** Sai mật khẩu 5 lần trong 15 phút → `429 LOGIN_TEMPORARILY_LOCKED`; đổi mật khẩu (`A09`) chặn tài khoản `RESTRICTED` (`403 ACCOUNT_RESTRICTED`); đổi/đặt lại mật khẩu xóa khóa tạm thời và thu hồi toàn bộ phiên kèm ngắt WebSocket mã `1008`; `logout` thu hồi đúng `sid` và ngắt WebSocket thuộc `sid` đó bằng mã `1008` sau `afterCommit()`.
- **Hồ sơ cá nhân (`A10`, `A11`):** Cập nhật một phần `fullName`, `avatarUrl`, `addressLine`, `province`, `ward` (chỉ kiểm tra địa giới 102 phường/xã TP.HCM khi patch có `province` hoặc `ward`); chặn tài khoản `RESTRICTED` sửa hồ sơ (`403 ACCOUNT_RESTRICTED`).
- **Hồ sơ công khai & Chỉ số uy tín (`A14` — `GET /api/v1/users/{userId}/public-profile`):**
  - Chỉ công khai `USER` đã xác minh email; không lộ email, SĐT, `phoneVerified` hay địa chỉ riêng tư; trả thêm `status` và `isRestricted` để đối tác nhận biết tài khoản đang bị hạn chế.
  - Tổng hợp bằng 1 truy vấn SQL (`idx_orders_seller_status`, `idx_orders_buyer_status`):
    - `totalCompletedOrders = seller.completedSalesCount + buyer.completedPurchasesCount`.
    - **Người bán (`seller`):** `completedSalesCount` (**chỉ tính đơn `status = 'COMPLETED' AND cod_status = 'SETTLED'`**), `returnedSalesCount` (`RETURNED`), `sellerFaultCanceledCount` (`CANCELED` với `cancel_code IN ('SELLER_CANCEL_BEFORE_PICKUP', 'PICKUP_EXPIRED', 'PICKUP_FAILED')`), `fulfillmentRate` (`BigDecimal` scale 1 `HALF_UP`, `null` nếu mẫu số = 0). Thao tác đóng tin `B12 (mark-sold)` **không** cộng vào `completedSalesCount`.
    - **Người mua (`buyer`):** `completedPurchasesCount` (**chỉ tính đơn `status = 'COMPLETED' AND cod_status = 'SETTLED'`**), `deliveryFailedCount` (`DELIVERY_FAILED`), **`buyerFaultCanceledCount`** (`CANCELED` với `cancel_code IN ('BUYER_CANCEL_BEFORE_PICKUP', 'DELIVERY_FAILED', 'BUYER_CANCEL_IN_TRANSIT', 'PAYMENT_EXPIRED')` — đồng bộ 1:1 giữa `A14`, `C03`, `C04`), `receiveRate` (`BigDecimal` scale 1 `HALF_UP`, `null` nếu mẫu số = 0).
- **Tài khoản `RESTRICTED`:** Được đăng nhập, xem hồ sơ cá nhân (`A10`), xem thống kê cá nhân (`U01`), đọc/đánh dấu Chat (`F01`, `F02`, `F04`), đọc/đánh dấu Thông báo (`F05–F07`), rút yêu cầu mua (`C07`), upload `REPORT_EVIDENCE`/`REPORT_EVIDENCE_VIDEO` và tạo `ORDER_COMPLAINT` (chỉ khi là người mua của đơn), **upload `RETURN_EVIDENCE`/`RETURN_EVIDENCE_VIDEO`, tạo yêu cầu trả hàng `D01` và phản hồi trả hàng `D01b`** cho các đơn hợp lệ của mình. Bị chặn sửa hồ sơ (`A11`), đổi mật khẩu (`A09`), xác minh SĐT (`A12–A13`), đăng/sửa/xóa bài, mua mới, gửi tin nhắn Chat mới (`F03`), upload `LISTING_IMAGE`/`LISTING_VIDEO`/`CHAT_MESSAGE`, và tạo `USER_REPORT`.

## 3.2. Danh mục Địa giới TP.HCM (102 phường/xã) & Tính phí giao hàng (`L01–L02`)
- Danh mục `service_wards` gồm 78 Phường (`INNER`) và 24 Xã (`OUTER`) thuộc `"Thành phố Hồ Chí Minh"`, chuẩn hóa Unicode NFC, hỗ trợ 2 chế độ tra cứu (`requireActiveWard` cho ghi mới và `resolveWardForShipping` cho bài cũ).
- Biểu phí cố định theo tuyến: `15.000 VND` (cùng phường/xã), `25.000 VND` (nội–nội), `35.000 VND` (có ít nhất 1 đầu ngoại thành), snapshot cố định tại `C01` và sao chép sang `orders.shipping_fee`.

## 3.3. Sản phẩm, 8 trường mô tả chi tiết, Ảnh, Danh mục & Đóng tin `B12` (FR-011–FR-022, FR-060, FR-062)
- **Đăng bán (`B07`), 8 trường mô tả chi tiết & Địa chỉ lấy hàng chi tiết (Đợt 4 & Đợt 9):**
  - Ngoài `title` (≤100), `description` (≤2.000), `categoryId`, `listedPrice` (`1..100.000.000.000`), `itemCondition` (`NEW`/`USED`), 1–8 ảnh, `(province, ward)` hợp lệ TP.HCM và **`pickupAddressLine`** (địa chỉ chi tiết lấy hàng, bắt buộc ở `B07`, ≤255 ký tự, **không** qua `ContactLeakFilter`), bài đăng bổ sung **8 trường chi tiết** (không thêm `usage_duration`, `has_original_box`, `has_receipt` hay `has_accessories`):
    - `conditionGrade` (bắt buộc ở B07: `NEW` chỉ nhận `UNOPENED`; `USED` chỉ nhận `LIKE_NEW`, `GOOD`, `FAIR`, `HEAVILY_USED`)
    - `brand` (≤80 ký tự, tùy chọn, tìm kiếm được qua `q` ở `B02`)
    - `warrantyType` (`NONE`/`MANUFACTURER`/`SHOP`, mặc định `NONE`) và `warrantyUntil` (`LocalDate`, cấm đi kèm `NONE` và không được nhỏ hơn ngày UTC hiện tại)
    - `includedAccessories` (`String`, ≤500 ký tự, nullable; `null` tương ứng không có phụ kiện đi kèm)
    - `hasDefects` (bắt buộc ở B07) và `knownDefects` (≤500 ký tự: bắt buộc khi `hasDefects = true`, cấm nhập khi `hasDefects = false`)
    - `allowNegotiation` (`boolean`, mặc định `true`: nếu `false`, `C01` từ chối mọi mức giá khác `listedPrice` bằng `422 NEGOTIATION_NOT_ALLOWED`).
  - Gọi `ContactLeakFilter.validate()` kiểm tra `title`, `description`, `brand`, `includedAccessories`, `knownDefects` **trước** khi xác thực/promote ảnh R2.
- **Chỉnh sửa bài (`B08`):** Hỗ trợ patch cả 8 trường mới và `pickupAddressLine` (≤255 ký tự); phân biệt trường vắng mặt với trường gửi `null` (hoặc chuỗi rỗng) để xóa (`brand`, `warrantyUntil`, `includedAccessories`, `knownDefects`); tự động xóa `knownDefects = null` khi đổi `hasDefects → false` và `warrantyUntil = null` khi đổi `warrantyType → NONE`; áp dụng `ContactLeakFilter.validate()` trước khi promote ảnh R2.
- **Hiển thị bài đăng (`B02`, `B03`, `B04`, `B05`, `E10`):**
  - `B02` mở rộng tìm `q` trên `title`, `description` và `brand`.
  - `B02`/`B05` (`ListingCard`) và `B04` (`OwnerListingCard`) bổ sung 3 trường gọn: `conditionGrade`, `brand`, `allowNegotiation`.
  - `B03` (`ListingDetailResponse`) và `E10` (`AdminListingDetailResponse`) trả đủ 8 trường chi tiết và `pickupAddressLine` (**riêng `B03` chỉ trả `pickupAddressLine` cho chủ bài hoặc `ADMIN ACTIVE`, ẩn với người xem công khai**); `B03` bổ sung `myPendingPurchaseRequestId` (ID yêu cầu mua `PENDING` còn hạn của người xem hiện tại trên bài `AVAILABLE`, nếu có) và mở rộng `SellerInfo` thêm `joinedAt`, `reputation` (`SellerReputation` — không chứa `phoneVerified`), `status` và `isRestricted`.
- **Đóng tin `B12 POST /api/v1/listings/{listingId}/mark-sold`:**
  - Endpoint Backend vẫn được duy trì cho tình huống sản phẩm đơn chiếc không còn sẵn có trước khi phát sinh đơn trên Revo (không cộng `completedSalesCount`, bị khóa `409 ACTIVE_ORDER_EXISTS` khi có đơn đang xử lý, chuyển yêu cầu `PENDING` còn hạn sang `ENDED`); trên giao diện ứng dụng Flutter đã ẩn/gỡ bỏ nút thao tác "Đóng tin".
- **Ảnh & Video R2 (`B06`, `B06b`):**
  - Ảnh (`B06 POST /media/images`, ≤3 MB, Presigned URL 15 phút): `LISTING_IMAGE` và `CHAT_MESSAGE` chỉ dành cho `USER ACTIVE`; `REPORT_EVIDENCE` và **`RETURN_EVIDENCE`** cho phép cả `USER ACTIVE` và `USER RESTRICTED`.
  - Video (`B06b POST /media/videos`, ≤30 MB, thời lượng **`< 30 giây`**, MP4/MOV/WebM kiểm tra magic bytes & metadata thuần Java, Presigned URL 30 phút): `LISTING_VIDEO` chỉ dành cho `USER ACTIVE`; `RETURN_EVIDENCE_VIDEO` và `REPORT_EVIDENCE_VIDEO` cho phép cả `USER ACTIVE` và `USER RESTRICTED`. **Chat không hỗ trợ gửi video**; `B07`/`B08` cho phép đính kèm/thay/gỡ 0–1 video trên bài đăng (`B03` & `E10` trả `videoUrl`), `B13` không gửi video lên DeepSeek.

## 3.4. Bộ lọc chống rò rỉ liên hệ & địa chỉ (`ContactLeakFilter`, Đợt 2 & Đợt 9)
- Áp dụng trên 4 điểm đầu vào nội dung tự do theo **2 chế độ xử lý**:
  - **Chế độ che tự động (`mask` → thay đoạn vi phạm thành `***`, không chặn gửi):** áp dụng trên **Chat `F03`** (`textContent`, chạy trước khi kiểm tra idempotency `clientMessageId` để retry nhất quán, sau đó lưu DB và đẩy qua WebSocket nội dung đã che `***`).
  - **Chế độ chặn cứng (`validate` → `422 CONTACT_INFO_NOT_ALLOWED`):** áp dụng trên **Bài đăng `B07` & `B08`** (`title`, `description`, `brand`, `includedAccessories`, `knownDefects` trước khi promote ảnh/video R2) và **Ghi chú yêu cầu mua `C01`** (`note`).
  - **Tuyệt đối không** áp dụng trên `E01` (báo cáo), `D01`/`D01b` (tranh chấp trả hàng) hay các trường địa chỉ/SĐT giao nhận chính thức (`A11`, `B07`/`B08` `pickupAddressLine`, `C01` `deliveryContact`).
- Tiền xử lý trên bản sao chuỗi (giữ nguyên chuỗi gốc, ánh xạ chỉ số ký tự 1:1 cho chế độ `mask`): `Normalizer.NFKC`, xóa ký tự tàng hình `[\u200B-\u200D\uFEFF\u00AD]`, tạo `normalized` (chữ thường, gom khoảng trắng) và `asciiFolded` (NFD bỏ dấu + `đ → d`).
- 5 luật phát hiện (dùng chung cho cả `validate` và `mask`):
  1. **Luật 1:** Chuỗi từ 7 chữ số trở lên (`(?:\d[\s.\-_/+()]*){7,}`) bắt SĐT, STK ngân hàng.
  2. **Luật 2:** Số đọc bằng chữ tiếng Việt hoặc trộn chữ–số ≥ 7 chữ số liên tiếp (`khong`, `ko`, `o`, `mot`..`chin`).
  3. **Luật 3:** Email (chuẩn và dạng lách `a cong`/`[at]`/`(at)`), URL (`http(s)://`, `www.`) và tên miền trần (`.com`, `.vn`, `.me`, `.net`, `.org`, `.io`, `.ly`, `.gg`, `.co`, `.info`, `.xyz`).
  4. **Luật 4:** Blocklist nền tảng & thanh toán ngoài (`zalo`, `zl`, `tele`, `telegram`, `fb`, `facebook`, `messenger`, `insta`, `instagram`, `tiktok`, `viber`, `whatsapp`, `line`, `sdt`, `so dien thoai`, `stk`, `so tai khoan`, `momo`, `zalopay`, `ck rieng`, `chuyen khoan rieng`, `giao dich ngoai`, `coc truoc`); **không** chặn `"chuyen khoan"` đứng một mình hay `"vnpay"`.
  5. **Luật 5 (5a + 5b, không thêm 5c):** (5a) Từ khóa địa chỉ (`so nha`, `dia chi`, `hem`, `ngo`, `ngach`, `duong`, `chung cu`, `can ho`, `toa`, `lau`, `tang`, `block`, `lo`, `kdc`, `khu dan cu`) đi kèm cụm số trong cùng mệnh đề cách 0..2 từ; (5b) Hẻm nhiều xuyệt ≥ 3 đoạn số (loại trừ ngày hợp lệ `dd/mm/yyyy`, không chặn 2 đoạn như `9/10`, `8/256`) và tọa độ GPS.

## 3.5. Yêu cầu mua, Mua ngay `ONLINE`, Bảo vệ liên hệ, Phí giao hàng & Phí sàn (`C01–C07`)
- **Ràng buộc giá & Mua ngay tại `C01` (Đợt 4 & Đợt 6):**
  - Chặn `offeredPrice > listedPrice` trên cả `COD` và `ONLINE` → `422 OFFERED_PRICE_EXCEEDS_LISTED_PRICE`.
  - Nếu `listing.allowNegotiation == false` và `offeredPrice != listedPrice` → `422 NEGOTIATION_NOT_ALLOWED`.
  - **Nhánh trả giá / COD (`paymentMethod == COD` với mọi giá `<= listedPrice`, hoặc `ONLINE` với `offeredPrice < listedPrice`):** Tạo `PurchaseRequest(PENDING)` như chuẩn cũ, chờ người bán duyệt `C05`.
  - **Nhánh Mua ngay trực tuyến (`paymentMethod == ONLINE && offeredPrice == listedPrice`):**
    - Nếu chính người mua đã có yêu cầu `PENDING` trên bài này → tự động rút về `ENDED` (`endPendingForBuyerOnListing`).
    - Tự động chấp nhận (`PurchaseRequest.ACCEPTED`), chuyển bài sang `IN_TRANSACTION`, tính `PlatformFeeBreakdown` và tạo ngay `Order` (`PENDING_PAYMENT`) với hạn thanh toán **15 phút** (`instant-buy-payment-minutes`).
    - **Hoãn từ chối yêu cầu khác:** Không gọi `rejectOtherPending` ngay tại `C01`; giữ nguyên các yêu cầu `PENDING` của người mua khác (tạm khóa `canAccept = false` ở `C03`/`C04`, vẫn rút được qua `C07`). Nếu đơn mua ngay hủy hoặc quá hạn 15 phút, bài về `AVAILABLE` và các yêu cầu `PENDING` khác tự động mở khóa lại; chỉ chuyển `REJECTED` kèm thông báo khi VNPay `00/00` thành công.
    - Gửi thông báo trong app `INSTANT_BUY_ORDER_CREATED` cho người bán và đặt lịch gửi email chờ thanh toán bất đồng bộ sau commit cho cả hai bên.
- **Chấp nhận yêu cầu mua (`C05`):**
  - Tạo đơn với `timeoutConfig.getPaymentMinutes()` (**12 giờ = 720 phút** cho đơn `ONLINE`), giữ nguyên hành vi từ chối ngay các yêu cầu `PENDING` khác trên bài, và đặt lịch gửi email chờ thanh toán 12 giờ cho hai bên nếu là đơn `ONLINE`.
- **Che liên hệ & Nhúng uy tín/phí sàn (`C03`, `C04`, Đợt 1 & Đợt 4):**
  - Phía người bán ở `C04` chỉ nhận `recipientPhone` đã che (`09******78` / `+84******78`) và `deliveryAddressLine = null` (buyer nhận đầy đủ).
  - `C03` (truy vấn lô chống N+1) và `C04` (chỉ góc nhìn seller, `@JsonInclude(NON_NULL)`) bổ sung `buyerReputation`, `estimatedPlatformFeeAmount` và `estimatedSellerPayoutAmount`.
- **Biểu phí sàn (`PlatformFeeService`):** `<100k: 10%`, `100k..1M: 5%`, `>1M: 3%` (`HALF_UP`, trần `150.000 VND`), giữ nguyên bất biến `codAmount == sellerPayoutAmount + platformFeeAmount + shippingFee`.

## 3.6. Đơn hàng, Thanh toán VNPay 15p/12h, Email Async, Giao nhận & Hủy (`C08–C11`, `P01–P03`, `D03–D06`)
- **Thanh toán VNPay Sandbox (`P01–P03`, Đợt 6):**
  - `P01`: Kiểm tra đơn `ONLINE`, `PENDING_PAYMENT`, `!listing.isAdminHidden()`, cả `buyer` và `seller` `ACTIVE`, còn >1 giây trước `order.paymentExpiresAt`. **Tách tuổi thọ link thanh toán:** `txExpiresAtUtc = min(order.paymentExpiresAt, now + vnpayLinkMinutes)` (tối đa **15 phút** cho mỗi link, giúp người mua tạo lại link mới trong suốt cửa sổ 12 giờ của đơn `C05`).
  - `P02` / `P03`: Khóa **`Order → PaymentTransaction`**. Khi `00/00` và đơn còn `PENDING_PAYMENT`: cập nhật `SUCCESS` + `PENDING_PICKUP` + `HELD`, tiếp tục khóa **`ProductListing`** (đúng thứ tự `Order → Listing`) để chốt hết hạn và chuyển toàn bộ yêu cầu `PENDING` còn lại sang `REJECTED` kèm thông báo `"Yêu cầu mua của bạn đã bị từ chối vì sản phẩm đã được thanh toán."`, sau đó gửi email xác nhận thanh toán thành công bất đồng bộ sau commit. Khi `00/00` muộn/trùng (`REFUND_REQUIRED`): ghi cảnh báo, thông báo buyer & ADMIN, và đặt lịch gửi email cảnh báo hoàn tiền cho buyer.
- **Dịch vụ Email thanh toán bất đồng bộ (`OrderPaymentEmailService`, Đợt 6):**
  - Trích xuất snapshot dữ liệu thuần ngay trong transaction (tránh `LazyInitializationException`), chỉ đẩy tác vụ sang `emailTaskExecutor` bên trong `TransactionSynchronization.afterCommit()`, và nuốt mọi lỗi SMTP (best-effort) để không bao giờ rollback giao dịch thanh toán hay chặn luồng HTTP.
  - Phủ đủ 5 mốc: (1) Đơn chờ thanh toán (`C01` mua ngay & `C05` `ONLINE`), (2) Thanh toán VNPay `00/00` thành công, (3) Hết hạn thanh toán (`PaymentExpirationService`), (4) Hoàn tiền đơn `ONLINE` đã `HELD` bị hủy (`OrderService.cancelOrder`, `PickupExpirationService`, `AdminPickupService.markPickupFailed`, `AdminReturnShippingService.complete`, `ListingTransactionEffectService.applyLocked`, `AdminRestrictionService.executeRestrictionLocked`), và (5) Thanh toán muộn `REFUND_REQUIRED`.
- **Bảo vệ liên hệ, cờ `canPay`/`canCancel`, Khóa hủy `PENDING_PAYMENT` & Bộ lọc `Chờ chuyển hoàn` (`C08–C10`, `D03`, Đợt 1, 6 & 9):**
  - `C08` (`OrderCardResponse`) trả thêm `returnRequestId`, `returnStatus` và `hasCancellationPending` để hiển thị trực tiếp trạng thái trả hàng và `"Chờ chuyển hoàn"` trên danh sách đơn.
  - `C09` che `recipientPhone` và đặt `deliveryAddressLine = null` khi người xem là `SELLER` (`BUYER` và `ADMIN` xem đầy đủ).
  - `canPay` trên `C08`/`C09` phòng thủ thêm `!listing.isAdminHidden() && buyer ACTIVE && seller ACTIVE`; `canCancel` khi `PENDING_PAYMENT` chỉ `true` với `BUYER`; người bán gọi `C10` trên đơn `PENDING_PAYMENT` bị chặn `403 SELLER_CANNOT_CANCEL_PENDING_PAYMENT`.
  - `D03` (`GET /api/v1/admin/orders`) hỗ trợ thêm giá trị lọc `status=CANCEL_PENDING` để ADMIN lọc trực tiếp các đơn `IN_TRANSIT` đang có sự kiện `CANCEL_REQUESTED` chờ xác nhận chuyển hoàn (`D06`).
- **Bảo vệ cửa sổ 48h/72h tại `D05` (Đợt 1):**
  - `Order.recordDelivered(actualAt, recordedAt)` ghi `delivered_at = actualAt` và `delivered_recorded_at = recordedAt`.
  - `Order.getReturnWindowBaseTime()` ưu tiên `deliveredRecordedAt` (fallback `deliveredAt` cho dữ liệu cũ), áp dụng đồng bộ trên `C09`, `D01`, `AutoCompletionService`, `CodSettlementService` và truy vấn SQL `COALESCE(o.delivered_recorded_at, o.delivered_at) <= :cutoff`.
- **Mã lý do hủy `orders.cancel_code`:** Giữ nguyên 9 giá trị (trong đó `BUYER_CANCEL_BEFORE_PICKUP` nay được tính vào `buyerFaultCanceledCount`).

## 3.7. Trả hàng có Phản biện Người bán (`D01`, `D01b`, `D07–D11`) & Quyết toán COD Thủ công (`D06b`)
- **Trạng thái trả hàng (`ReturnStatus` — 7 giá trị, Đợt 5):** `PENDING_SELLER_RESPONSE` → `PENDING` / `AWAITING_HANDOVER` → `RETURNING` → `RETURNED` / `REJECTED` / `HANDOVER_EXPIRED`.
- **Tạo yêu cầu trả hàng (`D01`):**
  - Cho phép buyer đã xác minh email (kể cả **`USER RESTRICTED`**) trong cửa sổ 48h tính từ `order.getReturnWindowBaseTime()`.
  - Yêu cầu có **ít nhất 1 ảnh (`0–5` `RETURN_EVIDENCE`) HOẶC 1 video (`0–1` `RETURN_EVIDENCE_VIDEO`, `<30s`)**; thiếu cả hai trả `422 INVALID_RETURN_EVIDENCE`.
  - Khởi tạo ở trạng thái **`PENDING_SELLER_RESPONSE`** với `seller_response_deadline = now + return-seller-response-minutes` (24 giờ). Chỉ gửi thông báo `RETURN_REQUEST_RECEIVED` cho **người bán** (chưa thông báo ADMIN).
  - Khi yêu cầu đang ở `PENDING_SELLER_RESPONSE`: `AutoCompletionService`, `CodSettlementService`, `C11` (`ORDER_HAS_ACTIVE_RETURN`), `D06b` (`ORDER_HAS_ACTIVE_RETURN`) và `ListingRepository.countUnfinishedReturns` đều coi là trả hàng đang mở; ADMIN gọi `D08`/`D09` trước khi hết 24h bị chặn `409 RETURN_AWAITING_SELLER_RESPONSE`.
- **Phản hồi / Phản biện của người bán (`D01b` — `POST /api/v1/orders/{orderId}/returns/seller-response`):**
  - Cho phép cả seller `ACTIVE` và `RESTRICTED` đã xác minh email (người ngoài đơn trả `404`, buyer trả `403`); khóa **`Order → ReturnRequest`**; idempotent khi gửi lại đúng payload.
  - **`AGREE`:** Không nhận ảnh hoặc video (`evidenceImages` phải null/rỗng và `evidenceVideoUploadToken` phải null/rỗng), ghi chú tùy chọn; chuyển thẳng sang `AWAITING_HANDOVER` (`processed_by = NULL`, `return_deadline = now + 48h`), nối `RETURN_SELLER_AGREED`, gửi `RETURN_SELLER_AGREED` cho buyer. `ReturnRequest.getApprovalTime()` (`processedAt != null ? processedAt : sellerRespondedAt`) bảo đảm `D10 handover` và `ReturnHandoverExpirationService` hoạt động chuẩn dù `processedAt == null`.
  - **`DISPUTE`:** Bắt buộc `response` (1–2.000 ký tự) + tùy chọn 0–5 ảnh `RETURN_EVIDENCE` và 0–1 video `RETURN_EVIDENCE_VIDEO`; chuyển sang `PENDING`, nối `RETURN_SELLER_DISPUTED`, gửi `RETURN_SELLER_DISPUTED` cho buyer và `RETURN_REQUEST_RECEIVED` cho mọi `ADMIN ACTIVE`.
- **Quá hạn 24h phản hồi người bán:**
  - Cron job thứ 7 `ReturnSellerResponseExpirationJob` (pool size 7, keyset cursor) tự chuyển `PENDING_SELLER_RESPONSE → PENDING`, nối `RETURN_SELLER_RESPONSE_EXPIRED` (`SYSTEM`), thông báo buyer, seller và mọi `ADMIN ACTIVE`.
  - Hỗ trợ **lazy-escalate** ngay trong `D08`/`D09` nếu ADMIN thao tác sau mốc `sellerResponseDeadline` trước khi Cron kịp quét.
  - Danh sách `D07` ưu tiên `PENDING` (0 — cần ADMIN xử lý ngay) lên trước `PENDING_SELLER_RESPONSE` (1).
- **Quyết toán COD thủ công (`D06b` — `POST /api/v1/admin/orders/{orderId}/settle-cod`, Đợt 5):**
  - Cho phép `ADMIN ACTIVE` quyết toán sớm cho đơn đã **`COMPLETED`** và `cod_status = HELD` mà không phải đợi đủ 72h (kể cả đơn từng có yêu cầu trả hàng đã `REJECTED` hoặc `HANDOVER_EXPIRED`).
  - Từ chối đơn còn `DELIVERED` hoặc trạng thái khác (`409 ORDER_NOT_SETTLABLE`) và đơn có trả hàng đang mở (`409 ORDER_HAS_ACTIVE_RETURN`); kiểm tra đầy đủ bất biến kế toán; idempotent `200 OK`; nối sự kiện `COD_SETTLED` với `actor_type = 'ADMIN'` và gửi thông báo `COD_SETTLED` cho seller.
  - Bổ sung cờ `canSettleCod` trên `D03` (`AdminOrderItem`) và `C09` (`OrderDetailResponse`, luôn `false` với Buyer/Seller).

## 3.8. Báo cáo, Khiếu nại, Hạn chế, Kiểm duyệt, Chat, Thông báo & AI
- Giữ nguyên cơ chế V1.3, bổ sung các cập nhật của V1.4:
  - `E01` (`ORDER_COMPLAINT`): **chỉ người mua (`buyer`)** của đơn hàng mới được tạo khiếu nại đơn hàng; người bán (`seller`) gửi `ORDER_COMPLAINT` bị từ chối với `403 FORBIDDEN`.
  - `F03` tự động che các đoạn vi phạm `ContactLeakFilter` thành `***` trước khi kiểm tra idempotency `clientMessageId`, lưu DB và phát WebSocket (không trả `422` và không hiện banner báo lỗi trên màn Chat).
  - `E10` trả đủ 8 trường chi tiết bài đăng, `pickupAddressLine` và `videoUrl`.
  - **`B13 POST /api/v1/ai/listing-suggestions`:** Mở rộng gợi ý đồng bộ đủ 12 trường bài đăng (`suggestedTitle`, `suggestedCategory`, `listedPrice`, `itemCondition`, `conditionGrade`, `brand`, `warrantyType`, `warrantyUntil`, `includedAccessories`, `hasDefects`, `knownDefects`, `allowNegotiation`) + `warnings`; timeout gọi DeepSeek `15s`, truyền ngày hiện tại GMT+7 vào prompt; hậu kiểm bằng `ContactLeakFilter` và toàn bộ quy tắc tương thích chéo của `B07` theo cơ chế hạ lỗi mềm (`null` + `warnings`, không làm hỏng toàn bộ kết quả bằng `503` trừ khi lỗi HTTP/JSON/thiếu `title`).
  - **`E13 GET /api/v1/admin/users`:** Liệt kê và tìm kiếm toàn bộ tài khoản phục vụ ADMIN kiểm duyệt (tìm từ khóa `q` trên `fullName`/`email`/`phone`/ID chính xác, lọc theo `status`, `role`, `emailVerified`, `phoneVerified`, `hasPendingReports`, phân trang tối đa 100 bản ghi/trang); nạp theo lô hạn chế đang hiệu lực (`activeRestriction`), thống kê báo cáo/hạn chế/tin đăng (`moderation`) chống N+1, và trả 2 cờ thao tác `canRestrict`/`canReleaseRestriction` khớp 1:1 quy tắc `E07`/`E08` (tuyệt đối không lộ `passwordHash`).
  - Thông báo trong ứng dụng mở rộng lên **28 loại `NotificationType`** (bổ sung `RETURN_SELLER_AGREED`, `RETURN_SELLER_DISPUTED`, `RETURN_SELLER_RESPONSE_EXPIRED`, `INSTANT_BUY_ORDER_CREATED`).

## 3.9. Thống kê & Doanh thu ADMIN (`G04`) và Thống kê Cá nhân Người dùng (`U01`, Đợt 7)
- **Thống kê ADMIN (`G04` — `GET /api/v1/admin/statistics`):** Giữ nguyên toàn thời gian, từ chối mọi query param (`400 UNSUPPORTED_STATISTICS_FILTER`), đảm bảo các bất biến doanh thu `recognized` / `pendingSettlement` / `refunded`.
- **Thống kê cá nhân USER (`U01` — `GET /api/v1/users/me/statistics`, Đợt 7):**
  - Dành riêng cho tài khoản `USER` đã xác minh email (cho phép cả `ACTIVE` và `RESTRICTED`; chặn `ADMIN` với `403 FORBIDDEN`; chặn chưa đăng nhập với `401 UNAUTHORIZED`).
  - Hỗ trợ query `period` (mặc định `ALL`, không phân biệt hoa/thường): `ALL`, `7D`, `30D`, `THIS_MONTH` (ngày 01 lúc `00:00:00.000` UTC tháng hiện tại); giá trị khác trả `400 INVALID_FILTER`.
  - Thực thi trong 1 transaction `@Transactional(readOnly = true)` bằng **đúng 3 truy vấn SQL tổng hợp** (`UserStatisticsRepository`, không nạp Entity, không N+1):
    - **Ảnh chụp hiện tại (không cắt theo `period`):** `selling.listings` (các bài `is_deleted = 0` phân theo `available`, `inTransaction`, `hidden`, `sold`), `selling.pendingReceivedRequests` và `buying.pendingSentRequests` (chỉ đếm `PENDING` còn hạn `expires_at >= now`).
    - **Theo kỳ `period` (`created_at >= fromAt`):** `selling.orders` & `selling.finance` (`settledPayoutVnd` và `totalPlatformFeeVnd` trên đơn `SETTLED`, `pendingPayoutVnd` trên đơn `HELD`, `completedGmvVnd` trên đơn `COMPLETED`); `buying.orders` & `buying.finance` (`completedSpentVnd` tổng `cod_amount` đơn `COMPLETED`, `heldAmountVnd` tổng `cod_amount` đơn `HELD`, `refundedAmountVnd` tổng `cod_amount` đơn `REFUNDED`).
    - Không lặp lại `fulfillmentRate`/`receiveRate` (đã cung cấp trên `A14`); tài khoản mới trả toàn bộ số `0`.

---

# 4. Quy tắc nghiệp vụ tổng hợp (BR)

| Mã | Quy tắc |
|---|---|
| BR-01 | Chỉ phục vụ giao dịch trong **102 phường/xã TP.HCM** (`service_wards` active); chuẩn hóa NFC và trả `422 LOCATION_NOT_SUPPORTED` nếu ngoài phạm vi |
| BR-02 | Phí giao hàng cố định theo tuyến (`15.000 / 25.000 / 35.000 VND`), snapshot tại `C01` và cố định trên `Order` |
| BR-03 | Giá đề xuất `C01` không được vượt quá giá niêm yết (`422 OFFERED_PRICE_EXCEEDS_LISTED_PRICE`); bài `allowNegotiation = false` chỉ chấp nhận đúng giá niêm yết (`422 NEGOTIATION_NOT_ALLOWED`). Phí sàn tính theo bậc giá (`10% / 5% / 3%`, `HALF_UP`, trần `150.000 VND`) trên `transaction_price`; tổng thanh toán `cod_amount = transaction_price + shipping_fee` |
| BR-04 | Bảo toàn bất biến kế toán trên mọi đơn: `seller_payout_amount + platform_fee_amount == transaction_price` và `cod_amount == seller_payout_amount + platform_fee_amount + shipping_fee` |
| BR-05 | Bắt buộc xác minh cả Email OTP (`A02`) và SĐT OTP (`A12–A13`, `phone_verified = 1`) mới được thực hiện các giao dịch mua bán (`B07`, `B08`, `B11`, `C01`, `C05`, `C06`, `B13`) hoặc đăng nhập bằng SĐT (`A04`) |
| BR-06 | `ContactLeakFilter` áp dụng 5 luật chống rò rỉ SĐT/STK, số đọc bằng chữ, email/link/tên miền, nền tảng & thanh toán ngoài, địa chỉ chi tiết/GPS: **chặn cứng `422 CONTACT_INFO_NOT_ALLOWED`** tại `B07`, `B08`, `C01` (`note`) và **tự động che thành `***`** tại Chat `F03`; phía người bán ở `C04`/`C09` chỉ thấy SĐT đã che và `deliveryAddressLine = null`; địa chỉ lấy hàng `pickupAddressLine` trên `B03` chỉ hiển thị cho chủ bài và ADMIN |
| BR-07 | Mua ngay trực tuyến (`C01` `ONLINE` & `offeredPrice == listedPrice`) auto-accept tạo đơn `PENDING_PAYMENT` hạn 15 phút và **giữ nguyên** các yêu cầu `PENDING` của người mua khác cho tới khi VNPay `00/00` thành công; đơn `C05 ONLINE` trả giá có hạn 12 giờ; mỗi link VNPay `P01` có tuổi thọ tối đa 15 phút; khóa người bán hủy đơn lúc `PENDING_PAYMENT` (`403 SELLER_CANNOT_CANCEL_PENDING_PAYMENT`) |
| BR-08 | Toàn bộ 10 mốc timeout quản lý tập trung tại `OrderTimeoutConfig`; mọi thông báo dùng `formatDuration()`. Cửa sổ 48h trả hàng/tự hoàn thành và 72h quyết toán COD luôn tính từ `delivered_recorded_at` (fallback `delivered_at`) |
| BR-09 | Yêu cầu trả hàng `D01` (mở cho cả `USER RESTRICTED`) khởi tạo ở `PENDING_SELLER_RESPONSE` với hạn 24h để người bán `AGREE` (sang thẳng `AWAITING_HANDOVER`) hoặc `DISPUTE` (chuyển `PENDING` cho ADMIN); quá 24h tự động nâng cấp lên ADMIN qua Cron thứ 7 hoặc lazy-escalate ở `D08/D09` |
| BR-10 | Quyết toán COD (`SETTLED`) thực hiện tự động sau 72h (`CodSettlementJob`) hoặc thủ công bởi ADMIN qua `D06b` chỉ khi đơn đã `COMPLETED`, `HELD` và không có yêu cầu trả hàng đang mở; không đồng thời `SETTLED` và `REFUNDED` |
| BR-11 | Chỉ số uy tín `A14`/`B03`/`C03`/`C04` chỉ cộng `completedSalesCount` và `completedPurchasesCount` khi đơn **`COMPLETED` VÀ `SETTLED`**; tính lỗi về đúng bên gây hủy (`sellerFault`: `SELLER_CANCEL_BEFORE_PICKUP`, `PICKUP_EXPIRED`, `PICKUP_FAILED` + `RETURNED`; `buyerFault`: `BUYER_CANCEL_BEFORE_PICKUP`, `DELIVERY_FAILED`, `BUYER_CANCEL_IN_TRANSIT`, `PAYMENT_EXPIRED`); đóng tin `B12` không cộng vào `completedSalesCount` |
| BR-12 | Đơn `ONLINE` đã `HELD` bị hủy ở bất kỳ nhánh nào đều chuyển `REFUNDED`, ghi `COD_REFUNDED`, thông báo trong app và gửi email hoàn tiền bất đồng bộ sau `afterCommit()`; lỗi SMTP tuyệt đối không làm rollback giao dịch nghiệp vụ |
| BR-13 | Mọi thao tác ghi đa bảng tuân thủ thứ tự khóa nhất quán (`User[S] → Listing[X]` ở C01; `Order → Listing` ở hủy/kiểm duyệt/hạn chế/VNPay; `Order → ReturnRequest` ở D01b/D08–D11/Cron; `Order → PaymentTransaction` ở VNPay; `min(userId) → max(userId)` ở Chat) và dùng `READ_COMMITTED` ở luồng ghi nhạy cảm |
| BR-14 | Toàn bộ hệ thống đồng bộ múi giờ UTC `+00:00` (ISO-8601 đuôi `Z`); chỉ quy đổi sang `Asia/Ho_Chi_Minh` khi tạo tham số thời gian gửi sang cổng VNPay và khi hiển thị bổ sung giờ VN trong nội dung email thanh toán |

---

# 5. Yêu cầu phi chức năng (NFR)

- **NFR-001 (Bảo mật):** HTTPS/TLS, mật khẩu/OTP/refresh token lưu dạng băm; kiểm tra quyền, `emailVerified`, `phoneVerified` (theo luồng), trạng thái tài khoản và phiên `sid` tại backend; trả `404` khi người ngoài truy cập tài nguyên riêng tư; che SĐT & ẩn địa chỉ giao hàng phía người bán (`C04`, `C09`); chống rò rỉ liên hệ (`ContactLeakFilter`); ảnh riêng tư cấp qua Presigned URL 15 phút trên R2; ngắt WebSocket mã `1008` sau `afterCommit()`; `DispatcherType.ERROR` qua `GlobalExceptionHandler` gắn `X-Request-ID`.
- **NFR-002 (Hiệu suất & Ổn định):** API thông thường ≤2 giây, tìm kiếm/Chat ≤3 giây, AI ≤15 giây; 7 Cron job chạy song song trên pool 7 luồng với keyset cursor; gửi email thanh toán tách hoàn toàn khỏi request thread bằng `emailTaskExecutor` sau `afterCommit()` (best-effort, nuốt lỗi SMTP); chống N+1 bằng `@EntityGraph`, `default_batch_fetch_size=20` và truy vấn lô (`C03`, `E09`, `U01`, `G04`, `A14`).
- **NFR-003 (Idempotency & Realtime):** Các thao tác quan trọng (accept, reject, withdraw, mark-sold, hide/unhide, resolve report, D01b seller-response, D06b settle-cod, D04/D04b/D05/D05b/D06/D08–D11, gửi tin Chat theo `clientMessageId`, VNPay callback IPN/Return) đều đảm bảo idempotent; sự kiện WebSocket và email thanh toán chỉ phát sau `afterCommit()`.
- **NFR-004 (Khả năng sử dụng):** Ngôn ngữ tiếng Việt nhất quán, đối chiếu 1:1 **181 mã `ErrorCode`** kèm `requestId` và **28 loại `NotificationType`**.
- **NFR-005 (Toàn vẹn dữ liệu):** Kết hợp ràng buộc tầng MySQL 8 (FK, UNIQUE, generated columns, CHECK) với khóa bi quan và mức cô lập `READ_COMMITTED`.
- **NFR-006 (Tương thích):** Hỗ trợ Android 10 (API 29) trở lên; cung cấp OpenAPI/Swagger UI và bộ đặc tả V1.4 đồng bộ 1:1 với mã nguồn.

---

# 6. Phụ lục A — Mô hình dữ liệu 17 bảng (MySQL 8 hiện hành — V1.4)

| STT | Bảng | Các cột chính & Ràng buộc / Index nổi bật |
|---:|---|---|
| 1 | `users` | `id`, `role`, `full_name`, `email` (`uq_users_email`), `phone` (`uq_users_phone`), `password_hash`, `avatar_url`, `status`, `email_verified`, **`phone_verified`** *(mới V1.4)*, `address_line`, `province`, `ward`, `login_failed_at`, `login_locked_until`, `created_at`, `updated_at`; `chk_users_contact`, `chk_users_role`, `chk_users_status`, **`chk_users_phone_verified`** |
| 2 | `service_wards` | `id`, `code` (`uq_service_wards_code`), `province`, `name` (`uq_service_wards_province_name`), `unit_type` (`PHUONG`/`XA`), `zone` (`INNER`/`OUTER`), `is_active`, `created_at`, `updated_at`; `idx_service_wards_active_zone` |
| 3 | `categories` | `id`, `name` (`uq_categories_name`), `status` (`ACTIVE`/`INACTIVE`), `created_at`, `updated_at` |
| 4 | `product_listings` | `id`, `seller_id`, `category_id`, `title`, `description`, `listed_price`, `item_condition`, **`condition_grade`**, **`brand`**, **`warranty_type`**, **`warranty_until`**, **`included_accessories`**, **`has_defects`**, **`known_defects`**, **`allow_negotiation`**, **`video_url`** *(mới Đợt 8, `idx_listings_video_url`)*, `province`, `ward`, **`pickup_address_line`** *(mới Đợt 9, `VARCHAR(255)`)*, `status`, `hidden_reason_type`, `is_admin_hidden`, `is_deleted`, `created_at`, `updated_at`; **`chk_listings_condition_grade`**, **`chk_listings_warranty`**, **`chk_listings_defects`** |
| 5 | `listing_images` | `id`, `listing_id`, `image_url`, `sort_order` (1–8, `uq_images_listing_order`), `created_at` |
| 6 | `listing_moderations` | `id`, `listing_id`, `admin_id`, `action` (`HIDE`/`UNHIDE`), `reason`, `created_at` |
| 7 | `purchase_requests` | `id`, `listing_id`, `buyer_id`, `offered_price`, `shipping_fee`, `payment_method` (`COD`/`ONLINE`), 5 cột giao nhận, `note`, `status`, `created_at`, `responded_at`, `expires_at`, generated column `pending_buyer_id`; `uq_request_pending_buyer` |
| 8 | `orders` | `id`, `purchase_request_id` (`uq_orders_request`), `listing_id`, `buyer_id`, `seller_id`, `transaction_price`, `shipping_fee`, `platform_fee_rate`, `platform_fee_amount`, `seller_payout_amount`, `cod_amount`, `payment_method`, `payment_expires_at`, 5 cột giao nhận cố định, `status`, `cod_status`, `picked_up_at`, `delivered_at`, **`delivered_recorded_at`** *(mới V1.4, `chk_orders_delivered_recorded_at`)*, `completed_at`, `canceled_by`, `cancel_code` (9 giá trị), `cancel_reason`, `canceled_at`, `cod_collected_at`, `cod_settled_at`, `cod_refunded_at`, `shipping_history` (JSON), generated column `active_listing_id`; `uq_orders_active_listing`, `idx_orders_seller_status`, `idx_orders_buyer_status` |
| 9 | `payment_transactions` | `id`, `order_id`, `txn_ref` (`uq_payment_transactions_txn_ref`), `provider`, `amount`, `status` (`PENDING`/`SUCCESS`/`FAILED`/`EXPIRED`/`REFUND_REQUIRED`), `gateway_txn_no`, `gateway_response_code`, `expires_at`, `paid_at`, `created_at`, `updated_at`; `uq_payment_transactions_success_order` |
| 10 | `return_requests` | `id`, `order_id` (`uq_returns_order`), `buyer_id`, `reason`, `evidence_images` (JSON), **`evidence_video_url`** *(mới Đợt 8)*, `status` (7 giá trị, mặc định `PENDING_SELLER_RESPONSE`), **`seller_response_action`**, **`seller_response`**, **`seller_evidence_images`** (JSON), **`seller_evidence_video_url`** *(mới Đợt 8)*, **`seller_responded_at`**, **`seller_response_deadline`** (`NOT NULL`), `processed_by`, `admin_reason`, `created_at`, `processed_at`, `return_deadline`, `handed_over_at`, `returned_at`; **`idx_returns_seller_deadline`**, **`chk_returns_images`**, **`chk_returns_status`**, **`chk_returns_seller_deadline`**, **`chk_returns_seller_response`**, **`chk_returns_decision`** |
| 11 | `conversations` | `id`, `user1_id`, `user2_id` (`user1_id < user2_id`, `uq_conversations_pair`), `created_at`, `updated_at` |
| 12 | `messages` | `id`, `conversation_id`, `sender_id`, `text_content`, `image_urls` (JSON), `listing_id`, `client_message_id` (`CHAR(36)`, `uq_messages_sender_client`), `sent_at`, `seen_at` |
| 13 | `reports` | `id`, `reporter_id`, `reported_user_id`, `order_id`, `type`, `content`, `evidence_images` (JSON), **`evidence_video_url`** *(mới Đợt 8)*, `status`, `resolution_action`, `resolution_reason`, `resolved_by`, `created_at`, `resolved_at`; `uq_reports_open_user`, `uq_reports_open_order`, **`chk_reports_content`** |
| 14 | `account_restrictions` | `id`, `user_id`, `report_id` (`uq_restrictions_report`), `reason`, `restricted_by`, `restricted_at`, `released_by`, `released_at`, `release_reason`; `uq_restrictions_active_user` |
| 15 | `notifications` | `id`, `user_id`, `type` (28 giá trị), `content`, `ref_id`, `ref_type`, `read_at`, `created_at` |
| 16 | `otp_codes` | `id`, `user_id`, `target_otp`, `purpose` (`REGISTER`, `PASSWORD_RESET`, `PHONE_VERIFY`), `code_hash`, `expires_at`, `failed_attempts`, `last_sent_at`, `consumed_at` |
| 17 | `refresh_tokens` | `id`, `user_id`, `token_hash` (`uq_refresh_token_hash`), `expires_at`, `revoked_at`, `device_info`, `created_at` |

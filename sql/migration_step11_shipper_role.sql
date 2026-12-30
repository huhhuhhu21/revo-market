-- ============================================================================
-- Migration Step 11 (Revo V1.5 - Đợt 2): Vai trò vận chuyển (SHIPPER) độc lập
-- ============================================================================
-- Thay đổi:
--   1. Mở rộng `users.role` thêm giá trị 'SHIPPER' (chk_users_role).
--   2. Thêm `orders.shipper_id` (FK -> users.id) + index `idx_orders_shipper_status`
--      để gán đơn cho đúng shipper phụ trách, chống nhiều shipper thao tác chồng chéo.
--   3. Thêm `return_requests.return_shipper_id` (FK -> users.id) + index `idx_returns_shipper_status`
--      để gán luân chuyển hàng trả cho đúng shipper phụ trách.
-- ============================================================================

USE `c2c_marketplace`;

-- 1. Mở rộng CHECK constraint vai trò trên bảng users
ALTER TABLE `users`
    DROP CHECK `chk_users_role`,
    ADD CONSTRAINT `chk_users_role` CHECK (`role` IN ('USER', 'ADMIN', 'SHIPPER'));

-- 2. Bổ sung shipper_id trên bảng orders
ALTER TABLE `orders`
    ADD COLUMN `shipper_id` BIGINT UNSIGNED DEFAULT NULL AFTER `seller_id`,
    ADD KEY `idx_orders_shipper_status` (`shipper_id`, `status`, `created_at`),
    ADD CONSTRAINT `fk_orders_shipper` FOREIGN KEY (`shipper_id`) REFERENCES `users` (`id`);

-- 3. Bổ sung return_shipper_id trên bảng return_requests
ALTER TABLE `return_requests`
    ADD COLUMN `return_shipper_id` BIGINT UNSIGNED DEFAULT NULL AFTER `buyer_id`,
    ADD KEY `idx_returns_shipper_status` (`return_shipper_id`, `status`, `created_at`),
    ADD CONSTRAINT `fk_returns_shipper` FOREIGN KEY (`return_shipper_id`) REFERENCES `users` (`id`);

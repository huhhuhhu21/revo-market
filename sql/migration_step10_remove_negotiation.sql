USE c2c_marketplace;

-- Đợt 10 (V1.5 - Wave 1): Loại bỏ hoàn toàn tính năng trả giá (purchase_requests & allow_negotiation),
-- chuyển sang đặt mua trực tiếp đúng giá niêm yết (POST /api/v1/orders).
-- Lưu ý: Dọn sạch dữ liệu giao dịch thử nghiệm cũ theo xác nhận trước khi đổi cấu trúc bảng orders.

SET @OLD_SQL_SAFE_UPDATES = @@SQL_SAFE_UPDATES;
SET SQL_SAFE_UPDATES = 0;
SET FOREIGN_KEY_CHECKS = 0;

DELETE FROM `return_requests`;
DELETE FROM `payment_transactions`;
UPDATE `account_restrictions`
SET `report_id` = NULL
WHERE `report_id` IN (SELECT `id` FROM `reports` WHERE `type` = 'ORDER_COMPLAINT');
DELETE FROM `notifications`
WHERE `ref_type` = 'REPORT'
  AND `ref_id` IN (SELECT `id` FROM `reports` WHERE `type` = 'ORDER_COMPLAINT');
DELETE FROM `reports` WHERE `type` = 'ORDER_COMPLAINT';
DELETE FROM `orders`;
DELETE FROM `purchase_requests`;
DELETE FROM `notifications` WHERE `ref_type` IN ('ORDER', 'RETURN_REQUEST', 'PURCHASE_REQUEST');
UPDATE `product_listings`
SET `status` = 'AVAILABLE', `hidden_reason_type` = NULL
WHERE `status` = 'IN_TRANSACTION' AND `is_deleted` = 0;

SET FOREIGN_KEY_CHECKS = 1;
SET SQL_SAFE_UPDATES = @OLD_SQL_SAFE_UPDATES;

-- 1. Gỡ khóa ngoại và cột purchase_request_id trên orders; thêm cột ghi chú đặt mua note.
ALTER TABLE `orders`
  DROP FOREIGN KEY `fk_orders_request`,
  DROP INDEX `uq_orders_request`,
  DROP COLUMN `purchase_request_id`,
  ADD COLUMN `note` VARCHAR(2000) COLLATE utf8mb4_0900_as_ci DEFAULT NULL AFTER `delivery_ward`;

-- 2. Xóa bảng purchase_requests.
DROP TABLE IF EXISTS `purchase_requests`;

-- 3. Xóa cột allow_negotiation trên product_listings.
ALTER TABLE `product_listings`
  DROP COLUMN `allow_negotiation`;

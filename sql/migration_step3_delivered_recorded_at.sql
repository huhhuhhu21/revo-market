USE c2c_marketplace;

-- Đợt 1: Bổ sung mốc thời điểm hệ thống ghi nhận giao hàng (delivered_recorded_at)
-- để tính cửa sổ 48h trả hàng / tự hoàn thành và 72h quyết toán COD công bằng khi ADMIN nhập actualAt lùi quá khứ.
ALTER TABLE `orders`
  ADD COLUMN `delivered_recorded_at` DATETIME(3) NULL
  COMMENT 'System recorded delivery time'
  AFTER `delivered_at`;

-- Backfill dữ liệu đơn đã giao trước khi áp dụng migration.
UPDATE `orders`
SET `delivered_recorded_at` = `delivered_at`
WHERE `delivered_at` IS NOT NULL
  AND `delivered_recorded_at` IS NULL;

ALTER TABLE `orders`
  ADD CONSTRAINT `chk_orders_delivered_recorded_at`
  CHECK (
    (`delivered_at` IS NULL AND `delivered_recorded_at` IS NULL)
    OR (`delivered_at` IS NOT NULL AND `delivered_recorded_at` IS NOT NULL AND `delivered_recorded_at` >= `delivered_at`)
  );

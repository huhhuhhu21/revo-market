USE c2c_marketplace;

-- Đợt 3: Bổ sung cột phone_verified trên bảng users cho luồng OTP SĐT (A12–A13)
-- và ràng buộc nhất quán giữa phone và phone_verified.
ALTER TABLE `users`
  ADD COLUMN `phone_verified` TINYINT(1) NOT NULL DEFAULT 0
  AFTER `email_verified`;

-- Backfill dữ liệu các tài khoản đã có SĐT trước khi áp dụng migration.
SET SQL_SAFE_UPDATES = 0;
UPDATE `users`
SET `phone_verified` = 1
WHERE `phone` IS NOT NULL
  AND TRIM(`phone`) <> '';
SET SQL_SAFE_UPDATES = 1;

ALTER TABLE `users`
  ADD CONSTRAINT `chk_users_phone_verified`
  CHECK (`phone_verified` = 0 OR (`phone` IS NOT NULL AND TRIM(`phone`) <> ''));

USE c2c_marketplace;

-- Đợt 4: Bổ sung 10 trường mô tả chi tiết bài đăng và 3 ràng buộc CHECK trên bảng product_listings.
ALTER TABLE `product_listings`
  ADD COLUMN `condition_grade` VARCHAR(24) NULL AFTER `item_condition`,
  ADD COLUMN `brand` VARCHAR(80) NULL AFTER `condition_grade`,
  ADD COLUMN `warranty_type` VARCHAR(24) NOT NULL DEFAULT 'NONE' AFTER `brand`,
  ADD COLUMN `warranty_until` DATE NULL AFTER `warranty_type`,
  ADD COLUMN `included_accessories` VARCHAR(500) NULL AFTER `warranty_until`,
  ADD COLUMN `has_original_box` TINYINT(1) NOT NULL DEFAULT 0 AFTER `included_accessories`,
  ADD COLUMN `has_receipt` TINYINT(1) NOT NULL DEFAULT 0 AFTER `has_original_box`,
  ADD COLUMN `has_defects` TINYINT(1) NOT NULL DEFAULT 0 AFTER `has_receipt`,
  ADD COLUMN `known_defects` VARCHAR(500) NULL AFTER `has_defects`,
  ADD COLUMN `allow_negotiation` TINYINT(1) NOT NULL DEFAULT 1 AFTER `known_defects`;

ALTER TABLE `product_listings`
  ADD CONSTRAINT `chk_listings_condition_grade`
  CHECK (
    `condition_grade` IS NULL
    OR (`item_condition` = 'NEW' AND `condition_grade` = 'UNOPENED')
    OR (`item_condition` = 'USED' AND `condition_grade` IN ('LIKE_NEW', 'GOOD', 'FAIR', 'HEAVILY_USED'))
  ),
  ADD CONSTRAINT `chk_listings_warranty`
  CHECK (
    `warranty_type` IN ('NONE', 'MANUFACTURER', 'SHOP')
    AND (`warranty_type` <> 'NONE' OR `warranty_until` IS NULL)
  ),
  ADD CONSTRAINT `chk_listings_defects`
  CHECK (
    (`has_defects` = 0 AND `known_defects` IS NULL)
    OR (`has_defects` = 1 AND `known_defects` IS NOT NULL AND CHAR_LENGTH(TRIM(`known_defects`)) > 0)
  );

USE c2c_marketplace;

-- Gỡ bỏ 2 cột has_original_box và has_receipt khỏi bảng product_listings
-- (giữ nguyên 8 cột mở rộng; trạng thái có/không có phụ kiện suy từ included_accessories IS NOT NULL).
ALTER TABLE `product_listings`
  DROP COLUMN `has_original_box`,
  DROP COLUMN `has_receipt`;

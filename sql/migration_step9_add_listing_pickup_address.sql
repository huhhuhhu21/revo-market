USE c2c_marketplace;

-- Đợt 9: Bổ sung trường địa chỉ chi tiết lấy hàng trên bài đăng sản phẩm.
ALTER TABLE `product_listings`
  ADD COLUMN `pickup_address_line` VARCHAR(255) COLLATE utf8mb4_0900_as_ci DEFAULT NULL AFTER `ward`;

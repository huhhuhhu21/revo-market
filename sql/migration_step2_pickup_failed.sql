USE c2c_marketplace;

-- Bổ sung mã hủy PICKUP_FAILED cho constraint chk_orders_cancel_code trên bảng orders.
ALTER TABLE `orders`
  DROP CHECK `chk_orders_cancel_code`;

ALTER TABLE `orders`
  ADD CONSTRAINT `chk_orders_cancel_code`
  CHECK (
    `cancel_code` IS NULL OR `cancel_code` IN (
      'BUYER_CANCEL_BEFORE_PICKUP',
      'SELLER_CANCEL_BEFORE_PICKUP',
      'BUYER_CANCEL_IN_TRANSIT',
      'PAYMENT_EXPIRED',
      'PICKUP_EXPIRED',
      'PICKUP_FAILED',
      'DELIVERY_FAILED',
      'ADMIN_HIDE',
      'USER_RESTRICTED'
    )
  );

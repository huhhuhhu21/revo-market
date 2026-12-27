USE c2c_marketplace;

-- Đợt 8: Bổ sung hỗ trợ đính kèm video (<30 giây, tối đa 30 MB) cho 3 luồng:
-- Bài đăng (product_listings), Trả hàng & Phản biện (return_requests), và Báo cáo/Khiếu nại (reports).
-- Chat (messages) không hỗ trợ gửi video.

ALTER TABLE `product_listings`
  ADD COLUMN `video_url` VARCHAR(2048) COLLATE utf8mb4_0900_as_ci DEFAULT NULL AFTER `allow_negotiation`,
  ADD KEY `idx_listings_video_url` (`video_url`(255));

ALTER TABLE `return_requests`
  ADD COLUMN `evidence_video_url` VARCHAR(2048) COLLATE utf8mb4_0900_as_ci DEFAULT NULL AFTER `evidence_images`,
  ADD COLUMN `seller_evidence_video_url` VARCHAR(2048) COLLATE utf8mb4_0900_as_ci DEFAULT NULL AFTER `seller_evidence_images`,
  DROP CHECK `chk_returns_images`,
  DROP CHECK `chk_returns_seller_response`,
  ADD CONSTRAINT `chk_returns_images`
  CHECK (
    JSON_TYPE(`evidence_images`) = 'ARRAY'
    AND JSON_LENGTH(`evidence_images`) <= 5
    AND (JSON_LENGTH(`evidence_images`) >= 1 OR `evidence_video_url` IS NOT NULL)
  ),
  ADD CONSTRAINT `chk_returns_seller_response`
  CHECK (
    (
      `seller_response_action` IS NULL
      AND `seller_responded_at` IS NULL
      AND `seller_response` IS NULL
      AND `seller_evidence_images` IS NULL
      AND `seller_evidence_video_url` IS NULL
    )
    OR (
      `seller_response_action` = 'AGREE'
      AND `seller_responded_at` IS NOT NULL
      AND `seller_evidence_images` IS NULL
      AND `seller_evidence_video_url` IS NULL
    )
    OR (
      `seller_response_action` = 'DISPUTE'
      AND `seller_responded_at` IS NOT NULL
      AND `seller_response` IS NOT NULL
      AND CHAR_LENGTH(TRIM(`seller_response`)) > 0
      AND (
        `seller_evidence_images` IS NULL
        OR (JSON_TYPE(`seller_evidence_images`) = 'ARRAY' AND JSON_LENGTH(`seller_evidence_images`) <= 5)
      )
    )
  );

ALTER TABLE `reports`
  ADD COLUMN `evidence_video_url` VARCHAR(2048) COLLATE utf8mb4_0900_as_ci DEFAULT NULL AFTER `evidence_images`,
  DROP CHECK `chk_reports_content`,
  ADD CONSTRAINT `chk_reports_content`
  CHECK (
    (
      `type` = 'USER_REPORT'
      AND (
        (`content` IS NOT NULL AND CHAR_LENGTH(TRIM(`content`)) > 0)
        OR JSON_LENGTH(`evidence_images`) > 0
        OR `evidence_video_url` IS NOT NULL
      )
    )
    OR (
      `type` = 'ORDER_COMPLAINT'
      AND `content` IS NOT NULL
      AND CHAR_LENGTH(TRIM(`content`)) > 0
    )
  );

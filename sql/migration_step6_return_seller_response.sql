USE c2c_marketplace;

-- Đợt 5: Bổ sung cơ chế người bán phản hồi / phản biện yêu cầu trả hàng (24h) trên bảng return_requests.
ALTER TABLE `return_requests`
  MODIFY COLUMN `status` VARCHAR(32) COLLATE utf8mb4_0900_as_ci NOT NULL DEFAULT 'PENDING_SELLER_RESPONSE',
  ADD COLUMN `seller_response_action` VARCHAR(16) COLLATE utf8mb4_0900_as_ci DEFAULT NULL AFTER `status`,
  ADD COLUMN `seller_response` TEXT COLLATE utf8mb4_0900_as_ci DEFAULT NULL AFTER `seller_response_action`,
  ADD COLUMN `seller_evidence_images` JSON DEFAULT NULL AFTER `seller_response`,
  ADD COLUMN `seller_responded_at` DATETIME(3) DEFAULT NULL AFTER `seller_evidence_images`,
  ADD COLUMN `seller_response_deadline` DATETIME(3) DEFAULT NULL AFTER `seller_responded_at`,
  ADD KEY `idx_returns_seller_deadline` (`status`, `seller_response_deadline`);

SET SQL_SAFE_UPDATES = 0;
UPDATE `return_requests`
SET `seller_response_deadline` = DATE_ADD(`created_at`, INTERVAL 24 HOUR)
WHERE `seller_response_deadline` IS NULL;
SET SQL_SAFE_UPDATES = 1;

ALTER TABLE `return_requests`
  MODIFY COLUMN `seller_response_deadline` DATETIME(3) NOT NULL,
  DROP CHECK `chk_returns_status`,
  DROP CHECK `chk_returns_decision`,
  ADD CONSTRAINT `chk_returns_status`
  CHECK (`status` IN (
    'PENDING_SELLER_RESPONSE',
    'PENDING',
    'AWAITING_HANDOVER',
    'RETURNING',
    'RETURNED',
    'REJECTED',
    'HANDOVER_EXPIRED'
  )),
  ADD CONSTRAINT `chk_returns_seller_deadline`
  CHECK (`seller_response_deadline` >= `created_at`),
  ADD CONSTRAINT `chk_returns_seller_response`
  CHECK (
    (
      `seller_response_action` IS NULL
      AND `seller_responded_at` IS NULL
      AND `seller_response` IS NULL
      AND `seller_evidence_images` IS NULL
    )
    OR (
      `seller_response_action` = 'AGREE'
      AND `seller_responded_at` IS NOT NULL
      AND `seller_evidence_images` IS NULL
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
  ),
  ADD CONSTRAINT `chk_returns_decision`
  CHECK (
    (
      `status` <> 'REJECTED'
      OR (
        `processed_by` IS NOT NULL
        AND `processed_at` IS NOT NULL
        AND `admin_reason` IS NOT NULL
        AND CHAR_LENGTH(TRIM(`admin_reason`)) > 0
      )
    )
    AND (
      `status` <> 'AWAITING_HANDOVER'
      OR (
        `return_deadline` IS NOT NULL
        AND (
          (`processed_by` IS NOT NULL AND `processed_at` IS NOT NULL)
          OR (`seller_response_action` = 'AGREE' AND `seller_responded_at` IS NOT NULL)
        )
      )
    )
    AND (`status` <> 'RETURNING' OR `handed_over_at` IS NOT NULL)
    AND (`status` <> 'RETURNED' OR `returned_at` IS NOT NULL)
  );

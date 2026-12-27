-- MySQL dump 10.13  Distrib 8.0.44, for Win64 (x86_64)
--
-- Host: localhost    Database: c2c_marketplace
-- ------------------------------------------------------
-- Server version	8.0.44

/*!40101 SET @OLD_CHARACTER_SET_CLIENT=@@CHARACTER_SET_CLIENT */;
/*!40101 SET @OLD_CHARACTER_SET_RESULTS=@@CHARACTER_SET_RESULTS */;
/*!40101 SET @OLD_COLLATION_CONNECTION=@@COLLATION_CONNECTION */;
/*!50503 SET NAMES utf8 */;
/*!40103 SET @OLD_TIME_ZONE=@@TIME_ZONE */;
/*!40103 SET TIME_ZONE='+00:00' */;
/*!40014 SET @OLD_UNIQUE_CHECKS=@@UNIQUE_CHECKS, UNIQUE_CHECKS=0 */;
/*!40014 SET @OLD_FOREIGN_KEY_CHECKS=@@FOREIGN_KEY_CHECKS, FOREIGN_KEY_CHECKS=0 */;
/*!40101 SET @OLD_SQL_MODE=@@SQL_MODE, SQL_MODE='NO_AUTO_VALUE_ON_ZERO' */;
/*!40111 SET @OLD_SQL_NOTES=@@SQL_NOTES, SQL_NOTES=0 */;

--
-- Table structure for table `account_restrictions`
--

DROP TABLE IF EXISTS `account_restrictions`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `account_restrictions` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `user_id` bigint unsigned NOT NULL,
  `report_id` bigint unsigned DEFAULT NULL,
  `reason` text COLLATE utf8mb4_0900_as_ci NOT NULL,
  `restricted_by` bigint unsigned NOT NULL,
  `restricted_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  `released_by` bigint unsigned DEFAULT NULL,
  `released_at` datetime(3) DEFAULT NULL,
  `release_reason` text COLLATE utf8mb4_0900_as_ci,
  `active_user_id` bigint unsigned GENERATED ALWAYS AS ((case when (`released_at` is null) then `user_id` else NULL end)) VIRTUAL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_restrictions_report` (`report_id`),
  UNIQUE KEY `uq_restrictions_active_user` (`active_user_id`),
  KEY `idx_restrictions_user` (`user_id`,`restricted_at`),
  KEY `idx_restrictions_restricted_by` (`restricted_by`),
  KEY `idx_restrictions_released_by` (`released_by`),
  CONSTRAINT `fk_restrictions_releaser` FOREIGN KEY (`released_by`) REFERENCES `users` (`id`),
  CONSTRAINT `fk_restrictions_report` FOREIGN KEY (`report_id`) REFERENCES `reports` (`id`),
  CONSTRAINT `fk_restrictions_restrictor` FOREIGN KEY (`restricted_by`) REFERENCES `users` (`id`),
  CONSTRAINT `fk_restrictions_user` FOREIGN KEY (`user_id`) REFERENCES `users` (`id`),
  CONSTRAINT `chk_restrictions_lifecycle` CHECK ((((`released_at` is null) and (`released_by` is null) and (`release_reason` is null)) or ((`released_at` is not null) and (`released_by` is not null) and (`release_reason` is not null) and (char_length(trim(`release_reason`)) > 0) and (`released_at` >= `restricted_at`)))),
  CONSTRAINT `chk_restrictions_reason` CHECK ((char_length(trim(`reason`)) > 0))
) ENGINE=InnoDB AUTO_INCREMENT=7 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `categories`
--

DROP TABLE IF EXISTS `categories`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `categories` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `name` varchar(120) COLLATE utf8mb4_0900_as_ci NOT NULL,
  `status` varchar(16) COLLATE utf8mb4_0900_as_ci NOT NULL DEFAULT 'ACTIVE',
  `created_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  `updated_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_categories_name` (`name`),
  CONSTRAINT `chk_categories_name` CHECK ((char_length(trim(`name`)) > 0)),
  CONSTRAINT `chk_categories_status` CHECK ((`status` in (_utf8mb4'ACTIVE',_utf8mb4'INACTIVE')))
) ENGINE=InnoDB AUTO_INCREMENT=21 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `conversations`
--

DROP TABLE IF EXISTS `conversations`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `conversations` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `user1_id` bigint unsigned NOT NULL,
  `user2_id` bigint unsigned NOT NULL,
  `created_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  `updated_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_conversations_pair` (`user1_id`,`user2_id`),
  KEY `idx_conversations_user2` (`user2_id`,`updated_at`),
  KEY `idx_conversations_user1_recent` (`user1_id`,`updated_at`),
  CONSTRAINT `fk_conversations_user1` FOREIGN KEY (`user1_id`) REFERENCES `users` (`id`),
  CONSTRAINT `fk_conversations_user2` FOREIGN KEY (`user2_id`) REFERENCES `users` (`id`),
  CONSTRAINT `chk_conversations_sorted` CHECK ((`user1_id` < `user2_id`))
) ENGINE=InnoDB AUTO_INCREMENT=5 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `listing_images`
--

DROP TABLE IF EXISTS `listing_images`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `listing_images` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `listing_id` bigint unsigned NOT NULL,
  `image_url` varchar(2048) COLLATE utf8mb4_0900_as_ci NOT NULL,
  `sort_order` tinyint unsigned NOT NULL,
  `created_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_images_listing_order` (`listing_id`,`sort_order`),
  KEY `idx_images_url` (`image_url`(255)),
  CONSTRAINT `fk_images_listing` FOREIGN KEY (`listing_id`) REFERENCES `product_listings` (`id`),
  CONSTRAINT `chk_images_order` CHECK ((`sort_order` between 1 and 8))
) ENGINE=InnoDB AUTO_INCREMENT=119 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `listing_moderations`
--

DROP TABLE IF EXISTS `listing_moderations`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `listing_moderations` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `listing_id` bigint unsigned NOT NULL,
  `admin_id` bigint unsigned NOT NULL,
  `action` varchar(16) COLLATE utf8mb4_0900_as_ci NOT NULL,
  `reason` text COLLATE utf8mb4_0900_as_ci NOT NULL,
  `created_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  KEY `idx_moderations_listing` (`listing_id`,`created_at`),
  KEY `idx_moderations_admin` (`admin_id`),
  CONSTRAINT `fk_moderations_admin` FOREIGN KEY (`admin_id`) REFERENCES `users` (`id`),
  CONSTRAINT `fk_moderations_listing` FOREIGN KEY (`listing_id`) REFERENCES `product_listings` (`id`),
  CONSTRAINT `chk_moderations_action` CHECK ((`action` in (_utf8mb4'HIDE',_utf8mb4'UNHIDE'))),
  CONSTRAINT `chk_moderations_reason` CHECK ((char_length(trim(`reason`)) > 0))
) ENGINE=InnoDB AUTO_INCREMENT=12 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `messages`
--

DROP TABLE IF EXISTS `messages`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `messages` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `conversation_id` bigint unsigned NOT NULL,
  `sender_id` bigint unsigned NOT NULL,
  `text_content` varchar(2000) COLLATE utf8mb4_0900_as_ci DEFAULT NULL,
  `image_urls` json NOT NULL DEFAULT (json_array()),
  `listing_id` bigint unsigned DEFAULT NULL,
  `client_message_id` char(36) CHARACTER SET ascii COLLATE ascii_general_ci NOT NULL,
  `sent_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  `seen_at` datetime(3) DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_messages_sender_client` (`sender_id`,`client_message_id`),
  KEY `idx_messages_conversation` (`conversation_id`,`sent_at`,`id`),
  KEY `idx_messages_listing` (`listing_id`),
  CONSTRAINT `fk_messages_conversation` FOREIGN KEY (`conversation_id`) REFERENCES `conversations` (`id`),
  CONSTRAINT `fk_messages_listing` FOREIGN KEY (`listing_id`) REFERENCES `product_listings` (`id`),
  CONSTRAINT `fk_messages_sender` FOREIGN KEY (`sender_id`) REFERENCES `users` (`id`),
  CONSTRAINT `chk_messages_images` CHECK (((json_type(`image_urls`) = _utf8mb4'ARRAY') and (json_length(`image_urls`) <= 5))),
  CONSTRAINT `chk_messages_payload` CHECK ((((`text_content` is not null) and (char_length(trim(`text_content`)) > 0)) or (json_length(`image_urls`) > 0) or (`listing_id` is not null))),
  CONSTRAINT `chk_messages_seen_at` CHECK (((`seen_at` is null) or (`seen_at` >= `sent_at`)))
) ENGINE=InnoDB AUTO_INCREMENT=18 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `notifications`
--

DROP TABLE IF EXISTS `notifications`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `notifications` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `user_id` bigint unsigned NOT NULL,
  `type` varchar(48) COLLATE utf8mb4_0900_as_ci NOT NULL,
  `content` varchar(2000) COLLATE utf8mb4_0900_as_ci NOT NULL,
  `ref_id` bigint unsigned DEFAULT NULL,
  `ref_type` varchar(32) COLLATE utf8mb4_0900_as_ci DEFAULT NULL,
  `read_at` datetime(3) DEFAULT NULL,
  `created_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  KEY `idx_notifications_user_recent` (`user_id`,`created_at`),
  KEY `idx_notifications_user_unread` (`user_id`,`read_at`,`created_at`),
  CONSTRAINT `fk_notifications_user` FOREIGN KEY (`user_id`) REFERENCES `users` (`id`),
  CONSTRAINT `chk_notifications_ref` CHECK ((((`ref_id` is null) and (`ref_type` is null)) or ((`ref_id` is not null) and (`ref_type` is not null))))
) ENGINE=InnoDB AUTO_INCREMENT=478 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `orders`
--

DROP TABLE IF EXISTS `orders`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `orders` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `purchase_request_id` bigint unsigned NOT NULL,
  `listing_id` bigint unsigned NOT NULL,
  `buyer_id` bigint unsigned NOT NULL,
  `seller_id` bigint unsigned NOT NULL,
  `transaction_price` bigint unsigned NOT NULL,
  `shipping_fee` bigint unsigned NOT NULL DEFAULT '0',
  `platform_fee_rate` decimal(5,2) NOT NULL DEFAULT '0.00',
  `platform_fee_amount` bigint unsigned NOT NULL DEFAULT '0',
  `seller_payout_amount` bigint unsigned NOT NULL DEFAULT '0',
  `recipient_name` varchar(120) COLLATE utf8mb4_0900_as_ci NOT NULL,
  `delivery_ward` varchar(100) COLLATE utf8mb4_0900_as_ci NOT NULL,
  `delivery_province` varchar(100) COLLATE utf8mb4_0900_as_ci NOT NULL,
  `delivery_address_line` varchar(255) COLLATE utf8mb4_0900_as_ci NOT NULL,
  `recipient_phone` varchar(20) COLLATE utf8mb4_0900_as_ci NOT NULL,
  `status` varchar(24) COLLATE utf8mb4_0900_as_ci NOT NULL DEFAULT 'PENDING_PICKUP',
  `cod_status` varchar(24) COLLATE utf8mb4_0900_as_ci NOT NULL DEFAULT 'NOT_COLLECTED',
  `cod_amount` bigint unsigned NOT NULL,
  `picked_up_at` datetime(3) DEFAULT NULL COMMENT 'Actual pickup time',
  `delivered_at` datetime(3) DEFAULT NULL COMMENT 'Actual delivery time',
  `delivered_recorded_at` datetime(3) DEFAULT NULL,
  `completed_at` datetime(3) DEFAULT NULL,
  `canceled_by` bigint unsigned DEFAULT NULL COMMENT 'NULL = canceled automatically by the system',
  `cancel_code` varchar(32) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_as_ci DEFAULT NULL,
  `cancel_reason` text COLLATE utf8mb4_0900_as_ci,
  `canceled_at` datetime(3) DEFAULT NULL,
  `cod_collected_at` datetime(3) DEFAULT NULL,
  `cod_settled_at` datetime(3) DEFAULT NULL,
  `cod_refunded_at` datetime(3) DEFAULT NULL,
  `shipping_history` json NOT NULL DEFAULT (json_array()) COMMENT 'Append events: event_type, actual_at, recorded_at, actor_type, admin_id',
  `created_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  `updated_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  `active_listing_id` bigint unsigned GENERATED ALWAYS AS ((case when (`status` in (_utf8mb4'PENDING_PAYMENT',_utf8mb4'PENDING_PICKUP',_utf8mb4'IN_TRANSIT',_utf8mb4'DELIVERED')) then `listing_id` else NULL end)) VIRTUAL,
  `payment_method` varchar(16) COLLATE utf8mb4_0900_as_ci NOT NULL DEFAULT 'COD',
  `payment_expires_at` datetime(3) DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_orders_request` (`purchase_request_id`),
  UNIQUE KEY `uq_orders_id_buyer` (`id`,`buyer_id`),
  UNIQUE KEY `uq_orders_active_listing` (`active_listing_id`),
  KEY `idx_orders_listing_created` (`listing_id`,`created_at`),
  KEY `idx_orders_buyer_created` (`buyer_id`,`created_at`),
  KEY `idx_orders_seller_created` (`seller_id`,`created_at`),
  KEY `idx_orders_status` (`status`,`created_at`),
  KEY `idx_orders_cod` (`cod_status`,`delivered_at`),
  KEY `idx_orders_canceled_by` (`canceled_by`),
  KEY `idx_orders_seller_status` (`seller_id`,`status`,`cancel_code`),
  KEY `idx_orders_buyer_status` (`buyer_id`,`status`,`cancel_code`),
  CONSTRAINT `fk_orders_buyer` FOREIGN KEY (`buyer_id`) REFERENCES `users` (`id`),
  CONSTRAINT `fk_orders_cancel_actor` FOREIGN KEY (`canceled_by`) REFERENCES `users` (`id`),
  CONSTRAINT `fk_orders_listing` FOREIGN KEY (`listing_id`) REFERENCES `product_listings` (`id`),
  CONSTRAINT `fk_orders_request` FOREIGN KEY (`purchase_request_id`) REFERENCES `purchase_requests` (`id`),
  CONSTRAINT `fk_orders_seller` FOREIGN KEY (`seller_id`) REFERENCES `users` (`id`),
  CONSTRAINT `chk_orders_cancel_code` CHECK (((`cancel_code` is null) or (`cancel_code` in (_utf8mb4'BUYER_CANCEL_BEFORE_PICKUP',_utf8mb4'SELLER_CANCEL_BEFORE_PICKUP',_utf8mb4'BUYER_CANCEL_IN_TRANSIT',_utf8mb4'PAYMENT_EXPIRED',_utf8mb4'PICKUP_EXPIRED',_utf8mb4'PICKUP_FAILED',_utf8mb4'DELIVERY_FAILED',_utf8mb4'ADMIN_HIDE',_utf8mb4'USER_RESTRICTED')))),
  CONSTRAINT `chk_orders_canceled_at` CHECK (((`status` <> _utf8mb4'CANCELED') or (`canceled_at` is not null))),
  CONSTRAINT `chk_orders_canceled_cod` CHECK (((`status` <> _utf8mb4'CANCELED') or (`cod_status` in (_utf8mb4'NO_COLLECTION',_utf8mb4'REFUNDED')))),
  CONSTRAINT `chk_orders_cod_amount` CHECK ((`cod_amount` = (`transaction_price` + `shipping_fee`))),
  CONSTRAINT `chk_orders_cod_events` CHECK ((((`cod_status` not in (_utf8mb4'HELD',_utf8mb4'SETTLED',_utf8mb4'REFUNDED')) or (`cod_collected_at` is not null)) and ((`cod_status` <> _utf8mb4'SETTLED') or (`cod_settled_at` is not null)) and ((`cod_status` <> _utf8mb4'REFUNDED') or (`cod_refunded_at` is not null)))),
  CONSTRAINT `chk_orders_cod_status` CHECK ((`cod_status` in (_utf8mb4'NOT_COLLECTED',_utf8mb4'HELD',_utf8mb4'SETTLED',_utf8mb4'REFUNDED',_utf8mb4'NO_COLLECTION'))),
  CONSTRAINT `chk_orders_date_order` CHECK ((((`picked_up_at` is null) or (`delivered_at` is null) or (`picked_up_at` <= `delivered_at`)) and ((`delivered_at` is null) or (`completed_at` is null) or (`delivered_at` <= `completed_at`)))),
  CONSTRAINT `chk_orders_delivered_recorded_at` CHECK ((((`delivered_at` is null) and (`delivered_recorded_at` is null)) or ((`delivered_at` is not null) and (`delivered_recorded_at` is not null) and (`delivered_recorded_at` >= `delivered_at`)))),
  CONSTRAINT `chk_orders_distinct_users` CHECK ((`buyer_id` <> `seller_id`)),
  CONSTRAINT `chk_orders_no_double_cod` CHECK (((`cod_settled_at` is null) or (`cod_refunded_at` is null))),
  CONSTRAINT `chk_orders_payment_method` CHECK ((`payment_method` in (_utf8mb4'COD',_utf8mb4'ONLINE'))),
  CONSTRAINT `chk_orders_pending_payment` CHECK (((`status` <> _utf8mb4'PENDING_PAYMENT') or ((`payment_method` = _utf8mb4'ONLINE') and (`payment_expires_at` is not null) and (`cod_status` = _utf8mb4'NOT_COLLECTED')))),
  CONSTRAINT `chk_orders_platform_fee_amount` CHECK ((`platform_fee_amount` <= `transaction_price`)),
  CONSTRAINT `chk_orders_platform_fee_rate` CHECK (((`platform_fee_rate` >= 0.00) and (`platform_fee_rate` <= 100.00))),
  CONSTRAINT `chk_orders_price` CHECK ((`transaction_price` > 0)),
  CONSTRAINT `chk_orders_returned_cod` CHECK (((`status` <> _utf8mb4'RETURNED') or (`cod_status` = _utf8mb4'REFUNDED'))),
  CONSTRAINT `chk_orders_seller_payout` CHECK ((`seller_payout_amount` = (`transaction_price` - `platform_fee_amount`))),
  CONSTRAINT `chk_orders_shipping_fee` CHECK ((`shipping_fee` >= 0)),
  CONSTRAINT `chk_orders_status` CHECK ((`status` in (_utf8mb4'PENDING_PAYMENT',_utf8mb4'PENDING_PICKUP',_utf8mb4'IN_TRANSIT',_utf8mb4'DELIVERED',_utf8mb4'COMPLETED',_utf8mb4'CANCELED',_utf8mb4'RETURNED')))
) ENGINE=InnoDB AUTO_INCREMENT=67 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `otp_codes`
--

DROP TABLE IF EXISTS `otp_codes`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `otp_codes` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `user_id` bigint unsigned NOT NULL,
  `target_otp` varchar(254) COLLATE utf8mb4_0900_as_ci NOT NULL,
  `purpose` varchar(32) COLLATE utf8mb4_0900_as_ci NOT NULL,
  `code_hash` varchar(255) COLLATE utf8mb4_0900_as_ci NOT NULL,
  `expires_at` datetime(3) NOT NULL,
  `failed_attempts` tinyint unsigned NOT NULL DEFAULT '0',
  `last_sent_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  `consumed_at` datetime(3) DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_otp_user_purpose` (`user_id`,`purpose`,`expires_at`),
  KEY `idx_otp_expiry` (`expires_at`),
  CONSTRAINT `fk_otp_user` FOREIGN KEY (`user_id`) REFERENCES `users` (`id`),
  CONSTRAINT `chk_otp_attempts` CHECK ((`failed_attempts` <= 5)),
  CONSTRAINT `chk_otp_target` CHECK ((char_length(trim(`target_otp`)) > 0))
) ENGINE=InnoDB AUTO_INCREMENT=55 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `payment_transactions`
--

DROP TABLE IF EXISTS `payment_transactions`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `payment_transactions` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `order_id` bigint unsigned NOT NULL,
  `txn_ref` varchar(64) COLLATE utf8mb4_0900_as_ci NOT NULL,
  `provider` varchar(24) COLLATE utf8mb4_0900_as_ci NOT NULL DEFAULT 'VNPAY',
  `amount` bigint unsigned NOT NULL,
  `status` varchar(16) COLLATE utf8mb4_0900_as_ci NOT NULL DEFAULT 'PENDING',
  `gateway_txn_no` varchar(64) COLLATE utf8mb4_0900_as_ci DEFAULT NULL,
  `gateway_response_code` varchar(16) COLLATE utf8mb4_0900_as_ci DEFAULT NULL,
  `paid_at` datetime(3) DEFAULT NULL,
  `expires_at` datetime(3) NOT NULL,
  `created_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  `updated_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  `success_order_id` bigint unsigned GENERATED ALWAYS AS ((case when (`status` = _utf8mb4'SUCCESS') then `order_id` else NULL end)) VIRTUAL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_payment_transactions_txn_ref` (`txn_ref`),
  UNIQUE KEY `uq_payment_transactions_success_order` (`success_order_id`),
  KEY `idx_payment_transactions_order_status` (`order_id`,`status`),
  CONSTRAINT `fk_payment_transactions_order` FOREIGN KEY (`order_id`) REFERENCES `orders` (`id`),
  CONSTRAINT `chk_payment_tx_amount` CHECK ((`amount` > 0)),
  CONSTRAINT `chk_payment_tx_paid_at` CHECK ((((`status` in (_utf8mb4'SUCCESS',_utf8mb4'REFUND_REQUIRED')) and (`paid_at` is not null)) or ((`status` not in (_utf8mb4'SUCCESS',_utf8mb4'REFUND_REQUIRED')) and (`paid_at` is null)))),
  CONSTRAINT `chk_payment_tx_status` CHECK ((`status` in (_utf8mb4'PENDING',_utf8mb4'SUCCESS',_utf8mb4'FAILED',_utf8mb4'EXPIRED',_utf8mb4'REFUND_REQUIRED')))
) ENGINE=InnoDB AUTO_INCREMENT=19 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `product_listings`
--

DROP TABLE IF EXISTS `product_listings`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `product_listings` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `seller_id` bigint unsigned NOT NULL,
  `category_id` bigint unsigned NOT NULL,
  `title` varchar(100) COLLATE utf8mb4_0900_as_ci NOT NULL,
  `description` varchar(2000) COLLATE utf8mb4_0900_as_ci NOT NULL,
  `listed_price` bigint unsigned NOT NULL COMMENT 'Whole-number VND; informational price',
  `item_condition` varchar(16) COLLATE utf8mb4_0900_as_ci NOT NULL,
  `condition_grade` varchar(24) COLLATE utf8mb4_0900_as_ci DEFAULT NULL,
  `brand` varchar(80) COLLATE utf8mb4_0900_as_ci DEFAULT NULL,
  `warranty_type` varchar(24) COLLATE utf8mb4_0900_as_ci NOT NULL DEFAULT 'NONE',
  `warranty_until` date DEFAULT NULL,
  `included_accessories` varchar(500) COLLATE utf8mb4_0900_as_ci DEFAULT NULL,
  `has_defects` tinyint(1) NOT NULL DEFAULT '0',
  `known_defects` varchar(500) COLLATE utf8mb4_0900_as_ci DEFAULT NULL,
  `allow_negotiation` tinyint(1) NOT NULL DEFAULT '1',
  `video_url` varchar(2048) COLLATE utf8mb4_0900_as_ci DEFAULT NULL,
  `province` varchar(100) COLLATE utf8mb4_0900_as_ci NOT NULL,
  `ward` varchar(100) COLLATE utf8mb4_0900_as_ci NOT NULL,
  `pickup_address_line` varchar(255) COLLATE utf8mb4_0900_as_ci DEFAULT NULL,
  `status` varchar(24) COLLATE utf8mb4_0900_as_ci NOT NULL DEFAULT 'AVAILABLE',
  `hidden_reason_type` varchar(16) COLLATE utf8mb4_0900_as_ci DEFAULT NULL,
  `is_admin_hidden` tinyint(1) NOT NULL DEFAULT '0',
  `is_deleted` tinyint(1) NOT NULL DEFAULT '0',
  `created_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  `updated_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  KEY `idx_listings_seller` (`seller_id`,`created_at`),
  KEY `idx_listings_public` (`status`,`is_admin_hidden`,`is_deleted`,`created_at`),
  KEY `idx_listings_filter` (`category_id`,`status`,`province`,`listed_price`),
  KEY `idx_listings_video_url` (`video_url`(255)),
  CONSTRAINT `fk_listings_category` FOREIGN KEY (`category_id`) REFERENCES `categories` (`id`),
  CONSTRAINT `fk_listings_seller` FOREIGN KEY (`seller_id`) REFERENCES `users` (`id`),
  CONSTRAINT `chk_listings_condition` CHECK ((`item_condition` in (_utf8mb4'NEW',_utf8mb4'USED'))),
  CONSTRAINT `chk_listings_condition_grade` CHECK (((`condition_grade` is null) or ((`item_condition` = _utf8mb4'NEW') and (`condition_grade` = _utf8mb4'UNOPENED')) or ((`item_condition` = _utf8mb4'USED') and (`condition_grade` in (_utf8mb4'LIKE_NEW',_utf8mb4'GOOD',_utf8mb4'FAIR',_utf8mb4'HEAVILY_USED'))))),
  CONSTRAINT `chk_listings_defects` CHECK ((((`has_defects` = 0) and (`known_defects` is null)) or ((`has_defects` = 1) and (`known_defects` is not null) and (char_length(trim(`known_defects`)) > 0)))),
  CONSTRAINT `chk_listings_hide_reason` CHECK ((((`status` = _utf8mb4'HIDDEN') and (`hidden_reason_type` is not null) and (`hidden_reason_type` in (_utf8mb4'SELLER',_utf8mb4'RETURNED'))) or ((`status` <> _utf8mb4'HIDDEN') and (`hidden_reason_type` is null)))),
  CONSTRAINT `chk_listings_price` CHECK ((`listed_price` > 0)),
  CONSTRAINT `chk_listings_status` CHECK ((`status` in (_utf8mb4'AVAILABLE',_utf8mb4'IN_TRANSACTION',_utf8mb4'HIDDEN',_utf8mb4'SOLD'))),
  CONSTRAINT `chk_listings_warranty` CHECK (((`warranty_type` in (_utf8mb4'NONE',_utf8mb4'MANUFACTURER',_utf8mb4'SHOP')) and ((`warranty_type` <> _utf8mb4'NONE') or (`warranty_until` is null))))
) ENGINE=InnoDB AUTO_INCREMENT=199 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `purchase_requests`
--

DROP TABLE IF EXISTS `purchase_requests`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `purchase_requests` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `listing_id` bigint unsigned NOT NULL,
  `buyer_id` bigint unsigned NOT NULL,
  `offered_price` bigint unsigned NOT NULL,
  `shipping_fee` bigint unsigned NOT NULL DEFAULT '0',
  `recipient_name` varchar(120) COLLATE utf8mb4_0900_as_ci NOT NULL,
  `recipient_phone` varchar(20) COLLATE utf8mb4_0900_as_ci NOT NULL,
  `delivery_address_line` varchar(255) COLLATE utf8mb4_0900_as_ci NOT NULL,
  `delivery_province` varchar(100) COLLATE utf8mb4_0900_as_ci NOT NULL,
  `delivery_ward` varchar(100) COLLATE utf8mb4_0900_as_ci NOT NULL,
  `note` varchar(2000) COLLATE utf8mb4_0900_as_ci DEFAULT NULL,
  `status` varchar(16) COLLATE utf8mb4_0900_as_ci NOT NULL DEFAULT 'PENDING',
  `created_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  `responded_at` datetime(3) DEFAULT NULL,
  `expires_at` datetime(3) NOT NULL,
  `pending_buyer_id` bigint unsigned GENERATED ALWAYS AS ((case when (`status` = _utf8mb4'PENDING') then `buyer_id` else NULL end)) VIRTUAL,
  `payment_method` varchar(16) COLLATE utf8mb4_0900_as_ci NOT NULL DEFAULT 'COD',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_request_pending_buyer` (`listing_id`,`pending_buyer_id`),
  KEY `idx_requests_listing_status` (`listing_id`,`status`,`created_at`),
  KEY `idx_requests_buyer_status` (`buyer_id`,`status`,`created_at`),
  KEY `idx_requests_expiry` (`status`,`expires_at`),
  CONSTRAINT `fk_requests_buyer` FOREIGN KEY (`buyer_id`) REFERENCES `users` (`id`),
  CONSTRAINT `fk_requests_listing` FOREIGN KEY (`listing_id`) REFERENCES `product_listings` (`id`),
  CONSTRAINT `chk_requests_expiry` CHECK ((`expires_at` > `created_at`)),
  CONSTRAINT `chk_requests_payment_method` CHECK ((`payment_method` in (_utf8mb4'COD',_utf8mb4'ONLINE'))),
  CONSTRAINT `chk_requests_price` CHECK ((`offered_price` > 0)),
  CONSTRAINT `chk_requests_shipping_fee` CHECK ((`shipping_fee` >= 0)),
  CONSTRAINT `chk_requests_status` CHECK ((`status` in (_utf8mb4'PENDING',_utf8mb4'ACCEPTED',_utf8mb4'REJECTED',_utf8mb4'EXPIRED',_utf8mb4'ENDED')))
) ENGINE=InnoDB AUTO_INCREMENT=97 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `refresh_tokens`
--

DROP TABLE IF EXISTS `refresh_tokens`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `refresh_tokens` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `user_id` bigint unsigned NOT NULL,
  `token_hash` varchar(255) COLLATE utf8mb4_0900_as_ci NOT NULL,
  `expires_at` datetime(3) NOT NULL,
  `revoked_at` datetime(3) DEFAULT NULL,
  `device_info` varchar(500) COLLATE utf8mb4_0900_as_ci DEFAULT NULL,
  `created_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_refresh_token_hash` (`token_hash`),
  KEY `idx_refresh_user` (`user_id`,`expires_at`),
  KEY `idx_refresh_expiry` (`expires_at`),
  CONSTRAINT `fk_refresh_user` FOREIGN KEY (`user_id`) REFERENCES `users` (`id`),
  CONSTRAINT `chk_refresh_expiry` CHECK ((`expires_at` > `created_at`))
) ENGINE=InnoDB AUTO_INCREMENT=207 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `reports`
--

DROP TABLE IF EXISTS `reports`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `reports` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `reporter_id` bigint unsigned NOT NULL,
  `reported_user_id` bigint unsigned DEFAULT NULL,
  `order_id` bigint unsigned DEFAULT NULL,
  `type` varchar(24) COLLATE utf8mb4_0900_as_ci NOT NULL,
  `content` text COLLATE utf8mb4_0900_as_ci,
  `evidence_images` json NOT NULL DEFAULT (json_array()),
  `evidence_video_url` varchar(2048) COLLATE utf8mb4_0900_as_ci DEFAULT NULL,
  `status` varchar(16) COLLATE utf8mb4_0900_as_ci NOT NULL DEFAULT 'PENDING',
  `resolution_action` varchar(64) COLLATE utf8mb4_0900_as_ci DEFAULT NULL,
  `resolution_reason` text COLLATE utf8mb4_0900_as_ci,
  `resolved_by` bigint unsigned DEFAULT NULL,
  `created_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  `resolved_at` datetime(3) DEFAULT NULL,
  `pending_reported_user_id` bigint unsigned GENERATED ALWAYS AS ((case when ((`type` = _utf8mb4'USER_REPORT') and (`status` = _utf8mb4'PENDING')) then `reported_user_id` else NULL end)) VIRTUAL,
  `pending_complaint_order_id` bigint unsigned GENERATED ALWAYS AS ((case when ((`type` = _utf8mb4'ORDER_COMPLAINT') and (`status` = _utf8mb4'PENDING')) then `order_id` else NULL end)) VIRTUAL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_reports_open_user` (`reporter_id`,`pending_reported_user_id`),
  UNIQUE KEY `uq_reports_open_order` (`reporter_id`,`pending_complaint_order_id`),
  KEY `idx_reports_target` (`reported_user_id`,`status`),
  KEY `idx_reports_order` (`order_id`,`created_at`),
  KEY `idx_reports_queue` (`type`,`status`,`created_at`),
  KEY `idx_reports_resolved_by` (`resolved_by`),
  CONSTRAINT `fk_reports_order` FOREIGN KEY (`order_id`) REFERENCES `orders` (`id`),
  CONSTRAINT `fk_reports_reporter` FOREIGN KEY (`reporter_id`) REFERENCES `users` (`id`),
  CONSTRAINT `fk_reports_resolver` FOREIGN KEY (`resolved_by`) REFERENCES `users` (`id`),
  CONSTRAINT `fk_reports_target` FOREIGN KEY (`reported_user_id`) REFERENCES `users` (`id`),
  CONSTRAINT `chk_reports_content` CHECK ((((`type` = _utf8mb4'USER_REPORT') and (((`content` is not null) and (char_length(trim(`content`)) > 0)) or (json_length(`evidence_images`) > 0) or (`evidence_video_url` is not null))) or ((`type` = _utf8mb4'ORDER_COMPLAINT') and (`content` is not null) and (char_length(trim(`content`)) > 0)))),
  CONSTRAINT `chk_reports_images` CHECK (((json_type(`evidence_images`) = _utf8mb4'ARRAY') and (json_length(`evidence_images`) <= 5))),
  CONSTRAINT `chk_reports_resolution` CHECK ((((`status` = _utf8mb4'PENDING') and (`resolution_action` is null) and (`resolution_reason` is null) and (`resolved_by` is null) and (`resolved_at` is null)) or ((`status` = _utf8mb4'RESOLVED') and (`resolution_action` is not null) and (`resolution_reason` is not null) and (char_length(trim(`resolution_reason`)) > 0) and (`resolved_by` is not null) and (`resolved_at` is not null)))),
  CONSTRAINT `chk_reports_status` CHECK ((`status` in (_utf8mb4'PENDING',_utf8mb4'RESOLVED'))),
  CONSTRAINT `chk_reports_target_type` CHECK ((((`type` = _utf8mb4'USER_REPORT') and (`reported_user_id` is not null) and (`order_id` is null) and (`reporter_id` <> `reported_user_id`)) or ((`type` = _utf8mb4'ORDER_COMPLAINT') and (`order_id` is not null)))),
  CONSTRAINT `chk_reports_type` CHECK ((`type` in (_utf8mb4'USER_REPORT',_utf8mb4'ORDER_COMPLAINT')))
) ENGINE=InnoDB AUTO_INCREMENT=3 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `return_requests`
--

DROP TABLE IF EXISTS `return_requests`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `return_requests` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `order_id` bigint unsigned NOT NULL,
  `buyer_id` bigint unsigned NOT NULL,
  `reason` text COLLATE utf8mb4_0900_as_ci NOT NULL,
  `evidence_images` json NOT NULL,
  `evidence_video_url` varchar(2048) COLLATE utf8mb4_0900_as_ci DEFAULT NULL,
  `status` varchar(32) COLLATE utf8mb4_0900_as_ci NOT NULL DEFAULT 'PENDING_SELLER_RESPONSE',
  `seller_response_action` varchar(16) COLLATE utf8mb4_0900_as_ci DEFAULT NULL,
  `seller_response` text COLLATE utf8mb4_0900_as_ci,
  `seller_evidence_images` json DEFAULT NULL,
  `seller_evidence_video_url` varchar(2048) COLLATE utf8mb4_0900_as_ci DEFAULT NULL,
  `seller_responded_at` datetime(3) DEFAULT NULL,
  `seller_response_deadline` datetime(3) NOT NULL,
  `processed_by` bigint unsigned DEFAULT NULL,
  `admin_reason` text COLLATE utf8mb4_0900_as_ci,
  `created_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  `processed_at` datetime(3) DEFAULT NULL,
  `return_deadline` datetime(3) DEFAULT NULL,
  `handed_over_at` datetime(3) DEFAULT NULL COMMENT 'Actual handover from buyer',
  `returned_at` datetime(3) DEFAULT NULL COMMENT 'Actual receipt by seller',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_returns_order` (`order_id`),
  KEY `idx_returns_buyer` (`buyer_id`,`created_at`),
  KEY `idx_returns_status` (`status`,`created_at`),
  KEY `idx_returns_seller_deadline` (`status`,`seller_response_deadline`),
  KEY `idx_returns_processed_by` (`processed_by`),
  KEY `fk_returns_order_buyer` (`order_id`,`buyer_id`),
  CONSTRAINT `fk_returns_order_buyer` FOREIGN KEY (`order_id`, `buyer_id`) REFERENCES `orders` (`id`, `buyer_id`),
  CONSTRAINT `fk_returns_processed_by` FOREIGN KEY (`processed_by`) REFERENCES `users` (`id`),
  CONSTRAINT `chk_returns_decision` CHECK ((((`status` <> _utf8mb4'REJECTED') or ((`processed_by` is not null) and (`processed_at` is not null) and (`admin_reason` is not null) and (char_length(trim(`admin_reason`)) > 0))) and ((`status` <> _utf8mb4'AWAITING_HANDOVER') or ((`return_deadline` is not null) and (((`processed_by` is not null) and (`processed_at` is not null)) or ((`seller_response_action` = _utf8mb4'AGREE') and (`seller_responded_at` is not null))))) and ((`status` <> _utf8mb4'RETURNING') or (`handed_over_at` is not null)) and ((`status` <> _utf8mb4'RETURNED') or (`returned_at` is not null)))),
  CONSTRAINT `chk_returns_images` CHECK (((json_type(`evidence_images`) = _utf8mb4'ARRAY') and (json_length(`evidence_images`) <= 5) and ((json_length(`evidence_images`) >= 1) or (`evidence_video_url` is not null)))),
  CONSTRAINT `chk_returns_reason` CHECK ((char_length(trim(`reason`)) > 0)),
  CONSTRAINT `chk_returns_seller_deadline` CHECK ((`seller_response_deadline` >= `created_at`)),
  CONSTRAINT `chk_returns_seller_response` CHECK ((((`seller_response_action` is null) and (`seller_responded_at` is null) and (`seller_response` is null) and (`seller_evidence_images` is null) and (`seller_evidence_video_url` is null)) or ((`seller_response_action` = _utf8mb4'AGREE') and (`seller_responded_at` is not null) and (`seller_evidence_images` is null) and (`seller_evidence_video_url` is null)) or ((`seller_response_action` = _utf8mb4'DISPUTE') and (`seller_responded_at` is not null) and (`seller_response` is not null) and (char_length(trim(`seller_response`)) > 0) and ((`seller_evidence_images` is null) or ((json_type(`seller_evidence_images`) = _utf8mb4'ARRAY') and (json_length(`seller_evidence_images`) <= 5)))))),
  CONSTRAINT `chk_returns_status` CHECK ((`status` in (_utf8mb4'PENDING_SELLER_RESPONSE',_utf8mb4'PENDING',_utf8mb4'AWAITING_HANDOVER',_utf8mb4'RETURNING',_utf8mb4'RETURNED',_utf8mb4'REJECTED',_utf8mb4'HANDOVER_EXPIRED')))
) ENGINE=InnoDB AUTO_INCREMENT=18 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `service_wards`
--

DROP TABLE IF EXISTS `service_wards`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `service_wards` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `code` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_as_ci NOT NULL,
  `province` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_as_ci NOT NULL DEFAULT 'Thành phố Hồ Chí Minh',
  `name` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_as_ci NOT NULL,
  `unit_type` varchar(16) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_as_ci NOT NULL,
  `zone` varchar(16) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_as_ci NOT NULL,
  `is_active` tinyint(1) NOT NULL DEFAULT '1',
  `created_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  `updated_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_service_wards_code` (`code`),
  UNIQUE KEY `uq_service_wards_province_name` (`province`,`name`),
  KEY `idx_service_wards_active_zone` (`is_active`,`zone`,`name`),
  CONSTRAINT `chk_service_wards_name` CHECK ((char_length(trim(`name`)) > 0)),
  CONSTRAINT `chk_service_wards_unit_type` CHECK ((`unit_type` in (_utf8mb4'PHUONG',_utf8mb4'XA'))),
  CONSTRAINT `chk_service_wards_zone` CHECK ((`zone` in (_utf8mb4'INNER',_utf8mb4'OUTER')))
) ENGINE=InnoDB AUTO_INCREMENT=103 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `users`
--

DROP TABLE IF EXISTS `users`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `users` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `role` varchar(16) COLLATE utf8mb4_0900_as_ci NOT NULL DEFAULT 'USER',
  `full_name` varchar(120) COLLATE utf8mb4_0900_as_ci NOT NULL,
  `email` varchar(254) COLLATE utf8mb4_0900_as_ci DEFAULT NULL,
  `phone` varchar(20) COLLATE utf8mb4_0900_as_ci DEFAULT NULL,
  `password_hash` varchar(255) COLLATE utf8mb4_0900_as_ci NOT NULL,
  `avatar_url` varchar(2048) COLLATE utf8mb4_0900_as_ci DEFAULT NULL,
  `status` varchar(32) COLLATE utf8mb4_0900_as_ci NOT NULL DEFAULT 'PENDING_VERIFICATION',
  `email_verified` tinyint(1) NOT NULL DEFAULT '0',
  `phone_verified` tinyint(1) NOT NULL DEFAULT '0',
  `address_line` varchar(255) COLLATE utf8mb4_0900_as_ci DEFAULT NULL,
  `province` varchar(100) COLLATE utf8mb4_0900_as_ci DEFAULT NULL,
  `ward` varchar(100) COLLATE utf8mb4_0900_as_ci DEFAULT NULL,
  `created_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  `updated_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  `login_failed_at` json NOT NULL DEFAULT (json_array()),
  `login_locked_until` datetime(3) DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_users_email` (`email`),
  UNIQUE KEY `uq_users_phone` (`phone`),
  KEY `idx_users_status_role` (`status`,`role`),
  CONSTRAINT `chk_users_contact` CHECK ((((`email` is not null) or (`phone` is not null)) and ((`email` is null) or (char_length(trim(`email`)) > 0)) and ((`phone` is null) or (char_length(trim(`phone`)) > 0)))),
  CONSTRAINT `chk_users_phone_verified` CHECK (((`phone_verified` = 0) or ((`phone` is not null) and (trim(`phone`) <> _utf8mb4'')))),
  CONSTRAINT `chk_users_role` CHECK ((`role` in (_utf8mb4'USER',_utf8mb4'ADMIN'))),
  CONSTRAINT `chk_users_status` CHECK ((`status` in (_utf8mb4'PENDING_VERIFICATION',_utf8mb4'ACTIVE',_utf8mb4'RESTRICTED')))
) ENGINE=InnoDB AUTO_INCREMENT=58 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping events for database 'c2c_marketplace'
--

--
-- Dumping routines for database 'c2c_marketplace'
--
/*!40103 SET TIME_ZONE=@OLD_TIME_ZONE */;

/*!40101 SET SQL_MODE=@OLD_SQL_MODE */;
/*!40014 SET FOREIGN_KEY_CHECKS=@OLD_FOREIGN_KEY_CHECKS */;
/*!40014 SET UNIQUE_CHECKS=@OLD_UNIQUE_CHECKS */;
/*!40101 SET CHARACTER_SET_CLIENT=@OLD_CHARACTER_SET_CLIENT */;
/*!40101 SET CHARACTER_SET_RESULTS=@OLD_CHARACTER_SET_RESULTS */;
/*!40101 SET COLLATION_CONNECTION=@OLD_COLLATION_CONNECTION */;
/*!40111 SET SQL_NOTES=@OLD_SQL_NOTES */;

-- Dump completed on 2026-12-23 13:52:17

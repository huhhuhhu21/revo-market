package com.revo.backend.chat.repository;

import com.revo.backend.chat.entity.Message;
import jakarta.persistence.LockModeType;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface MessageRepository extends JpaRepository<Message, Long> {

    /**
     * Tra cứu idempotency theo cặp UNIQUE (sender_id, client_message_id).
     */
    @EntityGraph(attributePaths = {"conversation", "conversation.user1", "conversation.user2", "listing", "listing.seller"})
    Optional<Message> findBySender_IdAndClientMessageId(
            Long senderId,
            String clientMessageId
    );

    /**
     * Tra cứu lại idempotency với khóa PESSIMISTIC_READ (current read trong InnoDB)
     * sau khi đã khóa cặp User để bắt kịp retry song song vừa commit.
     */
    @Lock(LockModeType.PESSIMISTIC_READ)
    @EntityGraph(attributePaths = {"conversation", "conversation.user1", "conversation.user2", "listing", "listing.seller"})
    @Query("""
            SELECT m
            FROM Message m
            WHERE m.sender.id = :senderId
              AND m.clientMessageId = :clientMessageId
            """)
    Optional<Message> findBySender_IdAndClientMessageIdForUpdate(
            @Param("senderId") Long senderId,
            @Param("clientMessageId") String clientMessageId
    );

    boolean existsByIdAndConversation_Id(Long messageId, Long conversationId);

    /**
     * F01: Lấy tin nhắn cuối cùng cho từng hội thoại trong trang hiện tại (tránh N+1).
     */
    @Query("""
  SELECT m
  FROM Message m
  WHERE m.id IN (
   SELECT MAX(m2.id)
   FROM Message m2
   WHERE m2.conversation.id IN :conversationIds
   GROUP BY m2.conversation.id
  )
  """)
    List<Message> findLatestByConversationIds(
            @Param("conversationIds") Collection<Long> conversationIds
    );

    /**
     * F01: Đếm số tin nhắn chưa xem (do đối phương gửi) cho từng hội thoại trong trang.
     */
    @Query("""
  SELECT m.conversation.id, COUNT(m)
  FROM Message m
  WHERE m.conversation.id IN :conversationIds
    AND m.sender.id <> :currentUserId
    AND m.seenAt IS NULL
  GROUP BY m.conversation.id
  """)
    List<Object[]> countUnreadByConversationIds(
            @Param("conversationIds") Collection<Long> conversationIds,
            @Param("currentUserId") Long currentUserId
    );

    /**
     * F02 (mặc định): Lấy N tin mới nhất (trả DESC rồi Service đảo lại thành cũ -> mới).
     */
    @EntityGraph(attributePaths = {"listing", "listing.seller"})
    @Query("""
  SELECT m
  FROM Message m
  WHERE m.conversation.id = :conversationId
  ORDER BY m.id DESC
  """)
    List<Message> findLatestMessages(
            @Param("conversationId") Long conversationId,
            Pageable pageable
    );

    /**
     * F02 (cuộn lên tải tin cũ): Lấy tin có id < beforeId theo chiều giảm dần.
     */
    @EntityGraph(attributePaths = {"listing", "listing.seller"})
    @Query("""
  SELECT m
  FROM Message m
  WHERE m.conversation.id = :conversationId
    AND m.id < :beforeId
  ORDER BY m.id DESC
  """)
    List<Message> findMessagesBefore(
            @Param("conversationId") Long conversationId,
            @Param("beforeId") Long beforeId,
            Pageable pageable
    );

    /**
     * F02 (đồng bộ sau mất mạng): Lấy tin có id > afterId theo chiều tăng dần.
     */
    @EntityGraph(attributePaths = {"listing", "listing.seller"})
    @Query("""
  SELECT m
  FROM Message m
  WHERE m.conversation.id = :conversationId
    AND m.id > :afterId
  ORDER BY m.id ASC
  """)
    List<Message> findMessagesAfter(
            @Param("conversationId") Long conversationId,
            @Param("afterId") Long afterId,
            Pageable pageable
    );

    /**
     * F04: Đánh dấu đã xem cho các tin do đối phương gửi tới mốc upToMessageId.
     * Dùng GREATEST(:now, sent_at) để luôn thỏa ràng buộc CHECK seen_at >= sent_at.
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = """
  UPDATE messages
  SET seen_at = GREATEST(:now, sent_at)
  WHERE conversation_id = :conversationId
    AND sender_id <> :readerId
    AND id <= :upToMessageId
    AND seen_at IS NULL
  """, nativeQuery = true)
    int markMessagesAsSeen(
            @Param("conversationId") Long conversationId,
            @Param("readerId") Long readerId,
            @Param("upToMessageId") Long upToMessageId,
            @Param("now") LocalDateTime now
    );

    /**
     * F04: Đếm số tin chưa xem còn lại sau khi đánh dấu đọc tới mốc upToMessageId.
     */
    @Query("""
  SELECT COUNT(m)
  FROM Message m
  WHERE m.conversation.id = :conversationId
    AND m.sender.id <> :readerId
    AND m.seenAt IS NULL
  """)
    long countUnreadInConversation(
            @Param("conversationId") Long conversationId,
            @Param("readerId") Long readerId
    );
}
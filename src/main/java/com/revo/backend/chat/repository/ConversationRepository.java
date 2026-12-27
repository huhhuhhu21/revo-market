package com.revo.backend.chat.repository;

import com.revo.backend.chat.entity.Conversation;
import jakarta.persistence.LockModeType;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ConversationRepository extends JpaRepository<Conversation, Long> {

    interface ParticipantIds {
        Long getUser1Id();
        Long getUser2Id();
    }

    /**
     * Đọc scalar (user1Id, user2Id) để không nạp sẵn entity User vào Hibernate L1 cache
     * trước khi gọi userRepository.findByIdForUpdate(...).
     */
    @Query("SELECT c.user1.id AS user1Id, c.user2.id AS user2Id FROM Conversation c WHERE c.id = :conversationId")
    Optional<ParticipantIds> findParticipantIdsById(@Param("conversationId") Long conversationId);

    @EntityGraph(attributePaths = {"user1", "user2"})
    @Query("SELECT c FROM Conversation c WHERE c.id = :conversationId")
    Optional<Conversation> findDetailById(@Param("conversationId") Long conversationId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
  SELECT c
  FROM Conversation c
  WHERE c.user1.id = :user1Id AND c.user2.id = :user2Id
  """)
    Optional<Conversation> findByPairForUpdate(
            @Param("user1Id") Long user1Id,
            @Param("user2Id") Long user2Id
    );

    /**
     * F01: Lấy trang danh sách hội thoại của user theo cursor (updatedAt DESC, id DESC).
     * Nạp sẵn user1, user2 trong cùng truy vấn để tránh N+1.
     */
    @EntityGraph(attributePaths = {"user1", "user2"})
    @Query("""
  SELECT c
  FROM Conversation c
  WHERE (c.user1.id = :userId OR c.user2.id = :userId)
    AND (
      :cursorUpdatedAt IS NULL
      OR c.updatedAt < :cursorUpdatedAt
      OR (c.updatedAt = :cursorUpdatedAt AND c.id < :cursorId)
    )
  ORDER BY c.updatedAt DESC, c.id DESC
  """)
    List<Conversation> findPageByParticipant(
            @Param("userId") Long userId,
            @Param("cursorUpdatedAt") LocalDateTime cursorUpdatedAt,
            @Param("cursorId") Long cursorId,
            Pageable pageable
    );
}
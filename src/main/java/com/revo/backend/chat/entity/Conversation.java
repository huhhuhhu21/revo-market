package com.revo.backend.chat.entity;

import com.revo.backend.auth.entity.User;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.LocalDateTime;

@Entity
@Table(name = "conversations")
public class Conversation {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user1_id", nullable = false)
    private User user1;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user2_id", nullable = false)
    private User user2;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    protected Conversation() {}

    /**
     * Tạo hội thoại giữa 2 USER, luôn bảo đảm quy ước user1_id < user2_id khớp CHECK của MySQL.
     */
    public static Conversation create(User first, User second, LocalDateTime now) {
        if (first.getId().equals(second.getId())) {
            throw new IllegalArgumentException("Conversation requires two distinct users");
        }
        Conversation conversation = new Conversation();
        if (first.getId() < second.getId()) {
            conversation.user1 = first;
            conversation.user2 = second;
        } else {
            conversation.user1 = second;
            conversation.user2 = first;
        }
        conversation.createdAt = now;
        conversation.updatedAt = now;
        return conversation;
    }

    public boolean hasParticipant(Long userId) {
        return user1.getId().equals(userId) || user2.getId().equals(userId);
    }

    public User getOtherUser(Long currentUserId) {
        if (user1.getId().equals(currentUserId)) {
            return user2;
        }
        if (user2.getId().equals(currentUserId)) {
            return user1;
        }
        throw new IllegalArgumentException("User is not a participant of this conversation");
    }

    /**
     * Chỉ cập nhật updatedAt khi có tin nhắn mới lưu thành công (không gọi khi đánh dấu đã xem).
     */
    public void touch(LocalDateTime now) {
        this.updatedAt = now;
    }

    public Long getId() { return id; }
    public User getUser1() { return user1; }
    public User getUser2() { return user2; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
}
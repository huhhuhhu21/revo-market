package com.revo.backend.chat.entity;

import com.revo.backend.auth.entity.User;
import com.revo.backend.listing.entity.ProductListing;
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
import java.util.ArrayList;
import java.util.List;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "messages")
public class Message {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "conversation_id", nullable = false)
    private Conversation conversation;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "sender_id", nullable = false)
    private User sender;

    @Column(name = "text_content", length = 2000)
    private String textContent;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "image_urls", nullable = false, columnDefinition = "json")
    private List<String> imageUrls = new ArrayList<>();

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "listing_id")
    private ProductListing listing;

    @Column(name = "client_message_id", nullable = false, length = 36)
    private String clientMessageId;

    @Column(name = "sent_at", nullable = false, updatable = false)
    private LocalDateTime sentAt;

    @Column(name = "seen_at")
    private LocalDateTime seenAt;

    protected Message() {}

    public static Message create(
            Conversation conversation,
            User sender,
            String textContent,
            List<String> imageUrls,
            ProductListing listing,
            String clientMessageId,
            LocalDateTime sentAt
    ) {
        Message message = new Message();
        message.conversation = conversation;
        message.sender = sender;
        message.textContent = textContent;
        message.imageUrls = imageUrls == null ? List.of() : List.copyOf(imageUrls);
        message.listing = listing;
        message.clientMessageId = clientMessageId;
        message.sentAt = sentAt;
        message.seenAt = null;
        return message;
    }

    /**
     * Trạng thái hiển thị suy ra trực tiếp từ seen_at theo đúng thiết kế DB (không có cột status).
     */
    public String getDisplayStatus() {
        return seenAt == null ? "SENT" : "SEEN";
    }

    public Long getId() { return id; }
    public Conversation getConversation() { return conversation; }
    public User getSender() { return sender; }
    public String getTextContent() { return textContent; }
    public List<String> getImageUrls() { return imageUrls; }
    public ProductListing getListing() { return listing; }
    public String getClientMessageId() { return clientMessageId; }
    public LocalDateTime getSentAt() { return sentAt; }
    public LocalDateTime getSeenAt() { return seenAt; }
}
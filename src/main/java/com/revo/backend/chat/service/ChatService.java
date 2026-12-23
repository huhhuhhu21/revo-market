package com.revo.backend.chat.service;

import com.revo.backend.auth.entity.User;
import com.revo.backend.auth.repository.UserRepository;
import com.revo.backend.chat.dto.ChatMessageResponse;
import com.revo.backend.chat.dto.ConversationListResponse;
import com.revo.backend.chat.dto.MarkConversationReadRequest;
import com.revo.backend.chat.dto.MarkConversationReadResponse;
import com.revo.backend.chat.dto.MessageHistoryResponse;
import com.revo.backend.chat.dto.SendMessageRequest;
import com.revo.backend.chat.dto.SendMessageResponse;
import com.revo.backend.chat.entity.Conversation;
import com.revo.backend.chat.entity.Message;
import com.revo.backend.chat.repository.ConversationRepository;
import com.revo.backend.chat.repository.MessageRepository;
import com.revo.backend.chat.ws.ChatWebSocketHandler;
import com.revo.backend.common.exception.BusinessException;
import com.revo.backend.common.exception.ErrorCode;
import com.revo.backend.common.validation.ContactLeakFilter;
import com.revo.backend.listing.entity.ListingImage;
import com.revo.backend.listing.entity.ListingStatus;
import com.revo.backend.listing.entity.ProductListing;
import com.revo.backend.listing.repository.ListingImageRepository;
import com.revo.backend.listing.repository.ListingRepository;
import com.revo.backend.media.service.MediaService;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Service
public class ChatService {

    private static final Logger log = LoggerFactory.getLogger(ChatService.class);

    private static final int DEFAULT_CONVERSATION_LIMIT = 20;
    private static final int MAX_CONVERSATION_LIMIT = 50;
    private static final int DEFAULT_MESSAGE_LIMIT = 30;
    private static final int MAX_MESSAGE_LIMIT = 100;
    private static final int MAX_TEXT_LENGTH = 2000;
    private static final int MAX_IMAGES_PER_MESSAGE = 5;

    private final ConversationRepository conversationRepository;
    private final MessageRepository messageRepository;
    private final UserRepository userRepository;
    private final ListingRepository listingRepository;
    private final ListingImageRepository listingImageRepository;
    private final MediaService mediaService;
    private final ChatWebSocketHandler webSocketHandler;
    private final ContactLeakFilter contactLeakFilter;

    public ChatService(
            ConversationRepository conversationRepository,
            MessageRepository messageRepository,
            UserRepository userRepository,
            ListingRepository listingRepository,
            ListingImageRepository listingImageRepository,
            MediaService mediaService,
            ChatWebSocketHandler webSocketHandler,
            ContactLeakFilter contactLeakFilter
    ) {
        this.conversationRepository = conversationRepository;
        this.messageRepository = messageRepository;
        this.userRepository = userRepository;
        this.listingRepository = listingRepository;
        this.listingImageRepository = listingImageRepository;
        this.mediaService = mediaService;
        this.webSocketHandler = webSocketHandler;
        this.contactLeakFilter = contactLeakFilter;
    }

    public record SendResult(
            SendMessageResponse body,
            boolean created
    ) {}

    // =========================================================================
    // F01 — GET /api/v1/conversations (Danh sách hội thoại dùng opaque cursor)
    // =========================================================================
    @Transactional(readOnly = true)
    public ConversationListResponse getConversations(
            Long currentUserId,
            Integer rawLimit,
            String rawCursor
    ) {
        User currentUser = requireChatReader(currentUserId);

        int limit = rawLimit == null ? DEFAULT_CONVERSATION_LIMIT : rawLimit;
        if (limit < 1 || limit > MAX_CONVERSATION_LIMIT) {
            throw new BusinessException(ErrorCode.INVALID_LIMIT);
        }

        ConversationCursor cursor = parseConversationCursor(rawCursor);

        // Lấy dư 1 phần tử (limit + 1) để xác định hasNext mà không cần chạy COUNT(*)
        List<Conversation> fetched = conversationRepository.findPageByParticipant(
                currentUserId,
                cursor == null ? null : cursor.updatedAt(),
                cursor == null ? null : cursor.id(),
                PageRequest.of(0, limit + 1)
        );

        boolean hasNext = fetched.size() > limit;
        List<Conversation> pageItems = hasNext ? fetched.subList(0, limit) : fetched;

        if (pageItems.isEmpty()) {
            return new ConversationListResponse(List.of(), false, null);
        }

        List<Long> conversationIds = pageItems.stream()
                .map(Conversation::getId)
                .toList();

        // Nạp tin nhắn cuối cùng theo lô cho toàn bộ trang
        Map<Long, Message> lastMessages = messageRepository
                .findLatestByConversationIds(conversationIds)
                .stream()
                .collect(Collectors.toMap(
                        m -> m.getConversation().getId(),
                        m -> m,
                        (first, ignored) -> first
                ));

        // Nạp số tin chưa đọc (do đối phương gửi) theo lô cho toàn bộ trang
        Map<Long, Long> unreadCounts = new HashMap<>();
        for (Object[] row : messageRepository.countUnreadByConversationIds(
                conversationIds,
                currentUserId
        )) {
            Long convId = ((Number) row[0]).longValue();
            Long count = ((Number) row[1]).longValue();
            unreadCounts.put(convId, count);
        }

        List<ConversationListResponse.ConversationItem> items = new ArrayList<>();
        for (Conversation conversation : pageItems) {
            User other = conversation.getOtherUser(currentUserId);
            boolean canMessage = currentUser.getStatus() == User.Status.ACTIVE
                    && other.getRole() == User.Role.USER
                    && other.getStatus() == User.Status.ACTIVE;

            Message last = lastMessages.get(conversation.getId());
            ConversationListResponse.LastMessagePreview lastPreview = last == null
                    ? null
                    : new ConversationListResponse.LastMessagePreview(
                    last.getId(),
                    last.getSender().getId(),
                    buildPreviewText(last),
                    utc(last.getSentAt()),
                    utc(last.getSeenAt())
            );

            items.add(new ConversationListResponse.ConversationItem(
                    conversation.getId(),
                    new ConversationListResponse.ParticipantInfo(
                            other.getId(),
                            other.getFullName(),
                            other.getAvatarUrl(),
                            canMessage
                    ),
                    lastPreview,
                    unreadCounts.getOrDefault(conversation.getId(), 0L),
                    utc(conversation.getCreatedAt()),
                    utc(conversation.getUpdatedAt())
            ));
        }

        Conversation lastConv = pageItems.get(pageItems.size() - 1);
        String nextCursor = hasNext
                ? encodeConversationCursor(lastConv.getUpdatedAt(), lastConv.getId())
                : null;

        return new ConversationListResponse(items, hasNext, nextCursor);
    }

    // =========================================================================
    // F02 — GET /api/v1/conversations/{conversationId}/messages (Lịch sử tin)
    // =========================================================================
    @Transactional(readOnly = true)
    public MessageHistoryResponse getMessages(
            Long currentUserId,
            String rawConversationId,
            Integer rawLimit,
            String rawBeforeId,
            String rawAfterId
    ) {
        requireChatReader(currentUserId);
        Long conversationId = parsePositiveId(rawConversationId, ErrorCode.INVALID_CONVERSATION_ID);

        int limit = rawLimit == null ? DEFAULT_MESSAGE_LIMIT : rawLimit;
        if (limit < 1 || limit > MAX_MESSAGE_LIMIT) {
            throw new BusinessException(ErrorCode.INVALID_LIMIT);
        }

        Long beforeId = parseOptionalPositiveId(rawBeforeId, ErrorCode.INVALID_CURSOR);
        Long afterId = parseOptionalPositiveId(rawAfterId, ErrorCode.INVALID_CURSOR);
        // Không cho phép truyền cả beforeId và afterId trong cùng một request
        if (beforeId != null && afterId != null) {
            throw new BusinessException(ErrorCode.INVALID_CURSOR);
        }

        Conversation conversation = conversationRepository.findDetailById(conversationId)
                .orElseThrow(() -> new BusinessException(ErrorCode.CONVERSATION_NOT_FOUND));
        if (!conversation.hasParticipant(currentUserId)) {
            throw new BusinessException(ErrorCode.CONVERSATION_NOT_FOUND);
        }

        List<Message> fetched;
        boolean isAfterMode = afterId != null;
        if (isAfterMode) {
            fetched = messageRepository.findMessagesAfter(
                    conversationId,
                    afterId,
                    PageRequest.of(0, limit + 1)
            );
        } else if (beforeId != null) {
            fetched = messageRepository.findMessagesBefore(
                    conversationId,
                    beforeId,
                    PageRequest.of(0, limit + 1)
            );
        } else {
            fetched = messageRepository.findLatestMessages(
                    conversationId,
                    PageRequest.of(0, limit + 1)
            );
        }

        boolean hasMore = fetched.size() > limit;
        List<Message> sliced = new ArrayList<>(
                hasMore ? fetched.subList(0, limit) : fetched
        );

        // Chế độ mặc định và beforeId truy vấn DESC -> đảo lại để luôn trả cũ -> mới cho UI
        if (!isAfterMode) {
            Collections.reverse(sliced);
        }

        Set<Long> viewableBuyerListingIds = loadViewableBuyerListingIds(sliced, currentUserId);
        Map<Long, String> listingThumbnails = loadListingThumbnails(sliced, currentUserId, viewableBuyerListingIds);
        List<ChatMessageResponse> items = sliced.stream()
                .map(m -> toMessageResponse(m, currentUserId, listingThumbnails, viewableBuyerListingIds))
                .toList();

        Long nextBeforeId = (!isAfterMode && hasMore && !items.isEmpty())
                ? items.get(0).id()
                : null;
        Long nextAfterId = (isAfterMode && hasMore && !items.isEmpty())
                ? items.get(items.size() - 1).id()
                : null;
        Long lastId = items.isEmpty() ? null : items.get(items.size() - 1).id();

        return new MessageHistoryResponse(
                items,
                hasMore,
                nextBeforeId,
                nextAfterId,
                lastId
        );
    }

    // =========================================================================
    // F03 — POST /api/v1/messages (Gửi tin nhắn, tự tạo hội thoại nếu chưa có)
    // =========================================================================
    @Transactional
    public SendResult sendMessage(
            Long senderId,
            SendMessageRequest request
    ) {
        if (request == null) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        }

        // 1. Validate định dạng cơ bản của payload trước khi truy vấn DB
        boolean hasRecipient = request.recipientId() != null;
        boolean hasConversation = request.conversationId() != null;
        if (hasRecipient == hasConversation) {
            throw new BusinessException(ErrorCode.INVALID_TARGET);
        }
        if ((hasRecipient && request.recipientId() <= 0)
                || (hasConversation && request.conversationId() <= 0)) {
            throw new BusinessException(ErrorCode.INVALID_TARGET);
        }

        String clientMessageId = parseRequiredUuid(request.clientMessageId());
        String textContent = normalizeMessageText(request.textContent());

        List<String> imageTokens = request.imageUploadTokens() == null
                ? List.of()
                : request.imageUploadTokens();
        if (imageTokens.size() > MAX_IMAGES_PER_MESSAGE) {
            throw new BusinessException(ErrorCode.TOO_MANY_IMAGES);
        }

        Long listingId = request.listingId();
        if (listingId != null && listingId <= 0) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        }

        // Phải có ít nhất 1 trong 3 loại nội dung: text, ảnh hoặc thẻ sản phẩm
        if (textContent == null && imageTokens.isEmpty() && listingId == null) {
            throw new BusinessException(ErrorCode.MESSAGE_EMPTY);
        }

        // Chặn rò rỉ thông tin liên hệ/địa chỉ fail-fast trước khi kiểm tra idempotency,
        // khóa tài khoản hay tiêu thụ vé upload ảnh staging.
        contactLeakFilter.validate(textContent);

        // 2. KIỂM TRA IDEMPOTENCY TRƯỚC (kể cả khi user mới bị hạn chế hoặc token ảnh đã promote)
        Message existing = messageRepository
                .findBySender_IdAndClientMessageId(senderId, clientMessageId)
                .orElse(null);
        if (existing != null) {
            verifyRetryMatchesExisting(
                    existing,
                    senderId,
                    request.recipientId(),
                    request.conversationId(),
                    textContent,
                    imageTokens,
                    listingId
            );
            Set<Long> viewableBuyerListingIds = loadViewableBuyerListingIds(List.of(existing), senderId);
            Map<Long, String> thumbnails = loadListingThumbnails(List.of(existing), senderId, viewableBuyerListingIds);
            return new SendResult(
                    new SendMessageResponse(
                            existing.getConversation().getId(),
                            toMessageResponse(existing, senderId, thumbnails, viewableBuyerListingIds)
                    ),
                    false
            );
        }

        // 3. Xác định recipientId bằng projection scalar nếu truyền conversationId
        //    (tránh nạp sẵn entity User vào L1 cache trước khi khóa FOR UPDATE).
        Long recipientId;
        if (hasConversation) {
            ConversationRepository.ParticipantIds participants = conversationRepository
                    .findParticipantIdsById(request.conversationId())
                    .orElseThrow(() -> new BusinessException(ErrorCode.CONVERSATION_NOT_FOUND));
            Long u1 = participants.getUser1Id();
            Long u2 = participants.getUser2Id();
            if (senderId.equals(u1)) {
                recipientId = u2;
            } else if (senderId.equals(u2)) {
                recipientId = u1;
            } else {
                throw new BusinessException(ErrorCode.CONVERSATION_NOT_FOUND);
            }
        } else {
            recipientId = request.recipientId();
            if (senderId.equals(recipientId)) {
                throw new BusinessException(ErrorCode.SELF_CHAT_NOT_ALLOWED);
            }
        }

        // 4. Khóa cả 2 tài khoản theo thứ tự ID tăng dần để chống deadlock
        //    và đồng bộ chặt với luồng hạn chế tài khoản (AdminRestrictionService)
        Long firstUserId = Math.min(senderId, recipientId);
        Long secondUserId = Math.max(senderId, recipientId);

        User firstUser = userRepository.findByIdForUpdate(firstUserId).orElse(null);
        User secondUser = userRepository.findByIdForUpdate(secondUserId).orElse(null);

        // 4b. Re-check idempotency với khóa PESSIMISTIC_READ (current read) ngay sau khi lấy khóa cặp User
        //     và TRƯỚC khi kiểm tra hạn chế / headObject R2 để xử lý chuẩn retry song song cùng clientMessageId.
        Message concurrentExisting = messageRepository
                .findBySender_IdAndClientMessageIdForUpdate(senderId, clientMessageId)
                .orElse(null);
        if (concurrentExisting != null) {
            verifyRetryMatchesExisting(
                    concurrentExisting,
                    senderId,
                    request.recipientId(),
                    request.conversationId(),
                    textContent,
                    imageTokens,
                    listingId
            );
            Set<Long> viewableBuyerListingIds = loadViewableBuyerListingIds(List.of(concurrentExisting), senderId);
            Map<Long, String> thumbnails = loadListingThumbnails(List.of(concurrentExisting), senderId, viewableBuyerListingIds);
            return new SendResult(
                    new SendMessageResponse(
                            concurrentExisting.getConversation().getId(),
                            toMessageResponse(concurrentExisting, senderId, thumbnails, viewableBuyerListingIds)
                    ),
                    false
            );
        }

        User sender = senderId.equals(firstUserId) ? firstUser : secondUser;
        User recipient = recipientId.equals(firstUserId) ? firstUser : secondUser;

        if (sender == null) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED);
        }
        if (sender.getRole() != User.Role.USER) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
        if (!sender.isEmailVerified()
                || sender.getStatus() == User.Status.PENDING_VERIFICATION) {
            throw new BusinessException(ErrorCode.ACCOUNT_NOT_VERIFIED);
        }
        if (sender.getStatus() != User.Status.ACTIVE) {
            throw new BusinessException(ErrorCode.ACCOUNT_RESTRICTED);
        }

        if (recipient == null
                || recipient.getRole() != User.Role.USER
                || recipient.getStatus() == User.Status.PENDING_VERIFICATION) {
            throw new BusinessException(ErrorCode.RECIPIENT_NOT_FOUND);
        }
        // Nếu đối phương đang bị hạn chế thì không được gửi tin nhắn mới
        if (recipient.getStatus() != User.Status.ACTIVE) {
            throw new BusinessException(ErrorCode.CHAT_FORBIDDEN);
        }

        // 5. Kiểm tra thẻ sản phẩm đính kèm (nếu có)
        ProductListing sharedListing = null;
        if (listingId != null) {
            sharedListing = listingRepository.findById(listingId)
                    .orElseThrow(() -> new BusinessException(ErrorCode.LISTING_NOT_FOUND));
            if (sharedListing.isDeleted()) {
                throw new BusinessException(ErrorCode.LISTING_NOT_FOUND);
            }
            // Không làm lộ sự tồn tại bài bị ẩn của người khác qua mã 422
            boolean isOwner = sharedListing.getSeller().getId().equals(senderId);
            if (!isOwner && (sharedListing.isAdminHidden()
                    || sharedListing.getStatus() == ListingStatus.HIDDEN
                    || sharedListing.getSeller().getStatus() != User.Status.ACTIVE)) {
                throw new BusinessException(ErrorCode.LISTING_NOT_FOUND);
            }
            if (!isListingShareable(sharedListing)) {
                throw new BusinessException(ErrorCode.LISTING_NOT_SHAREABLE);
            }
        }

        // 6. Kiểm tra và chuẩn bị vé upload ảnh (có check R2)
        List<MediaService.ChatImageTicket> imageTickets =
                validateChatImageTokens(imageTokens, senderId, true);
        List<String> imageKeys = imageTickets.stream()
                .map(MediaService.ChatImageTicket::destinationKey)
                .toList();

        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC)
                .truncatedTo(ChronoUnit.MILLIS);

        // 7. Tìm hoặc tạo mới hội thoại (đã khóa cặp user nên không thể tạo trùng)
        Conversation conversation = conversationRepository
                .findByPairForUpdate(firstUserId, secondUserId)
                .orElseGet(() -> conversationRepository.saveAndFlush(
                        Conversation.create(firstUser, secondUser, now)
                ));

        // 8. Lưu tin nhắn mới và cập nhật updated_at của hội thoại
        Message message = Message.create(
                conversation,
                sender,
                textContent,
                imageKeys,
                sharedListing,
                clientMessageId,
                now
        );
        try {
            message = messageRepository.saveAndFlush(message);
        } catch (DataIntegrityViolationException ex) {
            if (isClientMessageIdConflict(ex)) {
                throw new BusinessException(ErrorCode.CLIENT_MESSAGE_ID_REUSED);
            }
            throw ex;
        }

        conversation.touch(now);
        conversationRepository.saveAndFlush(conversation);

        // 9. Promote ảnh từ staging sang thư mục chính thức sau khi DB đã ghi nhận
        for (MediaService.ChatImageTicket ticket : imageTickets) {
            mediaService.promoteChatImage(ticket);
        }

        // 10. Đăng ký đẩy sự kiện WebSocket CHỈ SAU KHI TRANSACTION COMMIT
        //     Dùng ISO_OFFSET_DATE_TIME để luôn giữ đầy đủ phần giây (:00) khớp REST JSON.
        Long convId = conversation.getId();
        Long msgId = message.getId();
        String sentAtIso = DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(utc(message.getSentAt()));
        List<Long> participants = List.of(senderId, recipientId);

        publishAfterCommit(() -> {
            Map<String, Object> createdEvent = new LinkedHashMap<>();
            createdEvent.put("type", "message.created");
            createdEvent.put("conversationId", convId);
            createdEvent.put("messageId", msgId);
            createdEvent.put("senderId", senderId);
            createdEvent.put("sentAt", sentAtIso);
            webSocketHandler.sendEventToUsers(participants, createdEvent);

            Map<String, Object> convEvent = new LinkedHashMap<>();
            convEvent.put("type", "conversation.updated");
            convEvent.put("conversationId", convId);
            webSocketHandler.sendEventToUsers(participants, convEvent);
        });

        Set<Long> viewableBuyerListingIds = loadViewableBuyerListingIds(List.of(message), senderId);
        Map<Long, String> thumbnails = loadListingThumbnails(List.of(message), senderId, viewableBuyerListingIds);
        return new SendResult(
                new SendMessageResponse(
                        convId,
                        toMessageResponse(message, senderId, thumbnails, viewableBuyerListingIds)
                ),
                true
        );
    }

    // =========================================================================
    // F04 — POST /api/v1/conversations/{conversationId}/read (Đánh dấu đã xem)
    // =========================================================================
    @Transactional
    public MarkConversationReadResponse markAsRead(
            Long currentUserId,
            String rawConversationId,
            MarkConversationReadRequest request
    ) {
        requireChatReader(currentUserId);
        Long conversationId = parsePositiveId(rawConversationId, ErrorCode.INVALID_CONVERSATION_ID);

        if (request == null || request.upToMessageId() == null || request.upToMessageId() <= 0) {
            throw new BusinessException(ErrorCode.INVALID_MESSAGE_ID);
        }
        Long upToMessageId = request.upToMessageId();

        Conversation conversation = conversationRepository.findDetailById(conversationId)
                .orElseThrow(() -> new BusinessException(ErrorCode.CONVERSATION_NOT_FOUND));
        if (!conversation.hasParticipant(currentUserId)) {
            throw new BusinessException(ErrorCode.CONVERSATION_NOT_FOUND);
        }

        if (!messageRepository.existsByIdAndConversation_Id(upToMessageId, conversationId)) {
            throw new BusinessException(ErrorCode.MESSAGE_NOT_IN_CONVERSATION);
        }

        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC)
                .truncatedTo(ChronoUnit.MILLIS);

        // Chỉ đánh dấu tin nhắn của đối phương gửi có id <= upToMessageId và chưa xem
        int newlyMarked = messageRepository.markMessagesAsSeen(
                conversationId,
                currentUserId,
                upToMessageId,
                now
        );
        long remainingUnread = messageRepository.countUnreadInConversation(
                conversationId,
                currentUserId
        );

        // Chỉ đẩy sự kiện message.seen nếu thực sự có ít nhất 1 tin chuyển từ SENT -> SEEN
        if (newlyMarked > 0) {
            Long otherUserId = conversation.getOtherUser(currentUserId).getId();
            String seenAtIso = DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(utc(now));
            List<Long> recipients = List.of(otherUserId, currentUserId);

            publishAfterCommit(() -> {
                Map<String, Object> seenEvent = new LinkedHashMap<>();
                seenEvent.put("type", "message.seen");
                seenEvent.put("conversationId", conversationId);
                seenEvent.put("upToMessageId", upToMessageId);
                seenEvent.put("readerId", currentUserId);
                seenEvent.put("seenAt", seenAtIso);
                webSocketHandler.sendEventToUsers(recipients, seenEvent);
            });
        }

        return new MarkConversationReadResponse(
                conversationId,
                upToMessageId,
                newlyMarked,
                remainingUnread,
                utc(now)
        );
    }

    // =========================================================================
    // Helper methods
    // =========================================================================

    /**
     * Mọi USER đã xác minh (kể cả RESTRICTED) được đọc lịch sử và đánh dấu xem hội thoại.
     * ADMIN không có quyền giám sát Chat C2C.
     */
    private User requireChatReader(Long userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHORIZED));
        if (user.getRole() != User.Role.USER) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
        if (!user.isEmailVerified()
                || user.getStatus() == User.Status.PENDING_VERIFICATION) {
            throw new BusinessException(ErrorCode.ACCOUNT_NOT_VERIFIED);
        }
        return user;
    }

    /**
     * Đối chiếu retry cùng clientMessageId với tin nhắn đã lưu; nếu khác nội dung/đích -> 409.
     */
    private void verifyRetryMatchesExisting(
            Message existing,
            Long senderId,
            Long requestedRecipientId,
            Long requestedConversationId,
            String textContent,
            List<String> imageTokens,
            Long listingId
    ) {
        if (requestedConversationId != null
                && !existing.getConversation().getId().equals(requestedConversationId)) {
            throw new BusinessException(ErrorCode.CLIENT_MESSAGE_ID_REUSED);
        }
        if (requestedRecipientId != null) {
            Long existingOtherId = existing.getConversation().getOtherUser(senderId).getId();
            if (!existingOtherId.equals(requestedRecipientId)) {
                throw new BusinessException(ErrorCode.CLIENT_MESSAGE_ID_REUSED);
            }
        }
        if (!Objects.equals(existing.getTextContent(), textContent)) {
            throw new BusinessException(ErrorCode.CLIENT_MESSAGE_ID_REUSED);
        }
        Long existingListingId = existing.getListing() == null
                ? null
                : existing.getListing().getId();
        if (!Objects.equals(existingListingId, listingId)) {
            throw new BusinessException(ErrorCode.CLIENT_MESSAGE_ID_REUSED);
        }

        // So sánh danh sách ảnh đích mà không yêu cầu file staging còn tồn tại trên R2
        List<String> requestedImageKeys = validateChatImageTokens(
                imageTokens,
                senderId,
                false
        ).stream()
                .map(MediaService.ChatImageTicket::destinationKey)
                .toList();
        List<String> existingImages = existing.getImageUrls() == null
                ? List.of()
                : existing.getImageUrls();
        if (!existingImages.equals(requestedImageKeys)) {
            throw new BusinessException(ErrorCode.CLIENT_MESSAGE_ID_REUSED);
        }
    }

    private List<MediaService.ChatImageTicket> validateChatImageTokens(
            List<String> tokens,
            Long userId,
            boolean checkStorage
    ) {
        if (tokens == null || tokens.isEmpty()) {
            return List.of();
        }
        List<MediaService.ChatImageTicket> tickets = new ArrayList<>();
        Set<String> seenKeys = new HashSet<>();
        for (String token : tokens) {
            MediaService.ChatImageTicket ticket =
                    mediaService.validateChatImageTicket(token, userId, checkStorage);
            if (!seenKeys.add(ticket.destinationKey())) {
                throw new BusinessException(ErrorCode.UPLOAD_TOKEN_INVALID);
            }
            tickets.add(ticket);
        }
        return tickets;
    }

    /**
     * Bài được phép đính kèm làm thẻ mới trong Chat: AVAILABLE hoặc SOLD còn công khai.
     */
    private static boolean isListingShareable(ProductListing listing) {
        return !listing.isDeleted()
                && !listing.isAdminHidden()
                && listing.getHiddenReasonType() == null
                && listing.getSeller().getStatus() == User.Status.ACTIVE
                && (listing.getStatus() == ListingStatus.AVAILABLE
                || listing.getStatus() == ListingStatus.SOLD);
    }

    /**
     * Truy vấn lô các listingId mà viewerId có đơn xem được theo quy tắc B03 (tránh N+1).
     * Chỉ truy vấn các bài chưa xóa, không phải chủ bài, không bị ADMIN ẩn, không công khai sẵn
     * và đang ở trạng thái IN_TRANSACTION hoặc SOLD.
     */
    private Set<Long> loadViewableBuyerListingIds(
            Collection<Message> messages,
            Long viewerId
    ) {
        Set<Long> candidateIds = new HashSet<>();
        for (Message message : messages) {
            ProductListing listing = message.getListing();
            if (listing == null || listing.isDeleted() || listing.isAdminHidden()) {
                continue;
            }
            if (listing.getSeller().getId().equals(viewerId)) {
                continue;
            }
            boolean publicVisible = listing.getSeller().getStatus() == User.Status.ACTIVE
                    && (listing.getStatus() == ListingStatus.AVAILABLE
                    || listing.getStatus() == ListingStatus.SOLD);
            if (publicVisible) {
                continue;
            }
            if (listing.getStatus() == ListingStatus.IN_TRANSACTION
                    || listing.getStatus() == ListingStatus.SOLD) {
                candidateIds.add(listing.getId());
            }
        }
        if (candidateIds.isEmpty()) {
            return Set.of();
        }
        return new HashSet<>(
                listingRepository.findViewableListingIdsForBuyer(candidateIds, viewerId)
        );
    }

    /**
     * Khả năng mở thẻ sản phẩm khi đọc lại lịch sử tin nhắn, đồng bộ hoàn toàn với B03 (ListingService.getDetail).
     */
    private static boolean isListingAccessibleToViewer(
            ProductListing listing,
            Long viewerId,
            Set<Long> viewableBuyerListingIds
    ) {
        if (listing.isDeleted()) {
            return false;
        }
        if (listing.getSeller().getId().equals(viewerId)) {
            return true;
        }
        if (listing.isAdminHidden()) {
            return false;
        }
        boolean publicVisible = listing.getSeller().getStatus() == User.Status.ACTIVE
                && (listing.getStatus() == ListingStatus.AVAILABLE
                || listing.getStatus() == ListingStatus.SOLD);
        if (publicVisible) {
            return true;
        }
        boolean viewableOrderStatus = listing.getStatus() == ListingStatus.IN_TRANSACTION
                || listing.getStatus() == ListingStatus.SOLD;
        return viewableOrderStatus && viewableBuyerListingIds.contains(listing.getId());
    }

    /**
     * Chỉ nạp ảnh bìa cho các bài đăng người xem được phép truy cập, dùng HashMap bỏ qua URL null để tránh NPE.
     */
    private Map<Long, String> loadListingThumbnails(
            Collection<Message> messages,
            Long viewerId,
            Set<Long> viewableBuyerListingIds
    ) {
        Set<Long> listingIds = messages.stream()
                .map(Message::getListing)
                .filter(Objects::nonNull)
                .filter(listing -> isListingAccessibleToViewer(listing, viewerId, viewableBuyerListingIds))
                .map(ProductListing::getId)
                .collect(Collectors.toSet());
        if (listingIds.isEmpty()) {
            return Map.of();
        }
        Map<Long, String> thumbnails = new HashMap<>();
        for (ListingImage img : listingImageRepository.findCoverImages(listingIds)) {
            if (thumbnails.containsKey(img.getListingId())) {
                continue;
            }
            String url = mediaService.presignImageUrl(img.getImageUrl());
            if (url != null) {
                thumbnails.put(img.getListingId(), url);
            }
        }
        return thumbnails;
    }

    private ChatMessageResponse toMessageResponse(
            Message message,
            Long viewerId,
            Map<Long, String> listingThumbnails,
            Set<Long> viewableBuyerListingIds
    ) {
        List<String> presignedImages = message.getImageUrls() == null
                ? List.of()
                : message.getImageUrls().stream()
                .map(mediaService::presignChatImageUrl)
                .filter(Objects::nonNull)
                .toList();

        ChatMessageResponse.SharedListingRef listingRef = null;
        ProductListing listing = message.getListing();
        if (listing != null) {
            boolean accessible = isListingAccessibleToViewer(listing, viewerId, viewableBuyerListingIds);
            listingRef = new ChatMessageResponse.SharedListingRef(
                    listing.getId(),
                    accessible ? listing.getTitle() : null,
                    accessible ? listing.getStatus() : null,
                    accessible,
                    accessible ? listingThumbnails.get(listing.getId()) : null
            );
        }

        return new ChatMessageResponse(
                message.getId(),
                message.getConversation().getId(),
                message.getSender().getId(),
                message.getClientMessageId(),
                message.getTextContent(),
                presignedImages,
                listingRef,
                utc(message.getSentAt()),
                utc(message.getSeenAt()),
                message.getDisplayStatus()
        );
    }

    private static String buildPreviewText(Message message) {
        if (message.getTextContent() != null && !message.getTextContent().isBlank()) {
            return message.getTextContent();
        }
        if (message.getImageUrls() != null && !message.getImageUrls().isEmpty()) {
            return "Đã gửi ảnh";
        }
        return "Đã chia sẻ sản phẩm";
    }

    private static void publishAfterCommit(Runnable action) {
        Runnable safeAction = () -> {
            try {
                action.run();
            } catch (RuntimeException ex) {
                log.warn("Post-commit WebSocket dispatch failed", ex);
            }
        };
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(
                    new TransactionSynchronization() {
                        @Override
                        public void afterCommit() {
                            safeAction.run();
                        }
                    }
            );
        } else {
            safeAction.run();
        }
    }

    private record ConversationCursor(LocalDateTime updatedAt, Long id) {}

    private static String encodeConversationCursor(LocalDateTime updatedAt, Long id) {
        String raw = updatedAt.atOffset(ZoneOffset.UTC) + "|" + id;
        return Base64.getUrlEncoder()
                .withoutPadding()
                .encodeToString(raw.getBytes(StandardCharsets.UTF_8));
    }

    private static ConversationCursor parseConversationCursor(String rawCursor) {
        if (rawCursor == null || rawCursor.isBlank()) {
            return null;
        }
        try {
            String decoded = new String(
                    Base64.getUrlDecoder().decode(rawCursor.trim()),
                    StandardCharsets.UTF_8
            );
            String[] parts = decoded.split("\\|", -1);
            if (parts.length != 2) {
                throw new BusinessException(ErrorCode.INVALID_CURSOR);
            }
            LocalDateTime updatedAt = OffsetDateTime.parse(parts[0])
                    .withOffsetSameInstant(ZoneOffset.UTC)
                    .toLocalDateTime()
                    .truncatedTo(ChronoUnit.MILLIS);
            // Chặn năm ngoài miền DATETIME(3) của MySQL (1000..9999)
            if (updatedAt.getYear() < 1000 || updatedAt.getYear() > 9999) {
                throw new BusinessException(ErrorCode.INVALID_CURSOR);
            }
            long id = Long.parseLong(parts[1]);
            if (id <= 0) {
                throw new BusinessException(ErrorCode.INVALID_CURSOR);
            }
            return new ConversationCursor(updatedAt, id);
        } catch (BusinessException ex) {
            throw ex;
        } catch (IllegalArgumentException | DateTimeParseException ex) {
            throw new BusinessException(ErrorCode.INVALID_CURSOR);
        }
    }

    private static String parseRequiredUuid(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new BusinessException(ErrorCode.INVALID_CLIENT_MESSAGE_ID);
        }
        String trimmed = raw.trim();
        if (trimmed.length() != 36) {
            throw new BusinessException(ErrorCode.INVALID_CLIENT_MESSAGE_ID);
        }
        try {
            return UUID.fromString(trimmed).toString();
        } catch (IllegalArgumentException ex) {
            throw new BusinessException(ErrorCode.INVALID_CLIENT_MESSAGE_ID);
        }
    }

    private static String normalizeMessageText(String raw) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        if (trimmed.length() > MAX_TEXT_LENGTH) {
            throw new BusinessException(ErrorCode.MESSAGE_TOO_LONG);
        }
        return trimmed;
    }

    private static Long parsePositiveId(String raw, ErrorCode errorCode) {
        if (raw == null || !raw.matches("[0-9]+")) {
            throw new BusinessException(errorCode);
        }
        try {
            long id = Long.parseLong(raw);
            if (id > 0) {
                return id;
            }
        } catch (NumberFormatException ignored) {
        }
        throw new BusinessException(errorCode);
    }

    private static Long parseOptionalPositiveId(String raw, ErrorCode errorCode) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        return parsePositiveId(raw.trim(), errorCode);
    }

    private static boolean isClientMessageIdConflict(DataIntegrityViolationException ex) {
        Throwable cause = ex;
        while (cause != null) {
            if (cause instanceof SQLException sql
                    && sql.getErrorCode() == 1062
                    && sql.getMessage() != null
                    && sql.getMessage().contains("uq_messages_sender_client")) {
                return true;
            }
            cause = cause.getCause();
        }
        return false;
    }

    private static OffsetDateTime utc(LocalDateTime value) {
        return value == null ? null : value.atOffset(ZoneOffset.UTC);
    }
}
package com.revo.backend.chat.controller;

import com.revo.backend.chat.dto.ConversationListResponse;
import com.revo.backend.chat.dto.MarkConversationReadRequest;
import com.revo.backend.chat.dto.MarkConversationReadResponse;
import com.revo.backend.chat.dto.MessageHistoryResponse;
import com.revo.backend.chat.dto.SendMessageRequest;
import com.revo.backend.chat.dto.SendMessageResponse;
import com.revo.backend.chat.service.ChatService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
public class ChatController {

    private final ChatService chatService;

    public ChatController(ChatService chatService) {
        this.chatService = chatService;
    }

    /**
     * F01: Danh sách hội thoại của người dùng hiện tại (phân trang bằng opaque cursor).
     */
    @GetMapping("/conversations")
    public ConversationListResponse getConversations(
            @RequestParam(required = false) Integer limit,
            @RequestParam(required = false) String cursor,
            @AuthenticationPrincipal Jwt jwt
    ) {
        Long userId = Long.parseLong(jwt.getSubject());
        return chatService.getConversations(userId, limit, cursor);
    }

    /**
     * F02: Lấy lịch sử tin nhắn trong hội thoại (hỗ trợ beforeId hoặc afterId).
     */
    @GetMapping("/conversations/{conversationId}/messages")
    public MessageHistoryResponse getMessages(
            @PathVariable String conversationId,
            @RequestParam(required = false) Integer limit,
            @RequestParam(required = false) String beforeId,
            @RequestParam(required = false) String afterId,
            @AuthenticationPrincipal Jwt jwt
    ) {
        Long userId = Long.parseLong(jwt.getSubject());
        return chatService.getMessages(
                userId,
                conversationId,
                limit,
                beforeId,
                afterId
        );
    }

    /**
     * F03: Gửi tin nhắn mới (tự tạo hội thoại nếu gửi lần đầu tới recipientId).
     * Trả 201 nếu tạo mới, 200 nếu là retry hợp lệ cùng clientMessageId.
     */
    @PostMapping("/messages")
    public ResponseEntity<SendMessageResponse> sendMessage(
            @RequestBody(required = false) SendMessageRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        Long userId = Long.parseLong(jwt.getSubject());
        ChatService.SendResult result = chatService.sendMessage(userId, request);
        return ResponseEntity
                .status(result.created() ? HttpStatus.CREATED : HttpStatus.OK)
                .body(result.body());
    }

    /**
     * F04: Đánh dấu đã xem các tin nhắn do đối phương gửi tới mốc upToMessageId.
     */
    @PostMapping("/conversations/{conversationId}/read")
    public MarkConversationReadResponse markAsRead(
            @PathVariable String conversationId,
            @RequestBody(required = false) MarkConversationReadRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        Long userId = Long.parseLong(jwt.getSubject());
        return chatService.markAsRead(userId, conversationId, request);
    }
}
package com.revo.backend.chat.dto;

public record SendMessageResponse(
        Long conversationId,
        ChatMessageResponse message
) {}
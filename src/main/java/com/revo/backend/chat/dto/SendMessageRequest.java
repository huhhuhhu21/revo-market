package com.revo.backend.chat.dto;

import java.util.List;

public record SendMessageRequest(
        Long recipientId,
        Long conversationId,
        String clientMessageId,
        String textContent,
        List<String> imageUploadTokens,
        Long listingId
) {}
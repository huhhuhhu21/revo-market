package com.revo.backend.chat.dto;

public record MarkConversationReadRequest(
        Long upToMessageId
) {}
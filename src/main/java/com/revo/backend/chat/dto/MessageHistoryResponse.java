package com.revo.backend.chat.dto;

import java.util.List;

public record MessageHistoryResponse(
        List<ChatMessageResponse> items,
        boolean hasMore,
        Long nextBeforeId,
        Long nextAfterId,
        Long lastId
) {}
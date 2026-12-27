package com.revo.backend.chat.dto;

import java.util.List;

/**
 * Hợp đồng API F02 dùng {@code hasMore} cho phân trang cursor tin nhắn hai chiều
 * (khác với {@code hasNext} ở F01 danh sách hội thoại); giữ nguyên để tương thích client.
 */
public record MessageHistoryResponse(
        List<ChatMessageResponse> items,
        boolean hasMore,
        Long nextBeforeId,
        Long nextAfterId,
        Long lastId
) {}
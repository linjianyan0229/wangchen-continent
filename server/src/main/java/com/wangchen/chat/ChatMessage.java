package com.wangchen.chat;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;

public record ChatMessage(long id, String channel, Long senderId, String senderName,
                          String content, Instant createdAt,
                          @JsonInclude(JsonInclude.Include.NON_NULL) Long targetId) {
    public ChatMessage(long id, String channel, Long senderId, String senderName, String content, Instant createdAt) {
        this(id, channel, senderId, senderName, content, createdAt, null);
    }
}

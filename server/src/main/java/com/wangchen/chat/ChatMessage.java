package com.wangchen.chat;

import java.time.Instant;

public record ChatMessage(long id, String channel, Long senderId, String senderName,
                          String content, Instant createdAt) { }

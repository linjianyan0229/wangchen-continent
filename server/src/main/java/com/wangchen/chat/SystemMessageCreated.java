package com.wangchen.chat;

/** Consume with a transactional AFTER_COMMIT listener so rolled-back messages never broadcast. */
public record SystemMessageCreated(ChatMessage message) { }

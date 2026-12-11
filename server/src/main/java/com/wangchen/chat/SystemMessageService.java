package com.wangchen.chat;

import com.wangchen.common.TimeProvider;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SystemMessageService {
    private final JdbcTemplate jdbc;
    private final TimeProvider time;
    private final ApplicationEventPublisher events;

    public SystemMessageService(JdbcTemplate jdbc, TimeProvider time, ApplicationEventPublisher events) {
        this.jdbc = jdbc;
        this.time = time;
        this.events = events;
    }

    @Transactional(propagation = Propagation.REQUIRED)
    public ChatMessage announce(String content) {
        String validated = ChatContent.validate(content);
        ChatMessage message = ChatMessagePersistence.insert(jdbc, "SYSTEM", null, "天道传闻", validated, time.now());
        events.publishEvent(new SystemMessageCreated(message));
        return message;
    }
}

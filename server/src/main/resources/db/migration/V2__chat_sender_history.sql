-- Serial sender checks use this index after acquiring the player's row lock.
CREATE INDEX idx_chat_sender_channel_time
    ON chat_messages(sender_id, channel, created_at DESC, id DESC);

-- Cursor pagination orders by ID; the original channel/target/time index cannot do this.
CREATE INDEX idx_chat_channel_id
    ON chat_messages(channel, id DESC);

CREATE TABLE IF NOT EXISTS conversations (
    id UUID PRIMARY KEY,
    participant1_id VARCHAR(255) NOT NULL,
    participant1_email VARCHAR(255) NOT NULL,
    participant2_id VARCHAR(255) NOT NULL,
    participant2_email VARCHAR(255) NOT NULL,
    last_message_content VARCHAR(1000),
    last_message_timestamp TIMESTAMP WITH TIME ZONE,
    participant1_unread_count BIGINT NOT NULL DEFAULT 0,
    participant2_unread_count BIGINT NOT NULL DEFAULT 0,
    version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uk_conversation_participants UNIQUE (participant1_id, participant2_id)
);

CREATE INDEX IF NOT EXISTS idx_conv_p1 ON conversations (participant1_id);
CREATE INDEX IF NOT EXISTS idx_conv_p2 ON conversations (participant2_id);
CREATE INDEX IF NOT EXISTS idx_conv_updated ON conversations (updated_at);

CREATE TABLE IF NOT EXISTS processed_messages (
    id UUID PRIMARY KEY,
    idempotency_key VARCHAR(200) NOT NULL,
    message_id UUID NOT NULL,
    conversation_id UUID NOT NULL,
    sender_id VARCHAR(255) NOT NULL,
    sender_email VARCHAR(255),
    recipient_id VARCHAR(255),
    recipient_email VARCHAR(255),
    content VARCHAR(4000),
    status VARCHAR(255),
    sent_at TIMESTAMP WITH TIME ZONE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uk_processed_sender_idempotency UNIQUE (sender_id, idempotency_key)
);

CREATE INDEX IF NOT EXISTS idx_processed_created_at ON processed_messages (created_at);

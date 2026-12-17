CREATE TABLE notification_logs (
    id UUID PRIMARY KEY,
    message_id UUID NOT NULL,
    conversation_id UUID,
    sender_id VARCHAR(255),
    sender_email VARCHAR(255),
    recipient_id VARCHAR(255),
    recipient_email VARCHAR(255) NOT NULL,
    subject VARCHAR(500) NOT NULL,
    status VARCHAR(32) NOT NULL,
    details VARCHAR(1000),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uk_notification_message_id UNIQUE (message_id)
);

CREATE INDEX idx_notification_recipient_id_created
    ON notification_logs (recipient_id, created_at DESC);

CREATE INDEX idx_notification_recipient_email_created
    ON notification_logs (recipient_email, created_at DESC);

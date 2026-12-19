CREATE TABLE IF NOT EXISTS android_missed_calls (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    event_id VARCHAR(80) NOT NULL,
    owner_number VARCHAR(40) NOT NULL,
    caller_number VARCHAR(80) NOT NULL,
    caller_name VARCHAR(190) NULL,
    call_time_epoch_ms BIGINT UNSIGNED NOT NULL,
    received_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uq_android_event_owner (event_id, owner_number),
    KEY idx_android_owner_time (owner_number, call_time_epoch_ms),
    KEY idx_android_caller (caller_number)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

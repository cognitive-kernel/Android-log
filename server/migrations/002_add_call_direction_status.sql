-- Apply once to an existing android_missed_calls table before deploying the updated API.
ALTER TABLE android_missed_calls
    ADD COLUMN call_direction VARCHAR(10) NOT NULL DEFAULT 'INCOMING' AFTER call_time_epoch_ms,
    ADD COLUMN call_status VARCHAR(10) NOT NULL DEFAULT 'MISSED' AFTER call_direction,
    ADD KEY idx_android_direction_status (call_direction, call_status);

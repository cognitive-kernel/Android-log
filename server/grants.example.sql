-- Run as a MySQL administrator after creating android_missed_calls.
-- Replace the password and restrict the host instead of '%' where possible.
CREATE USER IF NOT EXISTS 'android_log_app'@'%' IDENTIFIED BY 'REPLACE_WITH_A_LONG_RANDOM_PASSWORD';
GRANT SELECT, INSERT ON asteriskcdrdb.android_missed_calls TO 'android_log_app'@'%';
FLUSH PRIVILEGES;

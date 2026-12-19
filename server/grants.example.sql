-- Run as a MySQL administrator after creating android_missed_calls.
-- Replace the password and restrict the Host instead of '%' where possible.
CREATE USER IF NOT EXISTS 'android_log_app'@'%' IDENTIFIED BY 'REPLACE_WITH_A_LONG_RANDOM_PASSWORD';
GRANT SELECT, INSERT ON asteriskcdrdb.android_missed_calls TO 'android_log_app'@'%';

-- The supplied Issabel PHP report connects as cdr_report (read-only).
-- Grant SELECT on this new table to that existing account as well.
-- Replace 192.168.1.76 with the exact Host part of the existing cdr_report MySQL account:
-- GRANT SELECT ON asteriskcdrdb.android_missed_calls TO 'cdr_report'@'192.168.1.76';

FLUSH PRIVILEGES;

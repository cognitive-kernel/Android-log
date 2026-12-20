<?php
declare(strict_types=1);
// Copy to config.php and keep it outside the public web root when possible.
return [
    'dsn' => 'mysql:host=192.168.1.8;port=3306;dbname=asteriskcdrdb;charset=utf8mb4',
    'db_user' => 'android_log_app',
    'db_pass' => 'CHANGE_ME',
    'api_token' => 'REPLACE_WITH_AT_LEAST_32_RANDOM_BYTES',
    'admin_delete_token' => 'SET_A_DIFFERENT_STRONG_RANDOM_SECRET',
    'timezone' => 'Asia/Tehran',
];

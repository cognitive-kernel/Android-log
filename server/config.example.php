<?php
declare(strict_types=1);
// Copy to config.php and set a long random token. Keep config.php outside public web root when possible.
return [
    'dsn' => 'mysql:host=127.0.0.1;port=3306;dbname=asteriskcdrdb;charset=utf8mb4',
    'db_user' => 'cdr_report',
    'db_pass' => 'CHANGE_ME',
    'api_token' => 'REPLACE_WITH_AT_LEAST_32_RANDOM_BYTES',
    'timezone' => 'Asia/Tehran',
];

<?php
declare(strict_types=1);

$configPath = getenv('ANDROID_LOG_CONFIG') ?: dirname(__DIR__) . '/config.php';
if (!is_file($configPath)) {
    http_response_code(500);
    exit;
}
$config = require $configPath;

header('Content-Type: application/json; charset=utf-8');

if (($_SERVER['REQUEST_METHOD'] ?? '') !== 'POST') {
    http_response_code(405);
    echo json_encode(['success' => false]);
    exit;
}

// Apache/PHP configurations expose the Authorization header through different
// server variables. Check the standard variable and common fallbacks.
$auth = (string)($_SERVER['HTTP_AUTHORIZATION'] ?? $_SERVER['REDIRECT_HTTP_AUTHORIZATION'] ?? '');
if ($auth === '' && function_exists('getallheaders')) {
    $headers = getallheaders();
    foreach ($headers as $name => $value) {
        if (strcasecmp((string)$name, 'Authorization') === 0) {
            $auth = (string)$value;
            break;
        }
    }
}

$expectedToken = trim((string)($config['api_token'] ?? ''));
$providedToken = '';
if (preg_match('/^Bearer\\s+(.+)$/i', trim($auth), $matches) === 1) {
    $providedToken = trim($matches[1]);
}

if ($expectedToken === '' || $providedToken === '' || !hash_equals($expectedToken, $providedToken)) {
    http_response_code(401);
    echo json_encode(['success' => false]);
    exit;
}

$body = json_decode(file_get_contents('php://input'), true);
$calls = $body['calls'] ?? null;
if (!is_array($calls) || count($calls) > 200) {
    http_response_code(400);
    echo json_encode(['success' => false, 'error' => 'invalid_payload']);
    exit;
}

try {
    $pdo = new PDO($config['dsn'], $config['db_user'], $config['db_pass'], [
        PDO::ATTR_ERRMODE => PDO::ERRMODE_EXCEPTION,
        PDO::ATTR_EMULATE_PREPARES => false,
    ]);
    $stmt = $pdo->prepare('INSERT IGNORE INTO android_missed_calls (event_id, owner_number, caller_number, caller_name, call_time_epoch_ms, call_direction, call_status) VALUES (?, ?, ?, ?, ?, ?, ?)');
    $accepted = 0;
    foreach ($calls as $call) {
        if (!is_array($call)) continue;
        $eventId = substr((string)($call['event_id'] ?? ''), 0, 80);
        $owner = substr((string)($call['owner_number'] ?? ''), 0, 40);
        $caller = substr((string)($call['caller_number'] ?? ''), 0, 80);
        $name = isset($call['caller_name']) && is_string($call['caller_name']) ? mb_substr($call['caller_name'], 0, 190) : null;
        $time = filter_var($call['call_time_epoch_ms'] ?? null, FILTER_VALIDATE_INT);
        $direction = strtoupper((string)($call['direction'] ?? ''));
        $status = strtoupper((string)($call['status'] ?? ''));
        if ($eventId === '' || $owner === '' || $time === false || $time <= 0) continue;
        if (!in_array($direction, ['INCOMING', 'OUTGOING'], true)) continue;
        if (!in_array($status, ['ANSWERED', 'MISSED'], true)) continue;
        $stmt->execute([$eventId, $owner, $caller, $name, $time, $direction, $status]);
        $accepted++;
    }
    echo json_encode(['success' => true, 'accepted' => $accepted], JSON_UNESCAPED_UNICODE);
} catch (Throwable $e) {
    http_response_code(500);
    echo json_encode(['success' => false, 'error' => 'server_error']);
}

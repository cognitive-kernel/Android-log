<?php
declare(strict_types=1);
$configPath = getenv('ANDROID_LOG_CONFIG') ?: __DIR__ . '/config.php';
if (!is_file($configPath)) { http_response_code(500); exit('تنظیمات گزارش تعریف نشده است.'); }
$config = require $configPath;
try {
    $pdo = new PDO($config['dsn'], $config['db_user'], $config['db_pass'], [PDO::ATTR_ERRMODE=>PDO::ERRMODE_EXCEPTION]);
    $stmt = $pdo->query('SELECT owner_number, caller_number, caller_name, call_time_epoch_ms, received_at FROM android_missed_calls ORDER BY call_time_epoch_ms DESC LIMIT 1000');
    $rows = $stmt->fetchAll(PDO::FETCH_ASSOC);
    $tz = new DateTimeZone($config['timezone'] ?? 'Asia/Tehran');
    $fmt = new IntlDateFormatter('fa_IR@calendar=persian', IntlDateFormatter::MEDIUM, IntlDateFormatter::MEDIUM, $tz, IntlDateFormatter::TRADITIONAL, 'yyyy/MM/dd HH:mm:ss');
} catch (Throwable $e) { http_response_code(500); exit('خطا در دریافت اطلاعات گزارش.'); }
function e($v): string { return htmlspecialchars((string)$v, ENT_QUOTES, 'UTF-8'); }
?><!doctype html>
<html lang="fa" dir="rtl"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>تماس‌های ازدست‌رفته اندروید</title>
<style>
body{font-family:Tahoma,Arial;background:#f3f4f6;color:#111827;margin:0;padding:24px}.wrap{max-width:1200px;margin:auto}h1{font-size:22px}.panel{background:white;border-radius:10px;padding:16px;overflow:auto}table{width:100%;border-collapse:collapse;min-width:720px}th,td{padding:12px;border-bottom:1px solid #e5e7eb;text-align:center;white-space:nowrap}th{background:#1f2937;color:white}tr:hover{background:#f9fafb}.muted{color:#6b7280;font-size:13px}
</style></head><body><main class="wrap"><h1>گزارش تماس‌های ازدست‌رفته</h1><p class="muted">زمان تماس بر اساس منطقه زمانی تنظیم‌شده و تقویم شمسی نمایش داده می‌شود.</p><section class="panel">
<?php if (!$rows): ?><p>تماسی ثبت نشده است.</p><?php else: ?><table><thead><tr><th>شماره صاحب خط</th><th>شماره تماس‌گیرنده</th><th>نام ذخیره‌شده</th><th>زمان تماس (شمسی)</th><th>زمان دریافت در سرور</th></tr></thead><tbody>
<?php foreach ($rows as $row): $date = (new DateTimeImmutable('@' . intdiv((int)$row['call_time_epoch_ms'], 1000)))->setTimezone($tz); ?>
<tr><td><?=e($row['owner_number'])?></td><td><?=e($row['caller_number'])?></td><td><?=e($row['caller_name'] ?? '')?></td><td><?=e($fmt->format($date))?></td><td><?=e($row['received_at'])?></td></tr>
<?php endforeach; ?></tbody></table><?php endif; ?></section></main></body></html>

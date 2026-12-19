<?php
declare(strict_types=1);
$configPath = getenv('ANDROID_LOG_CONFIG') ?: __DIR__ . '/config.php';
if (!is_file($configPath)) { http_response_code(500); exit('تنظیمات گزارش تعریف نشده است.'); }
$config = require $configPath;
$direction = strtoupper((string)($_GET['direction'] ?? ''));
$status = strtoupper((string)($_GET['status'] ?? ''));
if (!in_array($direction, ['', 'INCOMING', 'OUTGOING'], true)) $direction = '';
if (!in_array($status, ['', 'ANSWERED', 'MISSED'], true)) $status = '';
try {
    $pdo = new PDO($config['dsn'], $config['db_user'], $config['db_pass'], [PDO::ATTR_ERRMODE=>PDO::ERRMODE_EXCEPTION]);
    $sql = 'SELECT owner_number, caller_number, caller_name, call_time_epoch_ms, call_direction, call_status, received_at FROM android_missed_calls WHERE 1=1';
    $params = [];
    if ($direction !== '') { $sql .= ' AND call_direction = ?'; $params[] = $direction; }
    if ($status !== '') { $sql .= ' AND call_status = ?'; $params[] = $status; }
    $sql .= ' ORDER BY call_time_epoch_ms DESC LIMIT 1000';
    $stmt = $pdo->prepare($sql);
    $stmt->execute($params);
    $rows = $stmt->fetchAll(PDO::FETCH_ASSOC);
    $tz = new DateTimeZone($config['timezone'] ?? 'Asia/Tehran');
    $fmt = new IntlDateFormatter('fa_IR@calendar=persian', IntlDateFormatter::MEDIUM, IntlDateFormatter::MEDIUM, $tz, IntlDateFormatter::TRADITIONAL, 'yyyy/MM/dd HH:mm:ss');
} catch (Throwable $e) { http_response_code(500); exit('خطا در دریافت اطلاعات گزارش.'); }
function e($v): string { return htmlspecialchars((string)$v, ENT_QUOTES, 'UTF-8'); }
?><!doctype html>
<html lang="fa" dir="rtl"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>گزارش تماس‌ها</title>
<style>
body{font-family:Tahoma,Arial;background:#f3f4f6;color:#111827;margin:0;padding:24px}.wrap{max-width:1300px;margin:auto}h1{font-size:22px}.panel{background:white;border-radius:10px;padding:16px;overflow:auto}.filters{display:flex;gap:12px;flex-wrap:wrap;align-items:end;margin-bottom:16px}.filters label{display:flex;flex-direction:column;gap:6px}.filters select,.filters button{padding:9px;border:1px solid #d1d5db;border-radius:6px;background:white}table{width:100%;border-collapse:collapse;min-width:900px}th,td{padding:12px;border-bottom:1px solid #e5e7eb;text-align:center;white-space:nowrap}th{background:#1f2937;color:white}tr:hover{background:#f9fafb}.muted{color:#6b7280;font-size:13px}
</style></head><body><main class="wrap"><h1>گزارش تماس‌ها</h1><p class="muted">زمان تماس بر اساس منطقه زمانی تنظیم‌شده و تقویم شمسی نمایش داده می‌شود.</p><section class="panel">
<form method="get" class="filters">
<label>جهت تماس<select name="direction"><option value="">همه تماس‌ها</option><option value="INCOMING" <?= $direction==='INCOMING'?'selected':'' ?>>ورودی</option><option value="OUTGOING" <?= $direction==='OUTGOING'?'selected':'' ?>>خروجی</option></select></label>
<label>وضعیت تماس<select name="status"><option value="">همه وضعیت‌ها</option><option value="MISSED" <?= $status==='MISSED'?'selected':'' ?>>ازدست‌رفته / بدون پاسخ</option><option value="ANSWERED" <?= $status==='ANSWERED'?'selected':'' ?>>پاسخ‌داده‌شده</option></select></label>
<button type="submit">اعمال فیلتر</button><a href="report.php">پاک‌کردن فیلترها</a>
</form>
<?php if (!$rows): ?><p>تماسی با فیلترهای انتخاب‌شده ثبت نشده است.</p><?php else: ?><table><thead><tr><th>شماره صاحب خط</th><th>شماره طرف تماس</th><th>نام ذخیره‌شده</th><th>جهت</th><th>وضعیت</th><th>زمان تماس (شمسی)</th><th>زمان دریافت در سرور</th></tr></thead><tbody>
<?php foreach ($rows as $row): $date = (new DateTimeImmutable('@' . intdiv((int)$row['call_time_epoch_ms'], 1000)))->setTimezone($tz); ?>
<tr><td><?=e($row['owner_number'])?></td><td><?=e($row['caller_number'])?></td><td><?=e($row['caller_name'] ?? '')?></td><td><?= $row['call_direction']==='INCOMING'?'ورودی':'خروجی' ?></td><td><?= $row['call_status']==='MISSED'?'ازدست‌رفته / بدون پاسخ':'پاسخ‌داده‌شده' ?></td><td><?=e($fmt->format($date))?></td><td><?=e($row['received_at'])?></td></tr>
<?php endforeach; ?></tbody></table><?php endif; ?></section></main></body></html>

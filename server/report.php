<?php
declare(strict_types=1);

$configPath = getenv('ANDROID_LOG_CONFIG') ?: __DIR__ . '/config.php';
if (!is_file($configPath)) { http_response_code(500); exit('تنظیمات گزارش تعریف نشده است.'); }
$config = require $configPath;

session_start();
if (empty($_SESSION['cleanup_csrf'])) {
    $_SESSION['cleanup_csrf'] = bin2hex(random_bytes(32));
}
$cleanupMessage = (string)($_SESSION['cleanup_message'] ?? '');
unset($_SESSION['cleanup_message']);

if (($_SERVER['REQUEST_METHOD'] ?? '') === 'POST' && ($_POST['action'] ?? '') === 'cleanup_calls') {
    $csrf = (string)($_POST['csrf_token'] ?? '');
    if ($csrf === '' || !hash_equals((string)$_SESSION['cleanup_csrf'], $csrf) || ($_POST['confirm_delete'] ?? '') !== 'yes') {
        http_response_code(403);
        exit('درخواست معتبر نیست؛ صفحه را تازه‌سازی کنید.');
    }
    $configuredAdminToken = trim((string)($config['admin_delete_token'] ?? ''));
    $submittedAdminToken = trim((string)($_POST['admin_token'] ?? ''));
    if ($configuredAdminToken === '' || $configuredAdminToken === 'CHANGE_ME' ||
        $submittedAdminToken === '' || !hash_equals($configuredAdminToken, $submittedAdminToken)) {
        $_SESSION['cleanup_message'] = 'رمز مدیریت حذف اطلاعات صحیح نیست یا در تنظیمات سرور تعریف نشده است.';
    } else {
        try {
            $cleanupPdo = new PDO($config['dsn'], $config['db_user'], $config['db_pass'], [
                PDO::ATTR_ERRMODE => PDO::ERRMODE_EXCEPTION,
                PDO::ATTR_EMULATE_PREPARES => false,
            ]);
            $scope = (string)($_POST['cleanup_scope'] ?? '');
            if ($scope === 'all') {
                $deleted = $cleanupPdo->exec('DELETE FROM android_missed_calls');
                $_SESSION['cleanup_message'] = number_format((int)$deleted) . ' رکورد حذف شد؛ تمام اطلاعات تماس پاک شدند.';
            } elseif ($scope === 'recent') {
                $months = filter_var($_POST['months'] ?? null, FILTER_VALIDATE_INT);
                if ($months === false || $months < 1 || $months > 60) {
                    throw new InvalidArgumentException('بازه ماه انتخاب‌شده معتبر نیست.');
                }
                $timezone = new DateTimeZone($config['timezone'] ?? 'Asia/Tehran');
                $now = new DateTimeImmutable('now', $timezone);
                $targetMonth = $now->modify('first day of this month')->modify('-' . $months . ' months');
                $targetDay = min((int)$now->format('j'), (int)$targetMonth->format('t'));
                $cutoff = $targetMonth
                    ->setDate((int)$targetMonth->format('Y'), (int)$targetMonth->format('n'), $targetDay)
                    ->setTime((int)$now->format('H'), (int)$now->format('i'), (int)$now->format('s'));
                $stmt = $cleanupPdo->prepare('DELETE FROM android_missed_calls WHERE call_time_epoch_ms >= ?');
                $stmt->execute([$cutoff->getTimestamp() * 1000]);
                $_SESSION['cleanup_message'] = number_format($stmt->rowCount()) . ' رکورد از تماس‌های ' . $months . ' ماه اخیر حذف شد؛ اطلاعات قدیمی‌تر باقی ماندند.';
            } else {
                throw new InvalidArgumentException('نوع حذف انتخاب‌شده معتبر نیست.');
            }
        } catch (Throwable $e) {
            $_SESSION['cleanup_message'] = 'حذف اطلاعات انجام نشد. تنظیمات پایگاه داده و انتخاب‌ها را بررسی کنید.';
        }
    }
    header('Location: report.php');
    exit;
}

$direction = strtoupper(trim((string)($_GET['direction'] ?? '')));
$status = strtoupper(trim((string)($_GET['status'] ?? '')));
$number = trim((string)($_GET['number'] ?? ''));
$from = trim((string)($_GET['from'] ?? ''));
$to = trim((string)($_GET['to'] ?? ''));
if (!in_array($direction, ['', 'INCOMING', 'OUTGOING'], true)) $direction = '';
if (!in_array($status, ['', 'ANSWERED', 'MISSED'], true)) $status = '';
if (!preg_match('/^\\d{4}-\\d{2}-\\d{2}$/', $from) || !checkdate((int)substr($from, 5, 2), (int)substr($from, 8, 2), (int)substr($from, 0, 4))) $from = '';
if (!preg_match('/^\\d{4}-\\d{2}-\\d{2}$/', $to) || !checkdate((int)substr($to, 5, 2), (int)substr($to, 8, 2), (int)substr($to, 0, 4))) $to = '';

try {
    $pdo = new PDO($config['dsn'], $config['db_user'], $config['db_pass'], [PDO::ATTR_ERRMODE => PDO::ERRMODE_EXCEPTION]);
    $sql = 'SELECT owner_number, caller_number, caller_name, call_time_epoch_ms, call_direction, call_status, received_at FROM android_missed_calls WHERE 1=1';
    $params = [];
    if ($direction !== '') { $sql .= ' AND call_direction = ?'; $params[] = $direction; }
    if ($status !== '') { $sql .= ' AND call_status = ?'; $params[] = $status; }
    if ($number !== '') {
        $sql .= ' AND (caller_number LIKE ? OR caller_name LIKE ? OR owner_number LIKE ?)';
        $term = '%' . $number . '%';
        array_push($params, $term, $term, $term);
    }
    $tz = new DateTimeZone($config['timezone'] ?? 'Asia/Tehran');
    if ($from !== '') {
        $start = new DateTimeImmutable($from . ' 00:00:00', $tz);
        $sql .= ' AND call_time_epoch_ms >= ?';
        $params[] = $start->getTimestamp() * 1000;
    }
    if ($to !== '') {
        $end = (new DateTimeImmutable($to . ' 00:00:00', $tz))->modify('+1 day');
        $sql .= ' AND call_time_epoch_ms < ?';
        $params[] = $end->getTimestamp() * 1000;
    }
    $sql .= ' ORDER BY call_time_epoch_ms DESC LIMIT 1000';
    $stmt = $pdo->prepare($sql);
    $stmt->execute($params);
    $rows = $stmt->fetchAll(PDO::FETCH_ASSOC);
    $fmt = new IntlDateFormatter('fa_IR@calendar=persian', IntlDateFormatter::MEDIUM, IntlDateFormatter::MEDIUM, $tz, IntlDateFormatter::TRADITIONAL, 'yyyy/MM/dd HH:mm:ss');
} catch (Throwable $e) { http_response_code(500); exit('خطا در دریافت اطلاعات گزارش.'); }

function e($v): string { return htmlspecialchars((string)$v, ENT_QUOTES, 'UTF-8'); }
function formatServerDate(string $value, IntlDateFormatter $fmt, DateTimeZone $tz): string {
    try { return (string)$fmt->format(new DateTimeImmutable($value, $tz)); }
    catch (Throwable $e) { return $value; }
}
?><!doctype html>
<html lang="fa" dir="rtl">
<head>
<meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>گزارش تماس‌ها</title>
<style>
*{box-sizing:border-box}body{font-family:Tahoma,Arial;background:#f3f4f6;color:#111827;margin:0;padding:24px}.wrap{max-width:1400px;margin:auto}h1{font-size:22px}.panel{background:#fff;border-radius:10px;padding:16px;overflow:auto}.filters{display:flex;gap:12px;flex-wrap:wrap;align-items:end;margin-bottom:16px}.filters label,.date-field{display:flex;flex-direction:column;gap:6px}.filters input,.filters select,.filters button,.date-trigger{padding:10px;border:1px solid #d1d5db;border-radius:6px;background:#fff;color:#111827;min-height:39px}.filters input[type=text]{min-width:190px}.date-wrap{position:relative}.date-trigger{min-width:170px;text-align:right;cursor:pointer}.calendar{display:none;position:absolute;z-index:5;top:44px;right:0;width:290px;background:#fff;border:1px solid #cbd5e1;border-radius:9px;padding:10px;box-shadow:0 8px 25px #0002}.calendar.open{display:block}.cal-head{display:flex;justify-content:space-between;align-items:center;gap:4px;margin-bottom:8px}.cal-head button{border:1px solid #d1d5db;background:#f8fafc;border-radius:5px;padding:5px 8px;cursor:pointer}.cal-title{font-weight:bold;white-space:nowrap}.cal-grid{display:grid;grid-template-columns:repeat(7,1fr);gap:3px}.cal-grid span,.cal-grid button{text-align:center;padding:7px 2px;border:0;border-radius:5px;background:#fff}.cal-grid .weekday{font-size:11px;color:#64748b}.cal-grid button{cursor:pointer}.cal-grid button:hover{background:#dbeafe}.cal-grid button.selected{background:#1d4ed8;color:#fff}table{width:100%;border-collapse:collapse;min-width:950px}th,td{padding:12px;border-bottom:1px solid #e5e7eb;text-align:center;white-space:nowrap}th{background:#1f2937;color:#fff}tr:hover{background:#f9fafb}.muted{color:#6b7280;font-size:13px}.actions{display:flex;gap:12px;align-items:center}
</style>
</head>
<body><main class="wrap"><h1>گزارش تماس‌ها</h1><p class="muted">فیلتر تاریخ بر اساس تاریخ شمسی و منطقه زمانی سرور انجام می‌شود.</p><?php if ($cleanupMessage !== ''): ?><p role="status"><?=e($cleanupMessage)?></p><?php endif; ?>
<section class="panel" style="margin-bottom:16px">
<h2 style="font-size:17px;margin-top:0">پاک‌سازی اطلاعات تماس</h2>
<form method="post" class="filters" id="cleanup-form">
<input type="hidden" name="action" value="cleanup_calls">
<input type="hidden" name="csrf_token" value="<?=e($_SESSION['cleanup_csrf'])?>">
<label>نوع حذف<select name="cleanup_scope" id="cleanup-scope" required><option value="recent">تماس‌های چند ماه اخیر</option><option value="all">تمام اطلاعات تماس</option></select></label>
<label id="cleanup-months-label">تعداد ماه<select name="months"><?php for ($m = 1; $m <= 60; $m++): ?><option value="<?=$m?>" <?=$m===3?'selected':''?>><?=$m?> ماه اخیر</option><?php endfor; ?></select></label>
<label>رمز مدیریت حذف<input type="password" name="admin_token" autocomplete="current-password" required></label>
<label style="flex-direction:row;align-items:center"><input type="checkbox" name="confirm_delete" value="yes" required> حذف اطلاعات انتخاب‌شده را تأیید می‌کنم</label>
<button type="submit" style="background:#991b1b;color:#fff;border-color:#991b1b">حذف اطلاعات</button>
</form>
<p class="muted">حذف اطلاعات برگشت‌پذیر نیست. در حالت چند ماه اخیر، تماس‌های قدیمی‌تر از بازه انتخابی حفظ می‌شوند.</p>
</section>
<section class="panel">
<form method="get" class="filters" id="filters">
<div class="date-field"><span>از تاریخ</span>
<div class="date-wrap" data-picker="from"><button type="button" class="date-trigger" aria-expanded="false">انتخاب تاریخ</button><div class="calendar"></div></div>
<input type="hidden" name="from" id="from" value="<?=e($from)?>">
</div>
<div class="date-field"><span>تا تاریخ</span>
<div class="date-wrap" data-picker="to"><button type="button" class="date-trigger" aria-expanded="false">انتخاب تاریخ</button><div class="calendar"></div></div>
<input type="hidden" name="to" id="to" value="<?=e($to)?>">
</div>
<label>شماره شخص / مخاطب<input type="text" name="number" value="<?=e($number)?>" placeholder="شماره یا نام مخاطب"></label>
<label>جهت تماس<select name="direction"><option value="">همه تماس‌ها</option><option value="INCOMING" <?=$direction==='INCOMING'?'selected':''?>>ورودی</option><option value="OUTGOING" <?=$direction==='OUTGOING'?'selected':''?>>خروجی</option></select></label>
<label>وضعیت تماس<select name="status"><option value="">همه وضعیت‌ها</option><option value="MISSED" <?=$status==='MISSED'?'selected':''?>>ازدست‌رفته / بدون پاسخ</option><option value="ANSWERED" <?=$status==='ANSWERED'?'selected':''?>>پاسخ‌داده‌شده</option></select></label>
<div class="actions"><button type="submit">جستجو</button><a href="report.php">پاک‌کردن فیلترها</a></div>
</form>
<?php if (!$rows): ?><p>تماسی با فیلترهای انتخاب‌شده ثبت نشده است.</p><?php else: ?><table><thead><tr><th>شماره صاحب خط</th><th>شماره طرف تماس</th><th>نام ذخیره‌شده</th><th>جهت</th><th>وضعیت</th><th>زمان تماس (شمسی)</th><th>زمان دریافت در سرور (شمسی)</th></tr></thead><tbody>
<?php foreach ($rows as $row):
$date = (new DateTimeImmutable('@' . intdiv((int)$row['call_time_epoch_ms'], 1000)))->setTimezone($tz);
?>
<tr><td><?=e($row['owner_number'])?></td><td><?=e($row['caller_number'])?></td><td><?=e($row['caller_name'] ?? '')?></td><td><?=$row['call_direction']==='INCOMING'?'ورودی':'خروجی'?></td><td><?=$row['call_status']==='MISSED'?'ازدست‌رفته / بدون پاسخ':'پاسخ‌داده‌شده'?></td><td><?=e($fmt->format($date))?></td><td><?=e(formatServerDate((string)$row['received_at'], $fmt, $tz))?></td></tr>
<?php endforeach; ?></tbody></table><?php endif; ?></section></main>
<script>
(() => {
  const cleanupForm=document.getElementById('cleanup-form');
  const scope=document.getElementById('cleanup-scope');
  const monthsLabel=document.getElementById('cleanup-months-label');
  function updateCleanupFields(){
    const all=scope.value==='all';
    monthsLabel.style.display=all?'none':'flex';
  }
  scope.addEventListener('change',updateCleanupFields);
  updateCleanupFields();
  cleanupForm.addEventListener('submit',event=>{
    if(!window.confirm(scope.value==='all'
      ? 'تمام تماس‌های ذخیره‌شده برای همیشه حذف شوند؟'
      : 'تماس‌های بازه انتخاب‌شده حذف شوند؟')) event.preventDefault();
  });
})();
(() => {
  const timeZone = <?=json_encode($tz->getName(), JSON_HEX_TAG | JSON_HEX_APOS | JSON_HEX_AMP | JSON_HEX_QUOT)?>;
  const fa = new Intl.DateTimeFormat('en-u-ca-persian-nu-latn', {timeZone,year:'numeric',month:'numeric',day:'numeric'});
  const greg = new Intl.DateTimeFormat('en-CA-u-nu-latn', {timeZone,year:'numeric',month:'2-digit',day:'2-digit'});
  const fmt = new Intl.DateTimeFormat('fa-IR-u-ca-persian', {timeZone,year:'numeric',month:'long',day:'numeric'});
  const weekdays = ['ش','ی','د','س','چ','پ','ج'];
  const parts = (formatter,d) => Object.fromEntries(formatter.formatToParts(d).filter(p=>p.type!=='literal').map(p=>[p.type,Number(p.value)]));
  const pad = n => String(n).padStart(2,'0');
  const iso = d => { const p=parts(greg,d); return p.year+'-'+pad(p.month)+'-'+pad(p.day); };
  const fromIso = s => { const [y,m,d]=s.split('-').map(Number); return new Date(Date.UTC(y,m-1,d,12)); };
  const jalaliParts = d => parts(fa,d);
  function monthDates(y,m) {
    const out=[];
    const start=new Date(Date.UTC(y+621,0,1,12)), end=new Date(Date.UTC(y+623,0,1,12));
    for(let d=new Date(start);d<end;d.setUTCDate(d.getUTCDate()+1)){
      const p=jalaliParts(d); if(p.year===y && p.month===m) out.push(new Date(d));
    }
    return out;
  }
  document.querySelectorAll('.date-wrap').forEach(wrap=>{
    const key=wrap.dataset.picker, hidden=document.getElementById(key), trigger=wrap.querySelector('.date-trigger'), panel=wrap.querySelector('.calendar');
    let view;
    if(hidden.value){const d=fromIso(hidden.value);view=jalaliParts(d);} else {view=jalaliParts(new Date());}
    function draw(){
      const dates=monthDates(view.year,view.month);
      const first=dates[0], offset=(first.getUTCDay()+1)%7;
      const selected=hidden.value;
      let html='<div class="cal-head"><button type="button" data-act="py" aria-label="سال قبل" title="سال قبل">«</button><button type="button" data-act="pm" aria-label="ماه قبل" title="ماه قبل">‹</button><span class="cal-title">'+view.year+' / '+view.month+'</span><button type="button" data-act="nm" aria-label="ماه بعد" title="ماه بعد">›</button><button type="button" data-act="ny" aria-label="سال بعد" title="سال بعد">»</button></div><div class="cal-grid">';
      weekdays.forEach(x=>html+='<span class="weekday">'+x+'</span>');
      for(let i=0;i<offset;i++) html+='<span></span>';
      dates.forEach(d=>{const p=jalaliParts(d), value=iso(d);html+='<button type="button" data-date="'+value+'" class="'+(value===selected?'selected':'')+'">'+p.day+'</button>';});
      html+='</div>';panel.innerHTML=html;
    }
    function sync(){trigger.textContent=hidden.value?fmt.format(fromIso(hidden.value)):'انتخاب تاریخ';}
    trigger.addEventListener('click',()=>{document.querySelectorAll('.calendar.open').forEach(x=>{if(x!==panel)x.classList.remove('open');});panel.classList.toggle('open');trigger.setAttribute('aria-expanded',panel.classList.contains('open'));draw();});
    panel.addEventListener('click',e=>{
      e.preventDefault();
      e.stopPropagation();
      const b=e.target.closest('button');if(!b)return;
      const a=b.dataset.act;
      if(a){
        if(a==='py')view.year--;
        else if(a==='ny')view.year++;
        else if(a==='pm'||a==='nm'){
          const monthIndex=view.year*12+(view.month-1)+(a==='pm'?-1:1);
          view.year=Math.floor(monthIndex/12);
          view.month=((monthIndex%12)+12)%12+1;
        }
        draw();return;
      }
      if(b.dataset.date){hidden.value=b.dataset.date;sync();panel.classList.remove('open');trigger.setAttribute('aria-expanded','false');}
    });
    sync();
  });
  document.addEventListener('click',e=>{if(!e.target.closest('.date-wrap'))document.querySelectorAll('.calendar.open').forEach(x=>x.classList.remove('open'));});
})();
</script>
</body></html>

<?php
/*
 * Include this section in the existing Issabel CDR report after its main report
 * and before </body> / $db->close(). It reuses the existing mysqli $db and h() helper.
 */
$androidMissedCallRows = [];
$androidMissedCallStmt = $db->prepare(
    'SELECT owner_number, caller_number, caller_name, call_time_epoch_ms
     FROM android_missed_calls
     ORDER BY call_time_epoch_ms DESC
     LIMIT 1000'
);
$androidMissedCallStmt->execute();
$androidMissedCallResult = $androidMissedCallStmt->get_result();
while ($androidMissedCallRow = $androidMissedCallResult->fetch_assoc()) {
    $androidMissedCallRows[] = $androidMissedCallRow;
}
$androidMissedCallStmt->close();

$androidJalaliFormatter = new IntlDateFormatter(
    'fa_IR@calendar=persian',
    IntlDateFormatter::MEDIUM,
    IntlDateFormatter::MEDIUM,
    'Asia/Tehran',
    IntlDateFormatter::TRADITIONAL,
    'yyyy/MM/dd HH:mm:ss'
);
?>
<div class="total-stats" style="margin-top:24px">
    <div class="total-stats-title">تماس‌های ازدست‌رفته ثبت‌شده از گوشی اندروید</div>
    <div class="table-box" style="max-height:420px">
        <?php if (!$androidMissedCallRows): ?>
            <div class="empty">تماس ازدست‌رفته‌ای از اپلیکیشن اندروید دریافت نشده است.</div>
        <?php else: ?>
            <table>
                <thead>
                <tr>
                    <th>شماره صاحب خط</th>
                    <th>شماره تماس‌گیرنده</th>
                    <th>نام تماس‌گیرنده</th>
                    <th>زمان تماس (شمسی)</th>
                </tr>
                </thead>
                <tbody>
                <?php foreach ($androidMissedCallRows as $androidMissedCallRow): ?>
                    <?php
                    $androidCallDate = (new DateTimeImmutable('@' . intdiv((int)$androidMissedCallRow['call_time_epoch_ms'], 1000)))
                        ->setTimezone(new DateTimeZone('Asia/Tehran'));
                    ?>
                    <tr>
                        <td><?= h($androidMissedCallRow['owner_number']) ?></td>
                        <td><?= h($androidMissedCallRow['caller_number']) ?></td>
                        <td><?= h($androidMissedCallRow['caller_name'] ?? '') ?></td>
                        <td><?= h($androidJalaliFormatter->format($androidCallDate) ?: '') ?></td>
                    </tr>
                <?php endforeach; ?>
                </tbody>
            </table>
        <?php endif; ?>
    </div>
</div>

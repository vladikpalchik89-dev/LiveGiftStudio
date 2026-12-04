package com.livegiftstudio;

import android.app.Notification;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import android.util.Log;

import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;

/**
 * Превращает push-уведомления СберБанка о поступлении денег в донаты
 * LiveGiftStudio: оверлей, звук, озвучка и строка в цели сбора.
 *
 * Почему через уведомления: у Сбера нет публичного API для физлиц,
 * поэтому единственный способ узнать о входящем переводе на карту —
 * прочитать уведомление банковского приложения.
 *
 * Требует разрешения «Доступ к уведомлениям» (Настройки → Специальные
 * возможности → Доступ к уведомлениям → LiveGiftStudio).
 */
public class SberNotificationListener extends NotificationListenerService {

    private static final String TAG = "SberListener";
    private static final String PREFS = "LiveGiftStudio";

    /** СберБанк, старый СберБанк Онлайн и бизнес-версия. */
    private static final String[] SBER_PACKAGES = {
            "ru.sberbankmobile",
            "ru.sberbank.sberbank24",
            "ru.sberbank.online",
            "ru.sberbank.business"
    };

    // Правила разбора вынесены в SberParserCore и покрыты юнит-тестами.

    private static volatile SberNotificationListener instance;

    private final Set<String> seen = new LinkedHashSet<>();

    private long lastPostAt = 0L;
    private String lastFingerprint = "";

    @Override
    public void onListenerConnected() {
        super.onListenerConnected();
        instance = this;
        Log.i(TAG, "служба уведомлений подключена");
    }

    @Override
    public void onDestroy() {
        if (instance == this) {
            instance = null;
        }
        super.onDestroy();
    }

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        try {
            handle(sbn);
        } catch (Exception error) {
            Log.w(TAG, "не удалось разобрать уведомление", error);
        }
    }

    private void handle(StatusBarNotification sbn) {
        if (sbn == null || sbn.getNotification() == null) {
            return;
        }

        if (!isSber(sbn.getPackageName())) {
            return;
        }

        Notification notification = sbn.getNotification();

        if ((notification.flags & Notification.FLAG_GROUP_SUMMARY) != 0) {
            return;
        }

        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);

        String text = extractText(notification);

        // Последний push всегда сохраняем: по нему в приложении видно,
        // что именно прислал Сбер и на каком шаге разбор остановился.
        prefs.edit()
                .putString("sber_last_raw", text)
                .putLong("sber_last_raw_at", System.currentTimeMillis())
                .apply();

        if (!prefs.getBoolean("sber_enabled", true)) {
            note(prefs, "выключено в настройках");
            return;
        }

        if (!OverlayService.isRunning()) {
            note(prefs, "оверлей не запущен");
            return;
        }

        if (text.isEmpty()) {
            note(prefs, "в уведомлении нет текста "
                    + "(Сбер скрывает содержимое?)");
            return;
        }

        String body = cutBalance(text);
        String lower = body.toLowerCase(new Locale("ru", "RU"));

        if (isOutgoing(lower)) {
            note(prefs, "исходящая операция — пропущено");
            return;
        }

        if (prefs.getBoolean("sber_incoming_only", true)
                && !looksIncoming(lower)) {
            note(prefs, "не похоже на входящий перевод — пропущено");
            return;
        }

        double amount = parseAmount(body);

        if (amount <= 0) {
            note(prefs, "не нашёл сумму — пропущено");
            return;
        }

        if (amount < prefs.getInt("sber_min_amount", 0)) {
            note(prefs, "сумма " + Math.round(amount)
                    + " ₽ меньше минимума — пропущено");
            return;
        }

        long now = System.currentTimeMillis();
        // Ключ уведомления важен: два одинаковых перевода подряд
        // (например, по 100 ₽ от одного человека) — это разные донаты,
        // а повторная доставка одного push имеет тот же ключ.
        String fingerprint = sbn.getPackageName() + "|"
                + sbn.getKey() + "|" + body + "|" + amount;

        // Одно и то же уведомление может прийти несколько раз:
        // как обычный текст, как bigText и как summary группы.
        if (fingerprint.equals(lastFingerprint) && now - lastPostAt < 5000L) {
            return;
        }

        if (!seen.add(sbn.getKey() + "|" + sbn.getPostTime())) {
            return;
        }

        if (seen.size() > 200) {
            seen.clear();
        }

        lastFingerprint = fingerprint;
        lastPostAt = now;

        String donor = extractSender(body);

        note(prefs, "донат " + Math.round(amount) + " ₽ от " + donor);

        OverlayService.handleSberDonation(amount, donor, "");
    }

    private void note(SharedPreferences prefs, String result) {
        Log.i(TAG, result);
        prefs.edit()
                .putString("sber_last_result", result)
                .putLong("sber_last_result_at", System.currentTimeMillis())
                .apply();
    }

    /**
     * Читает текущие уведомления Сбера из шторки. Нужно для диагностики:
     * видно, приходит ли текст, сумма и отправитель или Сбер их скрывает.
     */
    public static String inspectActiveNotifications() {
        SberNotificationListener service = instance;

        if (service == null) {
            return "Служба уведомлений ещё не подключена. "
                    + "Открой «Доступ к уведомлениям», включи "
                    + "LiveGiftStudio и вернись сюда.";
        }

        try {
            StatusBarNotification[] active =
                    service.getActiveNotifications();

            if (active == null || active.length == 0) {
                return "В шторке сейчас нет уведомлений. Попроси "
                        + "перевести 1 ₽, не убирай push из шторки "
                        + "и проверь снова.";
            }

            StringBuilder out = new StringBuilder();
            int found = 0;

            for (StatusBarNotification sbn : active) {
                if (sbn == null || sbn.getNotification() == null) {
                    continue;
                }

                if (!service.isSber(sbn.getPackageName())) {
                    continue;
                }

                String text = service.extractText(sbn.getNotification());

                if (text.isEmpty()) {
                    continue;
                }

                found++;
                out.append("• ").append(text).append('\n');

                if (found >= 5) {
                    break;
                }
            }

            if (found == 0) {
                return "Уведомлений Сбера в шторке нет. Проверь, "
                        + "что push от Сбера вообще приходят и не "
                        + "скрыты настройками банка.";
            }

            return out.toString().trim();
        } catch (Exception error) {
            return "Не удалось прочитать уведомления: " + error;
        }
    }

    private boolean isSber(String packageName) {
        if (packageName == null) {
            return false;
        }

        for (String known : SBER_PACKAGES) {
            if (known.equals(packageName)) {
                return true;
            }
        }

        return packageName.contains("sberbank");
    }

    private boolean isOutgoing(String lower) {
        return SberParserCore.isOutgoing(lower);
    }

    private boolean looksIncoming(String lower) {
        return SberParserCore.looksIncoming(lower);
    }

    /**
     * В push Сбера после суммы идёт «Баланс: … ₽». Без обрезки баланс
     * легко принять за сумму доната, поэтому режем строку по маркеру.
     */
    private String cutBalance(String text) {
        return SberParserCore.cutBalance(text);
    }

    private double parseAmount(String text) {
        return SberParserCore.parseAmount(text);
    }

    private String extractSender(String text) {
        return SberParserCore.extractSender(text);
    }

    private String extractText(Notification notification) {
        Bundle extras = notification.extras;

        if (extras == null) {
            return "";
        }

        StringBuilder text = new StringBuilder();

        append(text, extras.getCharSequence(Notification.EXTRA_TITLE));
        append(text, extras.getCharSequence(Notification.EXTRA_TEXT));
        append(text, extras.getCharSequence(Notification.EXTRA_SUB_TEXT));
        append(text, extras.getCharSequence(Notification.EXTRA_SUMMARY_TEXT));
        append(text, extras.getCharSequence(Notification.EXTRA_INFO_TEXT));
        append(text, extras.getCharSequence(Notification.EXTRA_BIG_TEXT));

        CharSequence[] lines = extras.getCharSequenceArray(
                Notification.EXTRA_TEXT_LINES);

        if (lines != null) {
            for (CharSequence line : lines) {
                append(text, line);
            }
        }

        return text.toString().trim();
    }

    private void append(StringBuilder target, CharSequence part) {
        if (part == null) {
            return;
        }

        String value = part.toString().trim();

        if (value.isEmpty()) {
            return;
        }

        if (target.length() > 0) {
            target.append(' ');
        }

        target.append(value);
    }
}


package com.livegiftstudio;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ContentValues;
import android.content.ContentUris;
import android.content.ComponentName;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.MediaStore;
import android.provider.Settings;
import android.speech.tts.TextToSpeech;
import android.speech.tts.Voice;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ImageView;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {
private int menuRowIndex = 0;

    // Каталог вырос до сотен подарков: рисуем порциями,
    // иначе телефон падает по памяти.
    private int giftGridLimit = 60;

    private final okhttp3.OkHttpClient httpClient =
            new okhttp3.OkHttpClient.Builder()
                    // /health на холодном Render может отвечать дольше 20 с.
                    .connectTimeout(
                            45, java.util.concurrent.TimeUnit.SECONDS)
                    .readTimeout(
                            60, java.util.concurrent.TimeUnit.SECONDS)
                    .build();

    // Смена аккаунта должна быстро вернуть ошибку, а не видеть минуту
    // на медленный Render. Общий httpClient оставлен для тяжёлых отчётов.
    private final okhttp3.OkHttpClient switchHttpClient =
            new okhttp3.OkHttpClient.Builder()
                    .connectTimeout(
                            10, java.util.concurrent.TimeUnit.SECONDS)
                    .readTimeout(
                            15, java.util.concurrent.TimeUnit.SECONDS)
                    .build();

    private final android.util.LruCache<String, android.graphics.Bitmap>
            giftIconCache = new android.util.LruCache<String,
                    android.graphics.Bitmap>(
                    (int) Math.max(4, Runtime.getRuntime().maxMemory()
                            / 1024 / 8)) {
                @Override
                protected int sizeOf(
                        String key, android.graphics.Bitmap value) {
                    return Math.max(1, value.getByteCount() / 1024);
                }
            };
    private static final String DONATE_URL =
            "https://www.donationalerts.com/r/vladdonat99";

    private static final String SERVER_URL =
            "https://script.google.com/macros/s/AKfycbz9_7ApvKuZDZj8EGWNYvRaMxRi3DYQgsGigCrGLW3u9cthlqr7Q0FXBr8mwxxSms9S_A/exec";

    // Ключи сервера больше не встраиваются в APK. Пользователь вводит
    // их один раз в меню «Ключи доступа» и они лежат только в SharedPreferences.
    // BuildConfig-значения оставлены как fallback для старых сборок.
    private static final String PREF_SWITCH_KEY = "server_switch_key";
    private static final String PREF_ORDERS_KEY = "server_orders_key";

    private String switchKey() {
        String saved = prefs.getString(PREF_SWITCH_KEY, "");
        if (saved != null && !saved.trim().isEmpty()) {
            return saved.trim();
        }
        return BuildConfig.SWITCH_KEY;
    }

    private String ordersKey() {
        String saved = prefs.getString(PREF_ORDERS_KEY, "");
        if (saved != null && !saved.trim().isEmpty()) {
            return saved.trim();
        }
        return BuildConfig.ORDERS_KEY;
    }

    private static final int PICK_SOUND = 501;
    private static final int PICK_FOLLOW_SOUND = 502;
    private static final int PICK_DONATION_SOUND = 503;
    private static final int PICK_MEDIA_FOLDER = 508;
private static final int PICK_MEDIA_FILES = 509;
    private static final int PICK_SOUNDS_FOLDER = 530;
    private static final int PICK_GIFT_ICONS_FOLDER = 531;
private static final int PICK_ANIMATION_FOLLOWER = 601;
private static final int PICK_ANIMATION_DONATION = 602;
private static final int PICK_ANIMATION_GIFT = 603;
// Выбор zip-бэкапа звуков/настроек («♻️ Восстановить бэкап»)
private static final int PICK_BACKUP = 9101;
private String selectedAnimationType = "follower";
    private String lastImportedFileName;
    private int autoAssignedCount;
    private TextToSpeech voicePreview;
    private boolean voicePreviewReady = false;

    private final ExecutorService executor =
            Executors.newSingleThreadExecutor();

    // Диагностика поднимает /health с длинным таймаутом. Если переключение
    // аккаунта делить с ней один поток, кнопка «Сделать активным» может
    // часами висеть в очереди, показывая только «Переключаю…».
    private final ExecutorService switchExecutor =
            Executors.newSingleThreadExecutor();

    // Последний ник, который пытались сделать активным. Нужен кнопке
    // «Повторить» в окне ошибки, чтобы не заставлять искать аккаунт заново.
    private String lastSwitchUsername = "";

    private SharedPreferences prefs;
    private LinearLayout container;
    private LinearLayout sectionHost;
    private LinearLayout tabStrip;
    private String activeSection = "live";

    // Подписи кнопок открытой вкладки: нужны, чтобы «переименовать
    // кнопку» показывало только то, что сейчас на экране.
    private final List<String> rowLabelKeys = new ArrayList<>();
    private final List<String> rowLabelNames = new ArrayList<>();

    private TextView statsText;
    private MediaPlayer previewPlayer;
    private MediaPlayer sfxPreview;
    // Имя файла для подписи «какой звук стоит» на карточке подарка.
    private final HashMap<String, String> soundNameCache =
            new HashMap<>();
// Категория, в которую сейчас добавляем звук
private String libraryCategory;

// Индекс записи, которая сейчас играет
private int playingLibrarySound = -1;
private String playingLibraryCategory;

// Список звуков будет храниться в SharedPreferences
private static final String LIBRARY_MEMES = "library_memes";
private static final String LIBRARY_FUNNY = "library_funny";
private static final String LIBRARY_MELODIES = "library_melodies";
private static final String LIBRARY_EFFECTS = "library_effects";
    private String selectedGiftKey;
    private String selectedGiftName;

    private int gifts;
    private int donations;
    private int donationIncome;
    private int giftIncome;
    private int orders;

    
private final String[][] giftCatalog = {
    {"rose", "🌹 Роза"},
    {"rose_1", "🌹 Роза 2"},
    {"finger_heart", "🫰 Сердечко пальцами"},
    {"tiktok", "🎵 TikTok"},
    {"donut", "🍩 Пончик"},
    {"ice_cream_cone", "🍦 Рожок мороженого"},
    {"bravo", "👏 Браво"},
    {"confetti", "🎉 Конфетти"},
    {"butterfly", "🦋 Бабочка"},
    {"ticket", "🎟️ Билет"},
    {"corgi", "🐶 Корги"},
    {"squirrel", "🐿️ Белка"},
    {"teddy_bear", "🧸 Мишка"},
    {"pomegranate", "🍎 Гранат"},
    {"perfume", "🌸 Парфюм"},
    {"hat_moustache", "🎩 Шляпа с усами"},
    {"from_the_heart", "❤️ От всего сердца"},
    {"heart_from_hands", "🫶 Сердце из рук"},
    {"friendship_pendant", "💞 Подвеска дружбы"},
    {"love_more", "💗 Больше любви"},
    {"you_are_amazing", "🌟 Ты потрясающий"},
    {"flying_airplanes", "✈️ Летающие самолётики"},
    {"intense_reaction", "😲 Сильная реакция"},
    {"slowmo", "🐢 Замедление"},
    {"gg", "🎮 GG"},
    {"hand_hearts", "🫶 Ручные сердечки"},
    {"ice_cream", "🍨 Мороженое"},
    {"heart_me", "💗 Heart Me"},
    {"little_crown", "👑 Коронка"},
    {"money_gun", "💸 Денежный пистолет"},
    {"sports_car", "🏎️ Спорткар"},
    {"plane", "✈️ Самолёт"},
    {"yacht", "🛥️ Яхта"},
    {"castle", "🏰 Замок"},
    {"unicorn", "🦄 Единорог"},
    {"lion", "🦁 Лев"},
    {"galaxy", "🌌 Галактика"},
    {"dragon_flame", "🐉 Дракон"},
    {"phoenix", "🔥 Феникс"},
    {"rocket", "🚀 Ракета"},
    {"planet", "🪐 Планета"},
    {"star", "⭐ Звезда"},
    {"lightning", "⚡ Молния"},
    {"football", "⚽ Футбол"},
    {"basketball", "🏀 Баскетбол"},
    {"cake", "🍰 Торт"},
    {"birthday", "🎂 День рождения"},
    {"balloon", "🎈 Шарик"},
    {"bouquet", "💐 Букет"},
    {"microphone", "🎙️ Микрофон"},
    {"guitar", "🎸 Гитара"},
    {"drum", "🥁 Барабан"},
    {"motorcycle", "🏍️ Мотоцикл"},
    {"train", "🚂 Поезд"},
    {"airplane", "🛩️ Самолётик"},
    {"house", "🏠 Дом"},
    {"ring", "💍 Кольцо"},
    {"watch", "⌚ Часы"},
    {"money", "💰 Деньги"},
    {"gold", "🪙 Золото"},
    {"fire", "🔥 Огонь"},
    {"rainbow", "🌈 Радуга"},
    {"flower", "🌸 Цветок"},
    {"cat", "🐱 Кот"},
    {"dog", "🐶 Собака"},
    {"rabbit", "🐰 Кролик"},
    {"panda", "🐼 Панда"},
    {"champagne", "🍾 Шампанское"},
    {"trophy", "🏆 Кубок"},
    {"medal", "🏅 Медаль"},
    {"love", "❤️ Любовь"},
    {"music", "🎵 Музыка"},
    {"cap", "🧢 Кепка"},
    {"sunglasses", "🕶️ Очки"},
    {"swan", "🦢 Лебедь"},
    {"concert", "🎤 Концерт"},
    {"paper_crane", "🕊️ Журавлик"},
    {"heart", "💖 Сердце"},
    {"coffee", "☕ Кофе"},
    {"diamond", "💎 Алмаз"},
    {"crown", "👑 Корона"},
    {"gift", "🎁 Подарок"},
    {"letter", "💌 Письмо"},
    {"chocolate", "🍫 Шоколад"},
    {"candy", "🍬 Конфета"},
    {"lollipop", "🍭 Леденец"},
    {"popcorn", "🍿 Попкорн"},
    {"burger", "🍔 Бургер"},
    {"pizza", "🍕 Пицца"},
    {"sushi", "🍣 Суши"},
    {"beer", "🍺 Пиво"},
    {"cocktail", "🍸 Коктейль"},
    {"watermelon", "🍉 Арбуз"},
    {"strawberry", "🍓 Клубника"},
    {"cherry", "🍒 Черешня"},
    {"grape", "🍇 Виноград"},
    {"banana", "🍌 Банан"},
    {"apple", "🍎 Яблоко"},
    {"peach", "🍑 Персик"}
};

    // Встроенный набор звуков для подарков (файлы в res/raw).
    private static final String[] RECOMMENDED_SFX = {
            "sfx_coin", "sfx_tada", "sfx_sparkle", "sfx_applause",
            "sfx_boing", "sfx_pop", "sfx_whoosh", "sfx_drum",
            "sfx_boom", "sfx_buzzer", "sfx_trombone", "sfx_duck",
            "sfx_laser", "sfx_8bit", "sfx_cash", "sfx_drumroll",
            "sfx_cheer", "sfx_magic", "sfx_robot", "sfx_slide",
            "sfx_cat", "sfx_laugh"
    };

    private static final String[] RECOMMENDED_SFX_NAMES = {
            "💰 Монетка", "🎺 Фанфары", "✨ Искорки", "👏 Аплодисменты",
            "🌀 Пружинка", "🫧 Поп", "💨 Вжух", "🥁 Барабан",
            "💥 Бум", "❌ Ошибка", "🎷 Грустный тромбон", "🦆 Утка",
            "🔫 Лазер", "🎮 8-бит", "🧾 Касса", "🥁 Дробь",
            "🙌 Овации", "🪄 Магия", "🤖 Робот", "🎶 Свисток",
            "🐱 Кот", "😂 Смех"
    };

    // Звуки в стиле TikFinity / MyInstants (файлы tf_*.mp3 в res/raw).
    private static final String[] TIKFINITY_SFX = {
            "tf_vine_boom", "tf_bruh", "tf_anime_wow", "tf_rizz",
            "tf_among_us", "tf_huh_cat", "tf_apple_pay",
            "tf_wrong_answer", "tf_dun_dun_dun", "tf_metal_gear",
            "tf_and_what_is_it", "tf_come_here", "tf_come_on_new_bear",
            "tf_cry_poop", "tf_dimon_from_the_brigade", "tf_evil_laugh",
            "tf_go_sleep", "tf_haven39t_figured_it_out_yet",
            "tf_how_good_it_is_here", "tf_i_am_30",
            "tf_i_want_to_defecate", "tf_i39ll_break_your_arm_goat",
            "tf_nu_nu_nu", "tf_shame_to_the_end",
            "tf_yes_i39m_so_responsible"
    };

    private static final String[] TIKFINITY_SFX_NAMES = {
            "💥 Вайн Бум", "😑 Bruh", "😲 Вау (аниме)", "😏 Rizz",
            "🚀 Among Us", "🐱 Хм? (кот)", "💳 Apple Pay",
            "❌ Неверный ответ", "🎺 Дун-дун-дун", "❗ Тревога (Metal Gear)",
            "🤨 Это что такое?", "👉 Иди сюда", "🐻 Ну давай, новый мишка",
            "😭 Плак-плак", "🕺 Димон из бригады", "😈 Злодейский смех",
            "😴 Иди спать", "🤔 Ещё не догадался?",
            "😌 Как же тут хорошо", "🎂 Мне 30",
            "🚽 Хочу покакать", "🦵 Сломаю руку, козёл",
            "🤷 Ну-ну-ну", "😳 Позор до конца",
            "😇 Да, я ответственный"
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        installCrashLogger();

        prefs = getSharedPreferences(
                "LiveGiftStudio", MODE_PRIVATE);

        // Сначала показываем прошлую ошибку: если приложение снова
        // упадёт при построении меню, пользователь всё равно её увидит.
        showLastCrashIfAny();

        try {
            startOverlayService();
            startVoicePreview();

            loadStats();
            buildInterface();
            requestNotificationPermission();
            autoImportFromPhoneFolder();
        } catch (Throwable error) {
            showFatalError(error);
        }
    }

    private void startOverlayService() {
        try {
            Intent serviceIntent =
                    new Intent(MainActivity.this, OverlayService.class);

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(serviceIntent);
            } else {
                startService(serviceIntent);
            }
        } catch (Exception error) {
            android.util.Log.e(
                    "LiveGiftStudio",
                    "Не удалось запустить сервис",
                    error
            );
        }
    }

    private void startVoicePreview() {
        voicePreview = new TextToSpeech(this, status -> {
            if (status == TextToSpeech.SUCCESS && voicePreview != null) {
                int result = voicePreview.setLanguage(
                        new Locale("ru", "RU"));

                voicePreviewReady =
                        result != TextToSpeech.LANG_MISSING_DATA
                        && result != TextToSpeech.LANG_NOT_SUPPORTED;
            }
        });
    }

    // Если интерфейс не построился — показываем причину, а не
    // молчаливое «приложение остановлено».
    private void showFatalError(Throwable error) {
        try {
            java.io.StringWriter writer = new java.io.StringWriter();
            error.printStackTrace(new java.io.PrintWriter(writer));

            String text = writer.toString();

            android.util.Log.e(
                    "LiveGiftStudio", "Ошибка запуска", error);

            TextView view = new TextView(this);
            view.setText(text.length() > 4000
                    ? text.substring(0, 4000)
                    : text);
            view.setTextSize(11);
            view.setTextColor(0xFF1A2233);
            view.setTypeface(Typeface.MONOSPACE);
            view.setTextIsSelectable(true);
            view.setPadding(dp(12), dp(10), dp(12), dp(10));

            ScrollView scroll = new ScrollView(this);
            scroll.addView(view);

            new AlertDialog.Builder(this)
                    .setTitle(MainActivity.this.getString(R.string.s_oshibka_prilozheniya))
                    .setView(scroll)
                    .setPositiveButton(MainActivity.this.getString(R.string.s_skopirovat), (d, w) -> {
                        try {
                            android.content.ClipboardManager clipboard =
                                    (android.content.ClipboardManager)
                                            getSystemService(
                                                    CLIPBOARD_SERVICE);

                            clipboard.setPrimaryClip(
                                    android.content.ClipData
                                            .newPlainText("error", text));

                            message(MainActivity.this.getString(R.string.s_tekst_oshibki_skopirovan));
                        } catch (Exception ignored) {
                        }
                    })
                    .setNegativeButton(MainActivity.this.getString(R.string.s_zakryt), null)
                    .show();
        } catch (Throwable ignored) {
        }
    }

    // Android 13+ не показывает уведомление foreground-сервиса без этого
    // разрешения, и тогда сервис не остановить из шторки.
    private void requestNotificationPermission() {
        if (Build.VERSION.SDK_INT < 33) {
            return;
        }

        if (checkSelfPermission(
                android.Manifest.permission.POST_NOTIFICATIONS)
                == android.content.pm.PackageManager
                        .PERMISSION_GRANTED) {
            return;
        }

        requestPermissions(
                new String[]{
                        android.Manifest.permission.POST_NOTIFICATIONS
                },
                900);
    }
 
private void buildInterface() {
    menuRowIndex = 0;
    ScrollView scroll = new ScrollView(this);
    scroll.setFillViewport(true);
    scroll.
setBackgroundColor(
        prefs.getInt("app_bg_color", Color.rgb(3, 7, 22))
);

    container = new LinearLayout(this);
    container.setOrientation(LinearLayout.VERTICAL);
    container.setPadding(dp(12), dp(12), dp(12), dp(24));
    container.
setBackgroundColor(
        prefs.getInt("app_bg_color", Color.rgb(3, 7, 22))
);


    scroll.addView(container);
    setContentView(scroll);

    // Шапка приложения
    LinearLayout hero = new LinearLayout(this);
    hero.setOrientation(LinearLayout.VERTICAL);
    hero.setGravity(Gravity.CENTER);
    hero.setPadding(dp(18), dp(20), dp(18), dp(18));

    GradientDrawable heroBackground = new GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            new int[]{0xFF2A0B45, 0xFF1A0F3A, 0xFF071026});
    heroBackground.setCornerRadius(dp(26));
    heroBackground.setStroke(dp(2), 0xFFFF1493);
    hero.setBackground(heroBackground);
    hero.setElevation(dp(8));

    LinearLayout.LayoutParams heroParams =
            new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
    heroParams.setMargins(0, dp(4), 0, dp(6));
    container.addView(hero, heroParams);

    TextView title = new TextView(this);
    title.setText(MainActivity.this.getString(R.string.s_livegiftstudio));
    title.setTextSize(31);
    title.setTypeface(null, android.graphics.Typeface.BOLD);
    title.setTextColor(Color.WHITE);
    title.setGravity(Gravity.CENTER);
    title.setShadowLayer(dp(14), 0, 0, 0xFFFF1493);
    hero.addView(title);

    TextView subtitle = new TextView(this);
    subtitle.setText(MainActivity.this.getString(R.string.s_pro_instrumenty_dlya_tiktok_live));
    subtitle.setTextSize(13);
    subtitle.setTextColor(Color.rgb(190, 200, 240));
    subtitle.setGravity(Gravity.CENTER);
    subtitle.setPadding(0, dp(4), 0, dp(10));
    hero.addView(subtitle);

    TextView heroChips = new TextView(this);
    heroChips.setText("Sound Alerts · TTS · Overlays · Goals · Actions");
    heroChips.setTextSize(12);
    heroChips.setTextColor(0xFF8FE3FF);
    heroChips.setGravity(Gravity.CENTER);
    hero.addView(heroChips);

    // Меню как в TikFinity: вкладки сверху, на телефоне это
    // прокручиваемая полоса вместо боковой панели десктопа.
    tabStrip = new LinearLayout(this);
    tabStrip.setOrientation(LinearLayout.HORIZONTAL);

    android.widget.HorizontalScrollView tabScroll =
            new android.widget.HorizontalScrollView(this);
    tabScroll.setHorizontalScrollBarEnabled(false);
    tabScroll.addView(tabStrip);
    container.addView(tabScroll);

    sectionHost = new LinearLayout(this);
    sectionHost.setOrientation(LinearLayout.VERTICAL);
    container.addView(sectionHost);

    statsText = new TextView(this);
    statsText.setTextColor(Color.WHITE);
    statsText.setTextSize(16);
    statsText.setPadding(dp(12), dp(24), dp(12), dp(12));
    container.addView(statsText);

    buildTabs();
    renderSection(activeSection);

    updateStats();
}
    // Вкладки повторяют меню TikFinity. Две вкладки (Chatbot и
    // Song Requests) появятся, когда будет отправка сообщений в чат
    // и Spotify — сейчас показывать пустые экраны смысла нет.
    private static final String[][] SECTIONS = {
            {"live", "🔴 Live"},
            {"alerts", "🔊 Sound Alerts"},
            {"tts", "🗣 TTS"},
            {"overlays", "🖼 Overlays"},
            {"goals", "🎯 Goals"},
            {"chatbot", "🤖 Chatbot"},
            {"songs", "🎵 Songs"},
            {"actions", "⚡ Actions"},
            {"api", "🔌 API"},
            {"settings", "⚙️ Настройки"}
    };

    private void buildTabs() {
        tabStrip.removeAllViews();

        for (String[] section : SECTIONS) {
            TextView tab = new TextView(this);

            tab.setText(section[1]);
            tab.setTextSize(14);
            tab.setTypeface(null, android.graphics.Typeface.BOLD);
            tab.setGravity(Gravity.CENTER);
            tab.setPadding(dp(14), dp(9), dp(14), dp(9));
            tab.setTag(section[0]);

            LinearLayout.LayoutParams params =
                    new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT);

            params.setMargins(0, 0, dp(8), 0);

            tab.setOnClickListener(v ->
                    renderSection(String.valueOf(v.getTag())));

            tabStrip.addView(tab, params);
        }

        paintTabs();
    }

    private void paintTabs() {
        if (tabStrip == null) {
            return;
        }

        int accent = prefs.getInt("button_color", 0xFFFF1493);

        for (int i = 0; i < tabStrip.getChildCount(); i++) {
            TextView tab = (TextView) tabStrip.getChildAt(i);
            boolean active = String.valueOf(tab.getTag())
                    .equals(activeSection);

            GradientDrawable background = new GradientDrawable();

            if (active) {
                background = new GradientDrawable(
                        GradientDrawable.Orientation.TL_BR,
                        new int[]{
                                lighten(accent),
                                accent,
                                darken(accent)
                        });

                background.setStroke(dp(2), lighten(accent));
                tab.setTextColor(Color.WHITE);
            } else {
                background.setColor(0xFF111A33);
                background.setStroke(dp(1), 0xFF2A3763);
                tab.setTextColor(0xFF9AA7D0);
            }

            background.setCornerRadius(dp(18));
            tab.setBackground(background);
        }
    }

    // Пояснение на вкладке, где функциональности пока нет:
    // честнее, чем кнопка-заглушка, которая ничего не делает.
    private void addInfoText(String text) {
        TextView info = new TextView(this);

        info.setText(text);
        info.setTextSize(14);
        info.setTextColor(0xFF9AA7D0);
        info.setLineSpacing(dp(3), 1f);
        info.setPadding(dp(8), dp(10), dp(8), dp(10));

        container.addView(info);
    }

    private void renderSection(String key) {
        if (sectionHost == null) {
            return;
        }

        activeSection = key;

        // Кнопки разделов пишутся в хост вкладки, а не в корень
        // экрана: иначе при переключении вкладок они копились бы.
        container = sectionHost;
        sectionHost.removeAllViews();
        menuRowIndex = 0;
        rowLabelKeys.clear();
        rowLabelNames.clear();

        paintTabs();

        if (key.equals("live")) {
            addSectionHeader("🔴 ПОДКЛЮЧЕНИЕ");

            addMenuRow(
                    "🎵\nTikTok\nLIVE", 0xFF087BFF,
                    "💰\nОткрыть\nдонаты", 0xFF00D6B7,
                    v -> {
                        message(MainActivity.this.getString(
                                R.string.s_nazhatie_na_knopku_tiktok_live));
                        showTikTokAccounts();
                    },
                    v -> openLink(DONATE_URL)
            );

            addSectionHeader("📈 ЭФИР");

            addMenuRow(
                    "📜\nЛог\nсобытий", 0xFF00C853,
                    "📤\nЭкспорт\nCSV", 0xFF00D6B7,
                    v -> showEventLog(),
                    v -> exportEventLog(true)
            );

            addMenuRow(
                    "📊\nОтчёт\nоб эфире", 0xFF7928FF,
                    "📋\nСкопировать\nотчёт", 0xFF00D6B7,
                    v -> showStreamReport(),
                    v -> copyStreamReport()
            );

            addMenuRow(
                    "🩺\nДиагностика\nсоединения", 0xFF087BFF,
                    "⚠️\nОшибки\nприложения", 0xFFFF1764,
                    v -> showConnectionDiagnostics(),
                    v -> showCrashLog()
            );

            return;
        }

        if (key.equals("alerts")) {
            addSectionHeader("🔊 ЗВУКОВЫЕ АЛЕРТЫ");

            addMenuRow(
                    "🎁\nПодарки\nи мои звуки", 0xFFFF1493,
                    "💰\nНазначить\nзвук доната", 0xFFFFB900,
                    v -> showGiftCatalog(),
                    v -> chooseDonationAlertSound()
            );

            addMenuRow(
                    "🔔\nВыбрать\nзвук подписки", 0xFFFFB900,
                    "💖\nПроверить\nподписку", 0xFFFF1493,
                    v -> chooseFollowSound(),
                    v -> testFollowEvent()
            );

            addSectionHeader("📚 ЗВУКИ И МЕДИА");

            addMenuRow(
                    "🔊\nБиблиотека\nзвуков", 0xFF00C8FF,
                    "🎵\nМои\nаудиофайлы", 0xFF00C853,
                    v -> showSoundLibrary(),
                    v -> showSoundLibrary()
            );

            addMenuRow(
                    "📥\nИмпорт\nпапки звуков", 0xFF00D6B7,
                    "🎞️\nИмпорт\nпапки GIF", 0xFFFFB900,
                    v -> chooseSoundsFolder(),
                    v -> chooseMediaFolder()
            );

            addMenuRow(
                    "🔄\nОбновить\nиз LGS", 0xFF00C853,
                    "🎯\nРазложить\nпо названиям", 0xFFFFB900,
                    v -> autoImportFromPhoneFolder(),
                    v -> distributeSoundsByNames()
            );

            addMenuRow(
                    "🖼️\nИконки\nподарков", 0xFFFF1493,
                    "🎁\nВсе\nподарки", 0xFF087BFF,
                    v -> chooseGiftIconsFolder(),
                    v -> showGiftCatalog()
            );

            addMenuRow(
                    "📚\nМоя\nмедиатека", 0xFF00C853,
                    "🌐\nСкачать\nиз интернета", 0xFF008CFF,
                    v -> showMediaLibrary(),
                    v -> showOnlineMediaDialog()
            );

            return;
        }

        if (key.equals("tts")) {
            addSectionHeader("🗣 ОЗВУЧКА ЭФИРА");

            addMenuRow(
                    "🎙️\nНастроить\nголос и озвучку", 0xFF008CFF,
                    "👥\nОзвучка\nкоманды", 0xFF00D6B7,
                    v -> showVoiceSettings(),
                    v -> showTeamVoiceDialog()
            );

            addMenuRow(
                    "🚫\nФильтр\nслов", 0xFFFF1764,
                    "💖\nТест\nподписки", 0xFFFF1493,
                    v -> showBadWordFilterDialog(),
                    v -> testFollowEvent()
            );

            return;
        }

        if (key.equals("overlays")) {
            addSectionHeader("🖼 ОВЕРЛЕИ");

            addMenuRow(
                    "🎞️\nНастроить\nанимации", 0xFF9B20FF,
                    "▶️\nПроверить\nанимацию", 0xFF00C8FF,
                    v -> showAnimationSettings(),
                    v -> testSavedAnimation()
            );

            addMenuRow(
                    "⚙️\nНастройки\nоформления", 0xFF00C8B4,
                    "♻️\nСбросить\nоформление", 0xFF3949AB,
                    v -> showAppearanceSettings(),
                    v -> resetAppearance()
            );

            addMenuRow(
                    "🖐\nДвигать\nвиджеты", 0xFF00C853,
                    "📊\nВиджеты\nвкл/выкл", 0xFF00C853,
                    v -> toggleWidgetEdit(),
                    v -> toggleWidgets()
            );

            addMenuRow(
                    "🎬\nТест\nоверлея", 0xFF9B20FF,
                    "🎁\nВсе\nподарки", 0xFF087BFF,
                    v -> startOverlay(),
                    v -> showGiftCatalog()
            );

            return;
        }

        if (key.equals("goals")) {
            addSectionHeader("🎯 ЦЕЛИ И ТОП");

            addMenuRow(
                    "🎯\nЦель\nсбора", 0xFFFF1493,
                    "❤️\nЛайки\nзрителей", 0xFF00C8FF,
                    v -> showGoalSettings(),
                    v -> showLikesSettings()
            );

            addMenuRow(
                    "🏆\nТоп\nподарков", 0xFFFFB900,
                    "🧹\nСбросить\nстатистику", 0xFFFF1764,
                    v -> showTopGiftSettings(),
                    v -> resetWidgetStats()
            );

            addMenuRow(
                    "🧪\nТест\nвиджетов", 0xFF9B20FF,
                    "📐\nСброс\nположения", 0xFF087BFF,
                    v -> testWidgets(),
                    v -> resetWidgetPosition()
            );

            return;
        }

        if (key.equals("chatbot")) {
            addSectionHeader("🤖 ЧАТ-БОТ");

            addInfoText("Автоответы появятся, когда сервер научится "
                    + "отправлять сообщения в чат TikTok: сейчас "
                    + "приложение умеет только читать чат и озвучивать "
                    + "его во вкладке TTS.");

            return;
        }

        if (key.equals("songs")) {
            addSectionHeader("🎵 ЗАКАЗЫ ТРЕКОВ");

            addInfoText("Заказы через Spotify требуют OAuth-подключения "
                    + "к аккаунту стримера и управления очередью "
                    + "воспроизведения. Это следующий шаг после моста "
                    + "в OBS.");

            return;
        }

        if (key.equals("actions")) {
            addSectionHeader("⚡ ЭКШЕНЫ");

            addMenuRow(
                    "🔌\nВебхуки\nна сервисы", 0xFF00C8FF,
                    "🧪\nТест\nвебхука", 0xFF9B20FF,
                    v -> showWebhookSettings(),
                    v -> testWebhook()
            );

            addSectionHeader("🧪 ПРОВЕРКА");

            addMenuRow(
                    "🎁\nЗаписать\nподарок", 0xFF00C853,
                    "🪙\nЗаписать\nдонат", 0xFFFF1764,
                    v -> addDonation("gift"),
                    v -> addDonation("donation")
            );

            addMenuRow(
                    "💖\nПроверить\nподписку", 0xFFFF1493,
                    "💰\nТест\nдоната 50 ₽", 0xFF00C853,
                    v -> testFollowEvent(),
                    v -> testDonation()
            );

            addMenuRow(
                    "▶️\nТест\nоверлея", 0xFF9B20FF,
                    "🧪\nТест\nвиджетов", 0xFF00C8FF,
                    v -> startOverlay(),
                    v -> testWidgets()
            );

            return;
        }

        if (key.equals("api")) {
            addSectionHeader("🔌 ДОСТУП И КЛЮЧИ");

            addMenuRow(
                    "🔐\nКлючи\nдоступа", 0xFF00D6B7,
                    "🩺\nСтатус\nключей", 0xFF087BFF,
                    v -> showServerKeysDialog(),
                    v -> showServerKeysStatus()
            );

            addMenuRow(
                    "💱\nКурс\nвалют", 0xFFFFB900,
                    "🔄\nОбновить\nкурс", 0xFF00C853,
                    v -> showCurrencyDialog(),
                    v -> {
                        OverlayService.refreshCurrencyRates();
                        message("Запросил обновление курса — "
                                + "обновится в течение нескольких секунд");
                    }
            );

            addMenuRow(
                    "🩺\nДиагностика\nсоединения", 0xFF087BFF,
                    "⚠️\nОшибки\nприложения", 0xFFFF1764,
                    v -> showConnectionDiagnostics(),
                    v -> showCrashLog()
            );

            return;
        }

        if (key.equals("settings")) {
            addSectionHeader("💾 СОХРАНЕНИЕ ЗВУКОВ");

            addMenuRow(
                    "💾\nСохранить\nбэкап", 0xFF00C853,
                    "♻️\nВосстановить\nбэкап", 0xFF087BFF,
                    v -> exportBackup(),
                    v -> importBackup()
            );

            addInfoText("Бэкап хранит назначенные звуки подарков, "
                    + "скачанные из интернета звуки, медиатеку и иконки "
                    + "в один zip-файл в Download/LiveGiftStudio. "
                    + "Токены (DonationAlerts, ключи доступа) для "
                    + "безопасности не переносятся.");
        }

        addSectionHeader("🏦 ДОНАТЫ");

        addMenuRow(
                "🏦\nДонаты\nсо Сбера", 0xFF00C853,
                "🧪\nТест\nСбера", 0xFF00C8FF,
                v -> showSberSettings(),
                v -> testSberDonation()
        );

        addMenuRow(
                "📸\nДонатер\nдня", 0xFFFF1493,
                "🎬\nСторис\nдля TikTok", 0xFF00D6B7,
                v -> showDonorDay(),
                v -> showStoryKit()
        );

        addMenuRow(
                "🔑\nТокен\nDonationAlerts", 0xFF00D6B7,
                "📋\nКак\nполучить", 0xFF087BFF,
                v -> showDaTokenDialog(),
                v -> showDaTokenHelp()
        );

        addSectionHeader("💼 УЧЁТ И УСЛУГИ");

        addMenuRow(
                "🛍️\nИстория\nзаказов", 0xFF087BFF,
                "📊\nСтатистика", 0xFF7928FF,
                v -> showHistory(),
                v -> showStats()
        );

        addMenuRow(
                "🤖\nИИ-фото —\n50 ₽", 0xFFFF1493,
                "⭐\nОценка аккаунта —\n50 ₽", 0xFF7B20FF,
                v -> createOrder("ИИ-фото", 50),
                v -> createOrder("Оценка аккаунта", 50)
        );

        addMenuRow(
                "📢\nРеклама —\n100 ₽", 0xFF087BFF,
                "💬\nДругая\nуслуга", 0xFFFF1764,
                v -> createOrder("Реклама", 100),
                v -> createOrder("Другая услуга", 0)
        );

        addMenuRow(
                "🔄\nСбросить\nстатистику", 0xFF3949AB,
                "✨\nLiveGiftStudio\nPRO", 0xFF008CFF,
                v -> resetStats(),
                v -> showStats()
        );
    }
   private void showAnimationSettings() {
    String[] options = {
            "🔔 Анимация нового подписчика",
            "🎁 Анимация подарка TikTok",
            "💰 Анимация DonationAlerts",
            "▶ Проверить анимацию подписки",
            "▶ Проверить анимацию доната",
            "🗑 Сбросить анимацию подписки",
            "🗑 Сбросить анимацию доната"
    };

    new AlertDialog.Builder(this)
            .setTitle(MainActivity.this.getString(R.string.s_gif_i_video))
            .setItems(options, (dialog, which) -> {
                switch (which) {
                    case 0:
                        selectedAnimationType = "follower";
                        chooseAnimationFile(PICK_ANIMATION_FOLLOWER);
                        break;

                    case 1:
                        showAnimationGiftCatalog();
                        break;

                    case 2:
                        selectedAnimationType = "donation";
                        chooseAnimationFile(PICK_ANIMATION_DONATION);
                        break;

                    case 3:
                        testAnimation("follower");
                        break;

                    case 4:
                        testAnimation("donation");
                        break;

                    case 5:
                        prefs.edit()
                                .remove("animation_follower_uri")
                                .apply();
                        message(MainActivity.this.getString(R.string.s_animaciya_podpiski_sbroshena));
                        break;

                    case 6:
                        prefs.edit()
                                .remove("animation_donation_uri")
                                .apply();
                        message(MainActivity.this.getString(R.string.s_animaciya_donata_sbroshena));
                        break;
                }
            })
            .setNegativeButton(MainActivity.this.getString(R.string.s_zakryt), null)
            .show();
}


private void chooseAnimationFile(int requestCode) {
    new AlertDialog.Builder(this)
            .setTitle(MainActivity.this.getString(R.string.s_otkuda_vzyat_animaciyu))
            .setItems(new String[]{
                    "📚 Из медиатеки",
                    "📁 Выбрать файл на телефоне"
            }, (dialog, which) -> {
                if (which == 0) {
                    showMediaLibraryPicker(requestCode);
                } else {
                    openAnimationFilePicker(requestCode);
                }
            })
            .setNegativeButton(MainActivity.this.getString(R.string.s_otmena), null)
            .show();
}

private void showMediaLibraryPicker(int requestCode) {
    final ArrayList<String> labels = new ArrayList<>();
    final ArrayList<String> specs = new ArrayList<>();

    JSONArray items;

    try {
        items = new JSONArray(
                prefs.getString("media_library_items", "[]"));
    } catch (Exception e) {
        items = new JSONArray();
    }

    File directory = new File(getFilesDir(), "media_library");

    for (int i = 0; i < items.length(); i++) {
        JSONObject item = items.optJSONObject(i);

        if (item == null) continue;

        String stored = item.optString("file", "");
        String mime = item.optString("mime", "");

        if (stored.isEmpty()) continue;

        if (!mime.startsWith("image/") && !mime.startsWith("video/")) {
            continue;
        }

        labels.add(item.optString("name", "Файл"));
        specs.add(Uri.fromFile(
                new File(directory, stored)).toString());
    }

    if (labels.isEmpty()) {
        new AlertDialog.Builder(this)
                .setTitle(MainActivity.this.getString(R.string.s_mediateka_pusta))
                .setMessage("Скачай GIF, видео или фото из интернета "
                        + "или импортируй папку: меню → «Скачать из интернета».")
                .setPositiveButton("🌐 Из интернета",
                        (d, w) -> showOnlineMediaDialog())
                .setNeutralButton(MainActivity.this.getString(R.string.s_import_papki),
                        (d, w) -> chooseMediaFolder())
                .setNegativeButton(MainActivity.this.getString(R.string.s_zakryt), null)
                .show();
        return;
    }

    LinearLayout layout = new LinearLayout(this);
    layout.setOrientation(LinearLayout.VERTICAL);
    layout.setPadding(dp(12), dp(8), dp(12), dp(8));

    EditText search = new EditText(this);
    search.setHint(MainActivity.this.getString(R.string.s_poisk_gif_kot_smeh_tanec));
    search.setSingleLine(true);
    layout.addView(search);

    final ArrayList<String> filteredLabels = new ArrayList<>();
    final ArrayList<String> filteredSpecs = new ArrayList<>();

    filteredLabels.addAll(labels);
    filteredSpecs.addAll(specs);

    final ArrayAdapter<String> adapter = new ArrayAdapter<>(
            this,
            android.R.layout.simple_list_item_1,
            filteredLabels);

    ListView list = new ListView(this);
    list.setAdapter(adapter);
    layout.addView(list, new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(380)));

    final AlertDialog dialog = new AlertDialog.Builder(this)
            .setTitle(MainActivity.this.getString(R.string.s_animaciya_iz_mediateki))
            .setView(layout)
            .setNegativeButton(MainActivity.this.getString(R.string.s_zakryt), null)
            .create();

    search.addTextChangedListener(new TextWatcher() {
        @Override
        public void beforeTextChanged(
                CharSequence text, int start, int count, int after) {
        }

        @Override
        public void onTextChanged(
                CharSequence text, int start, int before, int count) {
        }

        @Override
        public void afterTextChanged(Editable editable) {
            String query = editable.toString()
                    .trim()
                    .toLowerCase(Locale.ROOT);

            filteredLabels.clear();
            filteredSpecs.clear();

            for (int i = 0; i < labels.size(); i++) {
                if (query.isEmpty()
                        || labels.get(i)
                                .toLowerCase(Locale.ROOT)
                                .contains(query)) {
                    filteredLabels.add(labels.get(i));
                    filteredSpecs.add(specs.get(i));
                }
            }

            adapter.notifyDataSetChanged();
        }
    });

    list.setOnItemClickListener((parent, view, position, id) -> {
        if (position < 0 || position >= filteredSpecs.size()) {
            return;
        }

        dialog.dismiss();
        applyAnimationFromLibrary(
                requestCode, filteredSpecs.get(position));
    });

    dialog.show();
}

private void applyAnimationFromLibrary(int requestCode, String uriString) {
    String key;
    String type;

    if (requestCode == PICK_ANIMATION_FOLLOWER) {
        key = "animation_follower_uri";
        type = "follower";
    } else if (requestCode == PICK_ANIMATION_DONATION) {
        key = "animation_donation_uri";
        type = "donation";
    } else {
        if (selectedGiftKey == null) {
            message(MainActivity.this.getString(R.string.s_snachala_vyberi_podarok));
            return;
        }

        key = "animation_gift_" + selectedGiftKey;
        type = "gift";
    }

    prefs.edit()
            .putString(key, uriString)
            .apply();

    message(MainActivity.this.getString(R.string.s_animaciya_sohranena));

    Intent intent = new Intent(this, OverlayService.class);
    intent.putExtra("preview_animation", type);
    intent.putExtra("preview_animation_uri", uriString);

    if ("gift".equals(type)) {
        intent.putExtra(
                "preview_animation_gift_key",
                selectedGiftKey
        );
    }

    try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(intent);
        } else {
            startService(intent);
        }
    } catch (Exception ignored) {
    }
}

private void openAnimationFilePicker(int requestCode) {
    Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
    intent.addCategory(Intent.CATEGORY_OPENABLE);
    intent.setType("*/*");

    intent.putExtra(
            Intent.EXTRA_MIME_TYPES,
            new String[]{
                    "image/*",
                    "video/mp4",
                    "video/webm",
                    "video/3gpp"
            }
    );

    intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
    intent.addFlags(Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);

    try {
        startActivityForResult(intent, requestCode);
    } catch (Exception e) {
        message(MainActivity.this.getString(R.string.s_ne_udalos_otkryt_vybor_fayla));
    }
}


private void testFollowEvent() {
    Intent intent = new Intent(this, OverlayService.class);
    intent.putExtra("test_follow", "yes");
    startOverlay();
    startService(intent);
}

private void testFollowSound() {
    Intent intent = new Intent(this, OverlayService.class);
    intent.putExtra("test_follow_sound", "yes");
    startOverlay();
    startService(intent);
}
private void testSavedAnimation() {
    new AlertDialog.Builder(this)
            .setTitle(MainActivity.this.getString(R.string.s_proverka_animacii))
            .setItems(
                    new String[]{
                            "🔔 Подписка",
                            "🎁 Подарок",
                            "💰 Донат"
                    },
                    (dialog, which) -> {
                        if (which == 0) {
                            testAnimation("follower");
                        } else if (which == 1) {
                            showAnimationGiftCatalog();
                        } else {
                            testAnimation("donation");
                        }
                    }
            )
            .setNegativeButton(MainActivity.this.getString(R.string.s_otmena), null)
            .show();
}


private void testAnimation(String type) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M
            && !Settings.canDrawOverlays(this)) {
        message(MainActivity.this.getString(R.string.s_razreshi_pokaz_poverh_drugih_prilozheniy));
        startActivity(new Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:" + getPackageName())));
        return;
    }

    String key;

    if ("follower".equals(type)) {
        key = "animation_follower_uri";
    } else if ("donation".equals(type)) {
        key = "animation_donation_uri";
    } else if ("gift".equals(type)) {
        if (selectedGiftKey == null || selectedGiftKey.isEmpty()) {
            message(MainActivity.this.getString(R.string.s_snachala_vyberi_podarok));
            return;
        }

        key = "animation_gift_" + selectedGiftKey;
    } else {
        message(MainActivity.this.getString(R.string.s_neizvestnyy_tip_animacii));
        return;
    }

    String uri = prefs.getString(key, "");

    if (uri.isEmpty()) {
        message(MainActivity.this.getString(R.string.s_snachala_vyberi_fayl_animacii));
        return;
    }

    Intent intent = new Intent(this, OverlayService.class);
    intent.putExtra("preview_animation", type);
    intent.putExtra("preview_animation_uri", uri);

    if ("gift".equals(type)) {
        intent.putExtra(
                "preview_animation_gift_key",
                selectedGiftKey
        );
    }

    try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(intent);
        } else {
            startService(intent);
        }

        message(MainActivity.this.getString(R.string.s_zapuskayu_proverku_animacii));
    } catch (Exception e) {
        message(MainActivity.this.getString(R.string.s_ne_udalos_zapustit_animaciyu));
        android.util.Log.e("LiveGiftStudio", "Animation preview error", e);
    }
}



private void showAnimationGiftCatalog() {
    ArrayList<String[]> gifts = allGifts();
    String[] names = new String[gifts.size()];

    for (int i = 0; i < gifts.size(); i++) {
        names[i] = gifts.get(i)[1];
    }

    new AlertDialog.Builder(this)
            .setTitle(MainActivity.this.getString(R.string.s_vyberi_podarok))
            .setItems(names, (dialog, which) -> {
                selectedGiftKey = gifts.get(which)[0];
                selectedGiftName = gifts.get(which)[1];
                selectedAnimationType = "gift";

                String key = "animation_gift_" + selectedGiftKey;

                new AlertDialog.Builder(this)
                        .setTitle(selectedGiftName)
                        .setItems(
                                new String[]{
                                        "🎞️ Назначить фото, GIF или видео",
                                        "▶ Проверить анимацию",
                                        "🗑 Сбросить анимацию"
                                },
                                (d, action) -> {
                                    if (action == 0) {
                                        chooseAnimationFile(
                                                PICK_ANIMATION_GIFT
                                        );
                                    } else if (action == 1) {
                                        testAnimation("gift");
                                    } else {
                                        prefs.edit()
                                                .remove(key)
                                                .apply();

                                        message(MainActivity.this.getString(R.string.s_animaciya_podarka_sbroshena));
                                    }
                                }
                        )
                        .setNegativeButton(MainActivity.this.getString(R.string.s_nazad), null)
                        .show();
            })
            .setNegativeButton(MainActivity.this.getString(R.string.s_otmena), null)
            .show();
}

private void showAppearanceSettings() {
    String[] options = {
            "🌌 Фон приложения",
            "🎨 Цвет кнопок",
            "🔘 Форма кнопок",
            "🔠 Размер текста",
            "✏️ Изменить надпись кнопки",
            "🔤 Шрифт текста в оверлее",
            "🔠 Размер текста в оверлее"
    };

    new AlertDialog.Builder(this)
            .setTitle(MainActivity.this.getString(R.string.s_oformlenie_livegiftstudio))
            .setItems(options, (dialog, which) -> {
                switch (which) {
                    case 0:
                        chooseAppBackground();
                        break;
                    case 1:
                        chooseButtonColor();
                        break;
                    case 2:
                        chooseButtonShape();
                        break;
                    case 3:
                        chooseAppFontSize();
                        break;
                    case 4:
                        editButtonLabel();
                        break;
                    case 5:
                        showFontSettings();
                        break;
                    case 6:
                        chooseOverlayTextSize();
                        break;
                }
            })
            .setNegativeButton(MainActivity.this.getString(R.string.s_zakryt), null)
            .show();
}

private void chooseAppBackground() {
    String[] names = {"🌌 Тёмно-синий", "⚫ Чёрный", "🟣 Фиолетовый", "🟢 Тёмно-зелёный"};
    int[] colors = {
            0xFF030716,
            0xFF101010,
            0xFF211038,
            0xFF06251C
    };

    new AlertDialog.Builder(this)
            .setTitle(MainActivity.this.getString(R.string.s_vyberi_fon))
            .setItems(names, (dialog, which) -> {
                prefs.edit().putInt("app_bg_color", colors[which]).apply();
                buildInterface();
            })
            .setNegativeButton(MainActivity.this.getString(R.string.s_otmena), null)
            .show();
}

private void chooseButtonColor() {
    String[] names = {"💗 Розовый", "💙 Синий", "💜 Фиолетовый", "💚 Зелёный", "🧡 Оранжевый"};
    int[] colors = {
            0xFFFF1493,
            0xFF087BFF,
            0xFF7928FF,
            0xFF00C853,
            0xFFFF8800
    };

    new AlertDialog.Builder(this)
            .setTitle(MainActivity.this.getString(R.string.s_vyberi_cvet_knopok))
            .setItems(names, (dialog, which) -> {
                prefs.edit().putInt("button_color", colors[which]).apply();
                buildInterface();
            })
            .setNegativeButton(MainActivity.this.getString(R.string.s_otmena), null)
            .show();
}

private void chooseButtonShape() {
    String[] names = {"⬜ Квадратные", "▢ Слегка закруглённые", "⭕ Сильно закруглённые"};
    int[] radiuses = {4, 14, 25};

    new AlertDialog.Builder(this)
            .setTitle(MainActivity.this.getString(R.string.s_forma_knopok))
            .setItems(names, (dialog, which) -> {
                prefs.edit().putInt("button_radius", radiuses[which]).apply();
                buildInterface();
            })
            .setNegativeButton(MainActivity.this.getString(R.string.s_otmena), null)
            .show();
}

private void chooseAppFontSize() {
    String[] names = {"Маленький", "Обычный", "Крупный", "Очень крупный"};
    int[] sizes = {13, 16, 19, 22};

    new AlertDialog.Builder(this)
            .setTitle(MainActivity.this.getString(R.string.s_razmer_teksta))
            .setItems(names, (dialog, which) -> {
                prefs.edit().putInt("app_font_size", sizes[which]).apply();
                buildInterface();
            })
            .setNegativeButton(MainActivity.this.getString(R.string.s_otmena), null)
            .show();
}

private void editButtonLabel() {
    // Показываем только кнопки открытой вкладки: подписи хранятся
    // отдельно для каждого раздела, поэтому индекс один на экран.
    if (rowLabelKeys.isEmpty()) {
        message("В этом разделе пока нечего переименовывать");
        return;
    }

    String[] buttons = new String[rowLabelNames.size()];

    for (int i = 0; i < buttons.length; i++) {
        buttons[i] = rowLabelNames.get(i).replace("\n", " ");
    }

    new AlertDialog.Builder(this)
            .setTitle(MainActivity.this.getString(R.string.s_kakuyu_knopku_izmenit))
            .setItems(buttons, (dialog, which) -> {
                EditText input = new EditText(this);
                input.setHint(MainActivity.this.getString(R.string.s_novyy_tekst_ili_emodzi));
                input.setSingleLine(false);

                String key = rowLabelKeys.get(which);

                new AlertDialog.Builder(this)
                        .setTitle(MainActivity.this.getString(R.string.s_novaya_nadpis))
                        .setView(input)
                        .setPositiveButton(MainActivity.this.getString(R.string.s_sohranit), (d, w) -> {
                            String value = input.getText().toString().trim();
                            if (!value.isEmpty()) {
                                prefs.edit()
        .putString(key, value)
        .apply();

buildInterface();
message(MainActivity.this.getString(R.string.s_nadpis_sohranena));
                            }
                        })
                        .setNegativeButton(MainActivity.this.getString(R.string.s_otmena), null)
                        .show();
            })
            .setNegativeButton(MainActivity.this.getString(R.string.s_otmena), null)
            .show();
}

private void resetAppearance() {
    android.content.SharedPreferences.Editor editor = prefs.edit();

    editor.remove("app_bg_color");
    editor.remove("button_color");
    editor.remove("button_radius");
    editor.remove("app_font_size");

    // Подписи кнопок теперь хранятся отдельно для каждой вкладки.
    for (String[] section : SECTIONS) {
        for (int i = 0; i < 28; i++) {
            editor.remove("custom_label_" + section[0] + "_" + i);
        }
    }

    editor.apply();
    buildInterface();
    message(MainActivity.this.getString(R.string.s_oformlenie_sbrosheno));
}
      
// ------------------------------------------------------------------
// Журнал падений: без него на телефоне видно только «приложение
// остановлено», а причину не узнать.
// ------------------------------------------------------------------
private void installCrashLogger() {
    final Thread.UncaughtExceptionHandler previous =
            Thread.getDefaultUncaughtExceptionHandler();

    Thread.setDefaultUncaughtExceptionHandler((thread, error) -> {
        try {
            java.io.StringWriter writer = new java.io.StringWriter();
            error.printStackTrace(new java.io.PrintWriter(writer));

            java.io.File file = new java.io.File(
                    getFilesDir(), "last_crash.txt");

            try (java.io.FileWriter out =
                         new java.io.FileWriter(file, false)) {
                out.write(new java.util.Date().toString());
                out.write("\n\n");
                out.write(writer.toString());
            }
        } catch (Throwable ignored) {
        }

        if (previous != null) {
            previous.uncaughtException(thread, error);
        }
    });
}

private void showCrashLog() {
    try {
        java.io.File file = new java.io.File(
                getFilesDir(), "last_crash.txt");

        if (!file.exists()) {
            message(MainActivity.this.getString(R.string.s_oshibok_ne_bylo));
            return;
        }

        showCrashDialog(readFileText(file), file, false);
    } catch (Throwable error) {
        message(MainActivity.this.getString(R.string.s_ne_udalos_prochitat_zhurnal));
    }
}

private void showLastCrashIfAny() {
    try {
        final java.io.File file = new java.io.File(
                getFilesDir(), "last_crash.txt");

        if (!file.exists()) return;

        long modified = file.lastModified();

        if (prefs.getLong("last_crash_shown", 0) == modified) {
            return;
        }

        prefs.edit()
                .putLong("last_crash_shown", modified)
                .apply();

        String text = readFileText(file);

        if (text.trim().isEmpty()) return;

        showCrashDialog(text, file, true);
    } catch (Throwable ignored) {
    }
}

private void showCrashDialog(
        String text, final java.io.File file, boolean deleteOffer) {
    try {
        // В диалоге показываем начало стека — этого хватает,
        // чтобы понять, где упало.
        TextView view = new TextView(this);
        view.setText(text.length() > 4000
                ? text.substring(0, 4000)
                : text);
        view.setTextSize(11);
        view.setTextColor(0xFF1A2233);
        view.setTypeface(Typeface.MONOSPACE);
        view.setTextIsSelectable(true);
        view.setPadding(dp(12), dp(10), dp(12), dp(10));

        ScrollView scroll = new ScrollView(this);
        scroll.addView(view);

        new AlertDialog.Builder(this)
                .setTitle(MainActivity.this.getString(R.string.s_proshlyy_zapusk_upal))
                .setView(scroll)
                .setPositiveButton(MainActivity.this.getString(R.string.s_skopirovat), (d, w) -> {
                    try {
                        android.content.ClipboardManager clipboard =
                                (android.content.ClipboardManager)
                                        getSystemService(CLIPBOARD_SERVICE);

                        clipboard.setPrimaryClip(
                                android.content.ClipData.newPlainText(
                                        "crash", text));

                        message(MainActivity.this.getString(R.string.s_tekst_oshibki_skopirovan));
                    } catch (Exception error) {
                        message(MainActivity.this.getString(R.string.s_ne_udalos_skopirovat));
                    }
                })
                .setNeutralButton(MainActivity.this.getString(R.string.s_udalit), (d, w) -> {
                    file.delete();
                    message(MainActivity.this.getString(R.string.s_zapis_ob_oshibke_udalena));
                })
                .setNegativeButton(MainActivity.this.getString(R.string.s_zakryt), null)
                .show();
    } catch (Throwable ignored) {
    }
}

private String readFileText(java.io.File file) {
    StringBuilder body = new StringBuilder();

    try (java.io.BufferedReader reader =
                 new java.io.BufferedReader(
                         new java.io.FileReader(file))) {
        String line;

        while ((line = reader.readLine()) != null) {
            body.append(line).append('\n');
        }
    } catch (Exception ignored) {
    }

    return body.toString();
}

private int dp(float value) {
    return (int) (value * getResources()
            .getDisplayMetrics().density + 0.5f);
}


private void addSectionHeader(String text) {
    TextView header = new TextView(this);
    header.setText(text);
    header.setTextSize(12);
    header.setTypeface(null, android.graphics.Typeface.BOLD);
    header.setTextColor(0xFF7C8BB8);
    header.setLetterSpacing(0.12f);
    header.setPadding(dp(6), dp(16), dp(6), dp(8));
    container.addView(header);
}

private void addMenuRow(
        String leftText, int leftColor,
        String rightText, int rightColor,
        View.OnClickListener leftAction,
        View.OnClickListener rightAction) {

    LinearLayout row = new LinearLayout(this);
    row.setOrientation(LinearLayout.HORIZONTAL);
    row.setGravity(Gravity.CENTER_VERTICAL);

    LinearLayout.LayoutParams rowParams =
            new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);

    rowParams.setMargins(0, 0, 0, dp(10));
    container.addView(row, rowParams);

    int rowIndex = menuRowIndex++;

    // Ключ подписи включает вкладку: иначе переименование кнопки
    // в одном разделе меняло бы кнопку с тем же номером в другом.
    String leftKey = "custom_label_" + activeSection
            + "_" + (rowIndex * 2);
    String rightKey = "custom_label_" + activeSection
            + "_" + (rowIndex * 2 + 1);

    rowLabelKeys.add(leftKey);
    rowLabelNames.add(leftText);
    rowLabelKeys.add(rightKey);
    rowLabelNames.add(rightText);

    row.addView(createNeonButton(
            leftText, leftColor, leftAction, leftKey),
            new LinearLayout.LayoutParams(
                    0, dp(112), 1f));

    View gap = new View(this);
    row.addView(gap,
            new LinearLayout.LayoutParams(dp(10), 1));

    row.addView(createNeonButton(
            rightText, rightColor, rightAction, rightKey),
            new LinearLayout.LayoutParams(
                    0, dp(112), 1f));
}


private TextView createNeonButton(
        String text,
        int color,
        View.OnClickListener listener,
        String buttonId) {

    TextView button = new TextView(this);

    String savedText = prefs.getString(buttonId, null);

    if (savedText != null && !savedText.trim().isEmpty()) {
        button.setText(savedText + "\n›");
    } else {
        button.setText(text + "\n›");
    }

    button.setTextColor(Color.WHITE);
    button.setTextSize(prefs.getInt("app_font_size", 16));
    button.setTypeface(null, android.graphics.Typeface.BOLD);
    button.setGravity(Gravity.CENTER);
    button.setPadding(dp(5), dp(6), dp(5), dp(6));
    button.setMaxLines(4);

    color = prefs.getInt("button_color", color);
    button.setShadowLayer(dp(4), 0, 0, color);
    button.setClickable(true);
    button.setFocusable(true);
    button.setOnClickListener(listener);

    int darker = darken(color);

    GradientDrawable background = new GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            new int[]{
                    lighten(color),
                    color,
                    darker,
                    Color.rgb(8, 12, 36)
            });

    background.setCornerRadius(
            dp(prefs.getInt("button_radius", 25)));

    background.setStroke(dp(2), lighten(color));

    button.setBackground(background);
    button.setElevation(dp(5));

    return button;
}

// Открыть категории библиотеки
private void showSoundLibrary() {
    String[] categories = {
            "😂 Мемы",
            "🤣 Смешные фразы",
            "🎵 Мелодии",
            "💥 Эффекты"
    };

    new AlertDialog.Builder(this)
            .setTitle(MainActivity.this.getString(R.string.s_biblioteka_zvukov))
            .setItems(categories, (dialog, which) -> {
                switch (which) {
                    case 0:
                        showLibraryCategory("memes");
                        break;
                    case 1:
                        showLibraryCategory("funny");
                        break;
                    case 2:
                        showLibraryCategory("melodies");
                        break;
                    case 3:
                        showLibraryCategory("effects");
                        break;
                }
            })
            .setNegativeButton(MainActivity.this.getString(R.string.s_zakryt), null)
            .show();
}

// Название категории
private String getLibraryCategoryName(String category) {
    switch (category) {
        case "memes":
            return "Мемы";
        case "funny":
            return "Смешные фразы";
        case "melodies":
            return "Мелодии";
        default:
            return "Эффекты";
    }
}

// Ключ для хранения списка
private String getLibraryKey(String category) {
    switch (category) {
        case "memes":
            return LIBRARY_MEMES;
        case "funny":
            return LIBRARY_FUNNY;
        case "melodies":
            return LIBRARY_MELODIES;
        default:
            return LIBRARY_EFFECTS;
    }
}

// Прочитать список звуков из памяти телефона
private JSONArray getLibrarySounds(String category) {
    try {
        return new JSONArray(
                prefs.getString(getLibraryKey(category), "[]")
        );
    } catch (Exception e) {
        return new JSONArray();
    }
}

// Показать все записи в категории
private void showLibraryCategory(String category) {
    libraryCategory = category;

    JSONArray sounds = getLibrarySounds(category);
    ArrayList<String> names = new ArrayList<>();

    for (int i = 0; i < sounds.length(); i++) {
        JSONObject sound = sounds.optJSONObject(i);

        if (sound != null) {
            names.add("🎵 " + sound.optString("name", "Звук"));
        } else {
            // Не пропускаем битую запись, иначе индексы в списке
            // разъедутся с индексами в JSON.
            names.add("⚠️ Повреждённая запись");
        }
    }

    String[] items = names.toArray(new String[0]);

    AlertDialog dialog = new AlertDialog.Builder(this)
            .setTitle("📂 " + getLibraryCategoryName(category))
            .setItems(items, (d, which) -> {
                showLibrarySoundOptions(category, which);
            })
            .setPositiveButton(MainActivity.this.getString(R.string.s_dobavit_zvuk), (d, w) -> {
                chooseLibrarySound(category);
            })
            .setNegativeButton(MainActivity.this.getString(R.string.s_nazad), (d, w) -> {
                showSoundLibrary();
            })
            .create();

    dialog.show();

    // Если список пустой, всё равно можно добавлять записи
    if (names.isEmpty()) {
        dialog.setTitle(
                "📂 " + getLibraryCategoryName(category)
                        + "\nСписок пуст. Добавь аудиофайл."
        );
    }
}

// Выбор аудиофайла с телефона
private void chooseLibrarySound(String category) {
    libraryCategory = category;

    Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
    intent.addCategory(Intent.CATEGORY_OPENABLE);
    intent.setType("audio/*");
    intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
    intent.addFlags(Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);

    try {
        int requestCode;

        switch (category) {
            case "memes":
                requestCode = 504;
                break;
            case "funny":
                requestCode = 505;
                break;
            case "melodies":
                requestCode = 506;
                break;
            default:
                requestCode = 507;
                break;
        }

        startActivityForResult(intent, requestCode);
    } catch (Exception e) {
        message(MainActivity.this.getString(R.string.s_ne_udalos_otkryt_vybor_audiofayla));
    }
}

// Меню отдельной записи

private void showLibrarySoundOptions(String category, int index) {
    JSONArray sounds = getLibrarySounds(category);
    JSONObject sound = sounds.optJSONObject(index);

    if (sound == null) {
        message(MainActivity.this.getString(R.string.s_zapis_ne_naydena));
        return;
    }

    String name = sound.optString("name", "Звук");
    String uri = sound.optString("uri", "");

    new AlertDialog.Builder(this)
            .setTitle("🎵 " + name)
            .setItems(
                    new String[]{
                            "▶ Проверить звук",
                            "⏸ Пауза / продолжить",
                            "🔔 Назначить на подписку",
                            "🗑 Удалить запись"
                    },
                    (dialog, which) -> {
                        if (which == 0) {
                            playLibrarySound(category, index);
                        } else if (which == 1) {
                            pauseLibrarySound();
                        } else if (which == 2) {
                            if (uri.isEmpty()) {
                                message(MainActivity.this.getString(R.string.s_fayl_ne_nayden));
                                return;
                            }

                            prefs.edit()
                                    .putString("follow_sound_uri", uri)
                                    .apply();

                            message("Звук назначен на подписку: " + name);
                        } else {
                            deleteLibrarySound(category, index);
                        }
                    }
            )
            .setNegativeButton(MainActivity.this.getString(R.string.s_nazad), (d, w) -> {
                showLibraryCategory(category);
            })
            .show();
}

// Запуск или продолжение прослушивания
private void playLibrarySound(String category, int index) {
    JSONArray sounds = getLibrarySounds(category);
    JSONObject sound = sounds.optJSONObject(index);

    if (sound == null) {
        message(MainActivity.this.getString(R.string.s_zvuk_ne_nayden));
        return;
    }

    String uriText = sound.optString("uri", "");

    if (uriText.isEmpty()) {
        message(MainActivity.this.getString(R.string.s_fayl_ne_nayden));
        return;
    }

    // Если этот же файл уже стоит на паузе — продолжить.
    // Категорию сравниваем тоже: индекс 0 есть в каждой категории.
    if (previewPlayer != null
            && playingLibrarySound == index
            && category.equals(playingLibraryCategory)) {
        try {
            if (!previewPlayer.isPlaying()) {
                previewPlayer.start();
                message(MainActivity.this.getString(R.string.s_vosproizvedenie_prodolzheno));
                return;
            }
        } catch (Exception ignored) {}
    }

    stopPreview();

    try {
        previewPlayer = new MediaPlayer();
        playingLibrarySound = index;
        playingLibraryCategory = category;

        previewPlayer.setDataSource(
                this, Uri.parse(uriText)
        );

        previewPlayer.setOnPreparedListener(player -> {
            player.start();
            message("▶ " + sound.optString("name", "Звук"));
        });

        previewPlayer.setOnCompletionListener(player -> {
            stopPreview();
        });

        previewPlayer.setOnErrorListener((player, what, extra) -> {
            stopPreview();
            message(MainActivity.this.getString(R.string.s_ne_udalos_vosproizvesti_fayl));
            return true;
        });

        previewPlayer.prepareAsync();

    } catch (Exception e) {
        stopPreview();
        message(MainActivity.this.getString(R.string.s_oshibka_vosproizvedeniya));
    }
}

// Пауза
private void pauseLibrarySound() {
    if (previewPlayer == null) {
        message(MainActivity.this.getString(R.string.s_seychas_nichego_ne_igraet));
        return;
    }

    try {
        if (previewPlayer.isPlaying()) {
            previewPlayer.pause();
            message(MainActivity.this.getString(R.string.s_zvuk_postavlen_na_pauzu));
        } else {
            previewPlayer.start();
            message(MainActivity.this.getString(R.string.s_vosproizvedenie_prodolzheno_2));
        }
    } catch (Exception e) {
        stopPreview();
        message(MainActivity.this.getString(R.string.s_ne_udalos_postavit_zvuk_na_pauzu));
    }
}

// Удалить одну запись
private void deleteLibrarySound(String category, int index) {
    JSONArray oldSounds = getLibrarySounds(category);
    JSONArray newSounds = new JSONArray();

    for (int i = 0; i < oldSounds.length(); i++) {
        if (i != index) {
            newSounds.put(oldSounds.optJSONObject(i));
        }
    }

    prefs.edit()
            .putString(getLibraryKey(category), newSounds.toString())
            .apply();

    stopPreview();
    message(MainActivity.this.getString(R.string.s_zapis_udalena));

    showLibraryCategory(category);
}
            
    private void showGiftCatalog() {
        // Каталог часто открывается после фоновых операций (разбор
        // папок, раскладка по названиям) — если активность уже ушла,
        // dialog.show() падает BadTokenException и роняет приложение.
        if (isFinishing() || isDestroyed()) return;

        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(dp(14), dp(10), dp(14), dp(4));

        TextView hint = new TextView(this);
        hint.setText(MainActivity.this.getString(R.string.s_nazhmi_na_podarok_vyberesh_emu_zvuk));
        hint.setTextColor(Color.rgb(170, 185, 220));
        hint.setTextSize(13);
        layout.addView(hint);

        EditText search = new EditText(this);
        search.setHint(MainActivity.this.getString(R.string.s_nayti_podarok));
        search.setSingleLine(true);
        layout.addView(search);

        ScrollView scroll = new ScrollView(this);
        LinearLayout grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(grid);

        layout.addView(scroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(430)));

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(MainActivity.this.getString(R.string.s_podarki_i_zvuki))
                .setView(layout)
                .setNegativeButton(MainActivity.this.getString(R.string.s_zakryt), null)
                .create();

        renderGiftGrid(grid, "", dialog);

        search.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(
                    CharSequence s, int start, int count, int after) {}

            @Override
            public void onTextChanged(
                    CharSequence s, int start, int before, int count) {
                giftGridLimit = 60;
                renderGiftGrid(grid, s.toString(), dialog);
            }

            @Override
            public void afterTextChanged(Editable s) {}
        });

        dialog.show();
    }

    private void renderGiftGrid(
            LinearLayout grid, String query, AlertDialog dialog) {
        grid.removeAllViews();

        String q = query.toLowerCase(Locale.ROOT).trim();
        LinearLayout row = null;
        int shown = 0;
        int matched = 0;

        for (String[] gift : allGifts()) {
            String key = gift[0];
            String name = gift[1];

            if (!q.isEmpty()
                    && !name.toLowerCase(Locale.ROOT).contains(q)
                    && !key.toLowerCase(Locale.ROOT).contains(q)) {
                continue;
            }

            matched++;

            if (shown >= giftGridLimit) {
                continue;
            }

            if (shown % 2 == 0) {
                row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                grid.addView(row, new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT));
            }

            LinearLayout.LayoutParams cardParams =
                    new LinearLayout.LayoutParams(
                            0,
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                            1f);
            cardParams.setMargins(dp(4), dp(4), dp(4), dp(4));

            row.addView(createGiftCard(key, name, dialog), cardParams);

            shown++;
        }

        if (matched > shown) {
            Button more = new Button(this);
            more.setText("Показать ещё "
                    + Math.min(60, matched - shown)
                    + " из " + matched);
            more.setOnClickListener(v -> {
                giftGridLimit += 60;
                renderGiftGrid(grid, query, dialog);
            });
            grid.addView(more);
        }

        if (shown == 0) {
            TextView empty = new TextView(this);
            empty.setText(MainActivity.this.getString(R.string.s_nichego_ne_naydeno));
            empty.setTextColor(Color.WHITE);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(0, dp(28), 0, dp(28));
            grid.addView(empty);
        }
    }

    private View createGiftCard(
            String key, String name, AlertDialog dialog) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER);
        card.setPadding(dp(8), dp(12), dp(8), dp(12));

        GradientDrawable background = new GradientDrawable();
        background.setColor(0xFF141B33);
        background.setCornerRadius(dp(16));
        background.setStroke(dp(1), 0xFF2A3766);
        card.setBackground(background);

        ImageView icon = new ImageView(this);
        icon.setScaleType(ImageView.ScaleType.FIT_CENTER);

        android.graphics.Bitmap customIcon = loadGiftIcon(key);

        if (customIcon != null) {
            icon.setImageBitmap(customIcon);
        } else {
            int imageId = getResources().getIdentifier(
                    "gift_" + key, "drawable", getPackageName());

            // Для «Коронки» отдельной иконки нет — берём иконку короны.
            if (imageId == 0 && "little_crown".equals(key)) {
                imageId = getResources().getIdentifier(
                        "gift_crown", "drawable", getPackageName());
            }

            if (imageId == 0) {
                imageId = getResources().getIdentifier(
                        "gift_default", "drawable", getPackageName());
            }

            if (imageId != 0) {
                icon.setImageResource(imageId);
            }
        }

        if (icon.getDrawable() != null) {
            card.addView(icon, new LinearLayout.LayoutParams(
                    dp(52), dp(52)));
        }

        TextView title = new TextView(this);
        title.setText(name);
        title.setTextColor(Color.WHITE);
        title.setTextSize(14);
        title.setGravity(Gravity.CENTER);
        title.setMaxLines(2);
        card.addView(title);

        String currentSpec = prefs.getString("gift_sound_" + key, null);

        TextView sound = new TextView(this);
        sound.setText(soundSpecLabel(currentSpec));
        sound.setTextSize(11);
        sound.setTextColor(0xFF8FE3FF);
        sound.setGravity(Gravity.CENTER);
        sound.setPadding(0, dp(6), 0, 0);
        sound.setMaxLines(2);
        card.addView(sound);

        // Кнопка прослушивания прямо на карточке: играет тот же звук,
        // который зазвучит в эфире (свой файл, встроенный или стандартный
        // именно для этого подарка).
        TextView play = new TextView(this);
        play.setText("▶ Прослушать");
        play.setTextSize(11);
        play.setTextColor(0xFF7CFFB2);
        play.setGravity(Gravity.CENTER);
        play.setPadding(dp(8), dp(5), dp(8), dp(5));

        GradientDrawable playBackground = new GradientDrawable();
        playBackground.setColor(0xFF10261C);
        playBackground.setCornerRadius(dp(10));
        playBackground.setStroke(dp(1), 0xFF2C6B4A);
        play.setBackground(playBackground);

        LinearLayout.LayoutParams playParams =
                new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT);
        playParams.topMargin = dp(6);
        play.setOnClickListener(v -> previewGiftSound(key, name));
        card.addView(play, playParams);

        // Клик закрывает каталог: после выбора звука он откроется
        // заново, уже с новой подписью на карточке.
        card.setOnClickListener(v -> {
            dialog.dismiss();
            showGiftSoundPicker(key, name);
        });

        return card;
    }

    private String soundSpecLabel(String spec) {
        if (spec == null || spec.trim().isEmpty()) {
            return "🔊 Стандартный звук";
        }

        if ("none".equals(spec)) {
            return "🔇 Без звука";
        }

        if (spec.startsWith("raw:")) {
            String id = spec.substring(4);

            for (int i = 0; i < RECOMMENDED_SFX.length; i++) {
                if (RECOMMENDED_SFX[i].equals(id)) {
                    return RECOMMENDED_SFX_NAMES[i];
                }
            }

            for (int i = 0; i < TIKFINITY_SFX.length; i++) {
                if (TIKFINITY_SFX[i].equals(id)) {
                    return TIKFINITY_SFX_NAMES[i];
                }
            }

            return "🔥 Встроенный звук";
        }

        String fileName = soundFileName(spec);

        return fileName.isEmpty()
                ? "🎵 Свой файл"
                : "🎵 " + fileName;
    }

    // Короткое имя файла для подписи на карточке: «track.mp3» → «track».
    private String soundFileName(String spec) {
        if (soundNameCache.containsKey(spec)) {
            return soundNameCache.get(spec);
        }

        String name = "";

        try {
            Uri uri = Uri.parse(spec);

            if ("content".equals(uri.getScheme())) {
                try (android.database.Cursor cursor =
                             getContentResolver().query(
                                     uri,
                                     new String[]{
                                             android.provider.OpenableColumns
                                                     .DISPLAY_NAME
                                     },
                                     null, null, null)) {
                    if (cursor != null && cursor.moveToFirst()) {
                        name = cursor.getString(0);
                    }
                } catch (Exception ignored) {
                }
            }

            if (name == null) name = "";

            if (name.trim().isEmpty()) {
                String segment = uri.getLastPathSegment();

                if (segment != null) {
                    int slash = segment.lastIndexOf('/');
                    if (slash >= 0) segment = segment.substring(slash + 1);

                    int colon = segment.lastIndexOf(':');
                    if (colon >= 0) segment = segment.substring(colon + 1);

                    name = Uri.decode(segment);
                }
            }
        } catch (Exception ignored) {
        }

        if (name == null) name = "";

        name = name.replaceAll("\\.[A-Za-z0-9]{2,4}$", "").trim();

        if (name.length() > 24) {
            name = name.substring(0, 23) + "…";
        }

        soundNameCache.put(spec, name);

        return name;
    }

    private void previewGiftSound(String giftKey, String giftName) {
        String spec = prefs.getString("gift_sound_" + giftKey, null);

        if ("none".equals(spec)) {
            stopSfxPreview();
            message("🔇 Для «" + giftName + "» звук выключен");
            return;
        }

        previewSoundSpec(spec, giftKey);
    }

    private void showGiftSoundPicker(String giftKey, String giftName) {
        String current = prefs.getString(
                "gift_sound_" + giftKey, null);

        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(dp(12), dp(8), dp(12), dp(4));

        ScrollView scroll = new ScrollView(this);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(list);

        layout.addView(scroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(430)));

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Звук для «" + giftName + "»")
                .setView(layout)
                .setNeutralButton(MainActivity.this.getString(R.string.s_svoy_fayl), (d, w) -> {
                    selectedGiftKey = giftKey;
                    selectedGiftName = giftName;
                    chooseSound();
                })
                .setNegativeButton(MainActivity.this.getString(R.string.s_zakryt), null)
                .create();

        addSoundRow(list, "🔊 Стандартный звук", null,
                current, giftKey, dialog);

        addSoundRow(list, "🔇 Без звука", "none",
                current, giftKey, dialog);

        addSoundHeader(list, "🔥 Рекомендуемые");

        for (int i = 0; i < RECOMMENDED_SFX.length; i++) {
            addSoundRow(list, RECOMMENDED_SFX_NAMES[i],
                    "raw:" + RECOMMENDED_SFX[i],
                    current, giftKey, dialog);
        }

        addSoundHeader(list, "🎵 Звуки TikFinity");

        for (int i = 0; i < TIKFINITY_SFX.length; i++) {
            addSoundRow(list, TIKFINITY_SFX_NAMES[i],
                    "raw:" + TIKFINITY_SFX[i],
                    current, giftKey, dialog);
        }

        TextView online = new TextView(this);
        online.setText("🌐 Найти любой звук (TikFinity / MyInstants)");
        online.setTextColor(0xFFFFD166);
        online.setTextSize(15);
        online.setPadding(dp(10), dp(12), dp(10), dp(12));

        GradientDrawable onlineBackground = new GradientDrawable();
        onlineBackground.setColor(0xFF2A1E0A);
        onlineBackground.setCornerRadius(dp(10));
        onlineBackground.setStroke(dp(1), 0xFF6B4A12);
        online.setBackground(onlineBackground);
        online.setOnClickListener(v -> {
            dialog.dismiss();
            showTikfinitySearch(giftKey, giftName);
        });
        list.addView(online);

        final int libraryCount = countLibrarySounds();

        addSoundHeader(list, libraryCount > 0
                ? "📚 Мои звуки (" + libraryCount + ")"
                : "📚 Мои звуки");

        TextView browse = new TextView(this);
        browse.setText(libraryCount > 0
                ? "🔎 Выбрать из моих звуков"
                : "📥 Импортировать папку со звуками");
        browse.setTextColor(0xFF8FE3FF);
        browse.setTextSize(16);
        browse.setPadding(dp(10), dp(12), dp(10), dp(12));

        GradientDrawable browseBackground = new GradientDrawable();
        browseBackground.setColor(0xFF0B1A2A);
        browseBackground.setCornerRadius(dp(10));
        browse.setBackground(browseBackground);

        browse.setOnClickListener(v -> {
            dialog.dismiss();

            if (libraryCount > 0) {
                showLibrarySoundSearch(giftKey, giftName);
            } else {
                chooseSoundsFolder();
            }
        });

        list.addView(browse);

        dialog.show();
    }

    // Поиск и скачивание звуков из каталога TikFinity (MyInstants).
    private void showTikfinitySearch(String giftKey, String giftName) {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(dp(12), dp(8), dp(12), dp(4));

        EditText query = new EditText(this);
        query.setHint("Поиск: fart, vine, bruh, смех…");
        query.setSingleLine(true);
        layout.addView(query);

        Button find = new Button(this);
        find.setText("🔍 Найти");
        layout.addView(find);

        TextView status = new TextView(this);
        status.setTextColor(0xFF334155);
        status.setTextSize(13);
        status.setPadding(0, dp(4), 0, dp(4));
        layout.addView(status);

        ScrollView scroll = new ScrollView(this);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(list);
        layout.addView(scroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(430)));

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("🎵 Звуки TikFinity")
                .setView(layout)
                .setNegativeButton(MainActivity.this.getString(R.string.s_zakryt), null)
                .create();

        find.setOnClickListener(v -> loadTikfinitySounds(
                query.getText().toString(), list, status,
                giftKey, giftName, dialog));

        dialog.show();
        loadTikfinitySounds("", list, status, giftKey, giftName, dialog);
    }

    private void loadTikfinitySounds(
            String query,
            LinearLayout list,
            TextView status,
            String giftKey,
            String giftName,
            AlertDialog dialog) {
        status.setText("⏳ Загрузка каталога…");
        list.removeAllViews();

        new Thread(() -> {
            ArrayList<String[]> items = new ArrayList<>();
            java.util.HashSet<String> seen = new java.util.HashSet<>();
            String error = null;

            try {
                String q = query == null ? "" : query.trim();

                // Если запрос на русском — ищем ещё и английский перевод,
                // чтобы находилось больше звуков.
                ArrayList<String> queries = new ArrayList<>();
                queries.add(q);

                if (!q.isEmpty()) {
                    String translated = translateSoundQuery(q);
                    if (!translated.isEmpty()
                            && !translated.equalsIgnoreCase(q)) {
                        queries.add(translated);
                    }
                }

                for (int qi = 0; qi < queries.size(); qi++) {
                    String search = queries.get(qi);
                    int maxPages = search.isEmpty() ? 4 : 8;

                    for (int page = 1; page <= maxPages; page++) {
                        final int pageNum = page;
                        final String searchLabel = search;

                        runOnUiThread(() -> {
                            if (searchLabel.isEmpty()) {
                                status.setText("⏳ Загрузка каталога… страница "
                                        + pageNum);
                            } else {
                                status.setText("⏳ Ищу «" + searchLabel
                                        + "»… страница " + pageNum);
                            }
                        });

                        String url;
                        if (search.isEmpty()) {
                            url = "https://www.myinstants.com/en/index/us/";
                            if (page > 1) url += "?page=" + page;
                        } else {
                            url = "https://www.myinstants.com/en/search/?name="
                                    + Uri.encode(search);
                            if (page > 1) url += "&page=" + page;
                        }

                        ArrayList<String[]> pageItems;
                        try {
                            okhttp3.Request request =
                                    new okhttp3.Request.Builder()
                                            .url(url)
                                            .header("User-Agent",
                                                    "Mozilla/5.0 (Linux; Android 13)")
                                            .build();

                            pageItems = new ArrayList<>();
                            try (okhttp3.Response response =
                                         httpClient.newCall(request).execute()) {
                                if (response.isSuccessful()
                                        && response.body() != null) {
                                    pageItems.addAll(parseMyInstants(
                                            response.body().string()));
                                } else if (items.isEmpty() && page == 1
                                        && qi == 0) {
                                    error = "Сервер ответил "
                                            + response.code();
                                }
                            }
                        } catch (Exception e) {
                            if (items.isEmpty()) {
                                error = "Нет связи с MyInstants: "
                                        + e.getMessage();
                            }
                            break;
                        }

                        int addedThisPage = 0;
                        for (String[] item : pageItems) {
                            if (seen.add(item[1])) {
                                items.add(item);
                                addedThisPage++;
                            }
                        }

                        if (pageItems.isEmpty() || addedThisPage == 0) {
                            break;
                        }

                        if (items.size() >= 150) {
                            break;
                        }
                    }

                    if (items.size() >= 150) {
                        break;
                    }
                }
            } catch (Exception e) {
                if (items.isEmpty()) {
                    error = "Нет связи с MyInstants: " + e.getMessage();
                }
            }

            final ArrayList<String[]> found = items;
            final String failure = error;

            runOnUiThread(() -> {
                list.removeAllViews();

                if (failure != null && found.isEmpty()) {
                    status.setText("❌ " + failure);
                    return;
                }

                if (found.isEmpty()) {
                    status.setText("Ничего не нашлось. Попробуй другой запрос "
                            + "(например, по-английски: fart, cat, laugh).");
                    return;
                }

                status.setText("Найдено: " + found.size()
                        + ". ▶ — послушать, ⬇ — скачать и назначить.");

                int limit = Math.min(found.size(), 120);

                for (int i = 0; i < limit; i++) {
                    final String name = found.get(i)[0];
                    final String soundUrl = found.get(i)[1];
                    addOnlineSoundRow(list, name, soundUrl,
                            giftKey, giftName, status, dialog);
                }
            });
        }).start();
    }

    private String translateSoundQuery(String query) {
        String[] tokens = query.toLowerCase(Locale.ROOT).split("\\s+");
        StringBuilder result = new StringBuilder();
        boolean translated = false;

        String[][] stems = {
                {"смех", "laugh"}, {"рж", "laugh"}, {"хаха", "laugh"},
                {"кот", "cat"}, {"кош", "cat"}, {"собак", "dog"},
                {"пёс", "dog"}, {"пес", "dog"}, {"щен", "dog"},
                {"перд", "fart"}, {"пук", "fart"}, {"бзд", "fart"},
                {"крик", "scream"}, {"ор", "scream"}, {"вопл", "scream"},
                {"плач", "cry"}, {"плак", "cry"}, {"рев", "cry"},
                {"поцел", "kiss"}, {"чмок", "kiss"}, {"храп", "snore"},
                {"чих", "sneeze"}, {"зево", "yawn"}, {"музык", "music"},
                {"барабан", "drum"}, {"бум", "boom"}, {"вау", "wow"},
                {"звон", "bell"}, {"двер", "door"}, {"выстрел", "gun"},
                {"взрыв", "explosion"}, {"дожд", "rain"}, {"гром", "thunder"},
                {"птиц", "bird"}, {"утк", "duck"}, {"лягуш", "frog"},
                {"лошад", "horse"}, {"конь", "horse"}, {"коров", "cow"},
                {"свин", "pig"}, {"коз", "goat"}, {"куриц", "chicken"},
                {"петух", "rooster"}, {"мыш", "mouse"}, {"робот", "robot"},
                {"лазер", "laser"}, {"монет", "coin"}, {"аплодис", "applause"},
                {"баян", "meme"}, {"мем", "meme"}, {"прикол", "funny"},
                {"злой", "angry"}, {"груст", "sad"}, {"танец", "dance"},
                {"танц", "dance"}, {"песн", "song"}, {"гитар", "guitar"},
                {"фанфар", "tada"}, {"ошибк", "wrong"}, {"стон", "moan"},
                {"кашел", "cough"}, {"свист", "whistle"}, {"хлоп", "clap"}
        };

        for (String token : tokens) {
            if (token.isEmpty()) continue;

            String mapped = token;
            for (String[] pair : stems) {
                if (token.startsWith(pair[0])) {
                    mapped = pair[1];
                    translated = true;
                    break;
                }
            }

            if (result.length() > 0) result.append(' ');
            result.append(mapped);
        }

        return translated ? result.toString().trim() : "";
    }

    private void addOnlineSoundRow(
            LinearLayout list,
            String name,
            String soundUrl,
            String giftKey,
            String giftName,
            TextView status,
            AlertDialog dialog) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(4), dp(4), dp(4), dp(4));

        TextView play = new TextView(this);
        play.setText("▶");
        play.setTextColor(0xFF087BFF);
        play.setTextSize(17);
        play.setTypeface(null, Typeface.BOLD);
        play.setPadding(dp(10), dp(7), dp(10), dp(7));
        play.setOnClickListener(v -> previewOnlineSound(soundUrl, name, status));
        row.addView(play);

        TextView title = new TextView(this);
        title.setText(name);
        title.setTextColor(0xFF172033);
        title.setTextSize(15);
        title.setPadding(dp(2), dp(7), dp(6), dp(7));
        title.setSingleLine(true);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        title.setOnClickListener(v -> previewOnlineSound(soundUrl, name, status));
        row.addView(title, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView download = new TextView(this);
        download.setText("⬇ Скачать");
        download.setTextColor(0xFF008C43);
        download.setTextSize(13);
        download.setTypeface(null, Typeface.BOLD);
        download.setPadding(dp(8), dp(7), dp(8), dp(7));
        download.setOnClickListener(v -> downloadTikfinitySound(
                soundUrl, name, giftKey, giftName, status, dialog));
        row.addView(download);

        list.addView(row);
    }

    private void previewOnlineSound(
            String soundUrl, String name, TextView status) {
        stopSfxPreview();

        if (status != null) {
            status.setText("⏳ Загружаю звук: " + name);
        }

        try {
            MediaPlayer player = new MediaPlayer();
            sfxPreview = player;

            player.setOnPreparedListener(mp -> {
                if (sfxPreview == mp) {
                    mp.start();
                    if (status != null) {
                        runOnUiThread(() ->
                                status.setText("▶ Играет: " + name));
                    }
                }
            });

            player.setOnCompletionListener(mp -> {
                releaseSfx(mp);
                if (status != null) {
                    runOnUiThread(() -> status.setText(
                            "Готово. Нажми ⬇ Скачать, чтобы назначить звук."));
                }
            });

            player.setOnErrorListener((mp, what, extra) -> {
                releaseSfx(mp);
                if (status != null) {
                    runOnUiThread(() -> status.setText(
                            "❌ Не удалось послушать: " + name));
                }
                return true;
            });

            player.setDataSource(soundUrl);
            player.prepareAsync();
        } catch (Exception e) {
            stopSfxPreview();
            if (status != null) {
                status.setText("❌ Не удалось послушать: " + name);
            }
        }
    }

    private ArrayList<String[]> parseMyInstants(String html) {
        ArrayList<String[]> out = new ArrayList<>();

        if (html == null) return out;

        String[] blocks = html.split("<div class=\"instant\"");

        for (int i = 1; i < blocks.length; i++) {
            String block = blocks[i];

            int p = block.indexOf("play('");
            if (p < 0) continue;

            int urlStart = p + 6;
            int urlEnd = block.indexOf('\'', urlStart);
            if (urlEnd <= urlStart) continue;

            String soundUrl = block.substring(urlStart, urlEnd);

            if (soundUrl.startsWith("/")) {
                soundUrl = "https://www.myinstants.com" + soundUrl;
            }

            if (!soundUrl.startsWith("http")) continue;

            String name = "Звук";
            int link = block.indexOf("instant-link");
            if (link >= 0) {
                int open = block.indexOf('>', link);
                int close = open >= 0 ? block.indexOf("</a>", open) : -1;
                if (open >= 0 && close > open) {
                    name = android.text.Html.fromHtml(
                            block.substring(open + 1, close))
                            .toString().trim();
                }
            }

            if (name.isEmpty()) name = "Звук";
            out.add(new String[]{name, soundUrl});
        }

        return out;
    }

    private void downloadTikfinitySound(
            String soundUrl,
            String name,
            String giftKey,
            String giftName,
            TextView status,
            AlertDialog dialog) {
        status.setText("⬇️ Скачиваю: " + name);

        new Thread(() -> {
            try {
                okhttp3.Request request = new okhttp3.Request.Builder()
                        .url(soundUrl)
                        .header("User-Agent", "Mozilla/5.0 (Linux; Android 13)")
                        .build();

                byte[] data;

                try (okhttp3.Response response =
                             httpClient.newCall(request).execute()) {
                    if (!response.isSuccessful() || response.body() == null) {
                        throw new IOException("HTTP " + response.code());
                    }
                    data = response.body().bytes();
                }

                if (data.length == 0) {
                    throw new IOException("Пустой файл");
                }

                File dir = new File(getFilesDir(), "tf_online");
                if (!dir.exists()) dir.mkdirs();

                String fileName = soundUrl.substring(
                        soundUrl.lastIndexOf('/') + 1)
                        .replaceAll("[^A-Za-z0-9._-]", "_");

                if (fileName.isEmpty()) fileName = "sound.mp3";
                if (!fileName.toLowerCase(Locale.ROOT).endsWith(".mp3")) {
                    fileName = fileName + ".mp3";
                }

                File file = new File(dir, fileName);

                try (FileOutputStream out = new FileOutputStream(file)) {
                    out.write(data);
                }

                String spec = Uri.fromFile(file).toString();

                JSONArray library = getLibrarySounds("memes");
                boolean alreadyInLibrary = false;

                for (int i = 0; i < library.length(); i++) {
                    JSONObject existing = library.optJSONObject(i);
                    if (existing != null
                            && spec.equals(existing.optString("uri", ""))) {
                        alreadyInLibrary = true;
                        break;
                    }
                }

                if (!alreadyInLibrary) {
                    JSONObject item = new JSONObject();
                    item.put("name", "TikFinity · " + name);
                    item.put("uri", spec);
                    library.put(item);
                }

                prefs.edit()
                        .putString(LIBRARY_MEMES, library.toString())
                        .putString("gift_sound_" + giftKey, spec)
                        .apply();

                soundNameCache.remove(spec);

                runOnUiThread(() -> {
                    message("🎵 Звук назначен: " + name);
                    previewSoundSpec(spec, giftKey);
                    if (dialog != null && dialog.isShowing()) {
                        dialog.dismiss();
                    }
                    showGiftCatalog();
                });
            } catch (Exception e) {
                runOnUiThread(() -> status.setText(
                        "❌ Не скачалось: " + e.getMessage()));
            }
        }).start();
    }

    private void showLibrarySoundSearch(String giftKey, String giftName) {
        final ArrayList<String> labels = new ArrayList<>();
        final ArrayList<String> specs = new ArrayList<>();

        String[] categories = {"memes", "funny", "melodies", "effects"};
        String[] categoryNames = {
                "😂 Мемы", "🤣 Фразы", "🎵 Мелодии", "💥 Эффекты"
        };

        for (int c = 0; c < categories.length; c++) {
            JSONArray sounds = getLibrarySounds(categories[c]);

            for (int i = 0; i < sounds.length(); i++) {
                JSONObject sound = sounds.optJSONObject(i);

                if (sound == null) continue;

                String uri = sound.optString("uri", "");

                if (uri.isEmpty()) continue;

                labels.add(categoryNames[c] + " · "
                        + sound.optString("name", "Звук"));
                specs.add(uri);
            }
        }

        if (labels.isEmpty()) {
            new AlertDialog.Builder(this)
                    .setTitle(MainActivity.this.getString(R.string.s_moi_zvuki))
                    .setMessage("Пока пусто.\nИмпортируй папку со звуками — "
                            + "файлы добавятся все сразу.")
                    .setPositiveButton(MainActivity.this.getString(R.string.s_import_papki),
                            (d, w) -> chooseSoundsFolder())
                    .setNegativeButton(MainActivity.this.getString(R.string.s_zakryt), null)
                    .show();
            return;
        }

        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(dp(12), dp(8), dp(12), dp(8));

        EditText search = new EditText(this);
        search.setHint(MainActivity.this.getString(R.string.s_poisk_smeh_utka_bas));
        search.setSingleLine(true);
        layout.addView(search);

        final ArrayList<String> filteredLabels = new ArrayList<>();
        final ArrayList<String> filteredSpecs = new ArrayList<>();

        filteredLabels.addAll(labels);
        filteredSpecs.addAll(specs);

        final ArrayAdapter<String> adapter = new ArrayAdapter<>(
                this,
                android.R.layout.simple_list_item_1,
                filteredLabels);

        ListView list = new ListView(this);
        list.setAdapter(adapter);
        layout.addView(list, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(380)));

        final AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("📚 Звук для «" + giftName + "»")
                .setView(layout)
                .setNegativeButton(MainActivity.this.getString(R.string.s_zakryt), null)
                .create();

        search.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(
                    CharSequence text, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(
                    CharSequence text, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable editable) {
                String query = editable.toString()
                        .trim()
                        .toLowerCase(Locale.ROOT);

                filteredLabels.clear();
                filteredSpecs.clear();

                for (int i = 0; i < labels.size(); i++) {
                    if (query.isEmpty()
                            || labels.get(i)
                                    .toLowerCase(Locale.ROOT)
                                    .contains(query)) {
                        filteredLabels.add(labels.get(i));
                        filteredSpecs.add(specs.get(i));
                    }
                }

                adapter.notifyDataSetChanged();
            }
        });

        list.setOnItemClickListener((parent, view, position, id) -> {
            if (position < 0 || position >= filteredSpecs.size()) {
                return;
            }

            String spec = filteredSpecs.get(position);

            prefs.edit()
                    .putString("gift_sound_" + giftKey, spec)
                    .apply();

            previewSoundSpec(spec, giftKey);
            dialog.dismiss();
            showGiftCatalog();
        });

        dialog.show();
    }

    private void addSoundHeader(LinearLayout list, String text) {
        TextView header = new TextView(this);
        header.setText(text);
        header.setTextColor(0xFFFF1493);
        header.setTextSize(13);
        header.setTypeface(null, android.graphics.Typeface.BOLD);
        header.setPadding(dp(6), dp(16), dp(6), dp(6));
        list.addView(header);
    }

    private void addSoundRow(
            LinearLayout list,
            String label,
            String spec,
            String current,
            String giftKey,
            AlertDialog dialog) {

        boolean selected = spec == null
                ? (current == null || current.trim().isEmpty())
                : spec.equals(current);

        TextView row = new TextView(this);
        row.setText((selected ? "✅ " : "▫️ ") + label);
        row.setTextColor(selected ? 0xFF7CFFB2 : Color.WHITE);
        row.setTextSize(16);
        row.setPadding(dp(10), dp(12), dp(10), dp(12));

        GradientDrawable background = new GradientDrawable();
        background.setColor(selected ? 0xFF10261C : 0x00000000);
        background.setCornerRadius(dp(10));
        row.setBackground(background);

        row.setOnClickListener(v -> {
            if (spec == null) {
                prefs.edit()
                        .remove("gift_sound_" + giftKey)
                        .apply();
            } else {
                prefs.edit()
                        .putString("gift_sound_" + giftKey, spec)
                        .apply();
            }

            previewSoundSpec(spec, giftKey);

            dialog.dismiss();
            showGiftCatalog();
        });

        list.addView(row);
    }

    private void previewSoundSpec(String spec, String giftKey) {
        stopSfxPreview();

        if ("none".equals(spec)) {
            return;
        }

        boolean standard = spec == null || spec.trim().isEmpty();

        try {
            if (standard || spec.startsWith("raw:")) {
                int resourceId;

                if (standard) {
                    // Стандартный звук — тот же встроенный, что сыграет
                    // в эфире для этого подарка (а не общий gift_default).
                    resourceId = GiftSound.builtInSoundResource(
                            giftKey == null ? "" : giftKey);
                } else {
                    resourceId = getResources().getIdentifier(
                            spec.substring(4), "raw", getPackageName());
                }

                if (resourceId == 0) {
                    return;
                }

                MediaPlayer player = MediaPlayer.create(this, resourceId);

                if (player == null) {
                    return;
                }

                sfxPreview = player;
                player.setOnCompletionListener(this::releaseSfx);
                player.start();
                return;
            }

            MediaPlayer player = new MediaPlayer();
            sfxPreview = player;

            player.setOnPreparedListener(mp -> {
                if (sfxPreview == mp) {
                    mp.start();
                }
            });

            player.setOnCompletionListener(this::releaseSfx);

            player.setOnErrorListener((mp, what, extra) -> {
                releaseSfx(mp);
                return true;
            });

            player.setDataSource(this, Uri.parse(spec));
            player.prepareAsync();

        } catch (Exception e) {
            message(MainActivity.this.getString(R.string.s_ne_udalos_vosproizvesti_zvuk));
        }
    }

    private void releaseSfx(MediaPlayer mp) {
        if (sfxPreview == mp) {
            sfxPreview = null;
        }

        try {
            mp.release();
        } catch (Exception ignored) {}
    }

    private void stopSfxPreview() {
        if (sfxPreview == null) {
            return;
        }

        MediaPlayer player = sfxPreview;
        sfxPreview = null;

        try {
            player.stop();
        } catch (Exception ignored) {}

        try {
            player.release();
        } catch (Exception ignored) {}
    }

    private void showFontSettings() {
        String[] labels = {
                "Roboto", "Roboto Light", "Roboto Black",
                "Roboto Condensed", "Roboto Italic",
                "Roboto Bold Italic", "Serif", "Serif Italic",
                "Monospace", "Casual", "Cursive", "Small Caps"
        };

        String[] families = {
                "sans-serif", "sans-serif-light", "sans-serif-black",
                "sans-serif-condensed", "sans-serif", "sans-serif",
                "serif", "serif", "monospace", "casual", "cursive",
                "sans-serif-smallcaps"
        };

        int[] styles = {
                android.graphics.Typeface.BOLD,
                android.graphics.Typeface.NORMAL,
                android.graphics.Typeface.NORMAL,
                android.graphics.Typeface.BOLD,
                android.graphics.Typeface.ITALIC,
                android.graphics.Typeface.BOLD_ITALIC,
                android.graphics.Typeface.BOLD,
                android.graphics.Typeface.ITALIC,
                android.graphics.Typeface.BOLD,
                android.graphics.Typeface.NORMAL,
                android.graphics.Typeface.NORMAL,
                android.graphics.Typeface.BOLD
        };

        String current = prefs.getString(
                "overlay_font", "sans-serif|1");

        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(dp(12), dp(8), dp(12), dp(8));

        ScrollView scroll = new ScrollView(this);
        scroll.addView(layout);

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(MainActivity.this.getString(R.string.s_shrift_v_overlee))
                .setView(scroll)
                .setPositiveButton(MainActivity.this.getString(R.string.s_primer), (d, w) ->
                        previewOverlayText())
                .setNegativeButton(MainActivity.this.getString(R.string.s_zakryt), null)
                .create();

        for (int i = 0; i < labels.length; i++) {
            final String spec = families[i] + "|" + styles[i];
            final String label = labels[i];

            boolean selected = spec.equals(current);

            TextView row = new TextView(this);
            row.setText((selected ? "✅ " : "") + label
                    + "\nСъешь ещё этих мягких булок 123");
            row.setTextSize(16);
            row.setTextColor(selected ? 0xFF7CFFB2 : Color.WHITE);
            row.setTypeface(android.graphics.Typeface.create(
                    families[i], styles[i]));
            row.setPadding(dp(10), dp(12), dp(10), dp(12));

            GradientDrawable background = new GradientDrawable();
            background.setColor(selected ? 0xFF10261C : 0x00000000);
            background.setCornerRadius(dp(10));
            row.setBackground(background);

            row.setOnClickListener(v -> {
                prefs.edit()
                        .putString("overlay_font", spec)
                        .apply();

                dialog.dismiss();
                showFontSettings();
                message("Шрифт: " + label);
            });

            layout.addView(row);
        }

        dialog.show();
    }

    private void chooseOverlayTextSize() {
        String[] names = {
                "Мелкий (18)", "Обычный (22)",
                "Крупный (28)", "Огромный (34)"
        };

        int[] sizes = {18, 22, 28, 34};
        int current = prefs.getInt("overlay_text_size", 22);

        int checked = 1;

        for (int i = 0; i < sizes.length; i++) {
            if (sizes[i] == current) {
                checked = i;
            }
        }

        new AlertDialog.Builder(this)
                .setTitle(MainActivity.this.getString(R.string.s_razmer_teksta_v_overlee))
                .setSingleChoiceItems(names, checked, (d, which) -> {
                    prefs.edit()
                            .putInt("overlay_text_size", sizes[which])
                            .apply();

                    d.dismiss();
                    message("Размер текста: " + sizes[which]);
                })
                .setNegativeButton(MainActivity.this.getString(R.string.s_otmena), null)
                .show();
    }

    private void previewOverlayText() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M
                && !Settings.canDrawOverlays(this)) {
            message(MainActivity.this.getString(R.string.s_razreshi_pokaz_poverh_drugih_prilozheniy));
            startActivity(new Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName())));
            return;
        }

        Intent intent = new Intent(this, OverlayService.class);
        intent.setAction(OverlayService.ACTION_PREVIEW_TEXT);
        intent.putExtra("text",
                "🎁 @зритель подарил Розу × 3\n🪙 100 монет");

        try {
            startService(intent);
        } catch (Exception e) {
            message(MainActivity.this.getString(R.string.s_servis_ne_zapuschen));
        }
    }

    private void chooseSound() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("audio/*");
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        intent.addFlags(Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);

        try {
            startActivityForResult(intent, PICK_SOUND);
        } catch (Exception e) {
            message(MainActivity.this.getString(R.string.s_ne_udalos_otkryt_vybor_zvuka));
        }
    }

    @Override
    protected void onActivityResult(
            int requestCode, int resultCode, Intent data) {

        super.onActivityResult(requestCode, resultCode, data);
        
        // Импорт выбранной папки
if (requestCode == PICK_MEDIA_FOLDER) {
    if (resultCode != RESULT_OK || data == null
            || data.getData() == null) {
        return;
    }

    final Uri folderUri = data.getData();

    try {
        getContentResolver().takePersistableUriPermission(
                folderUri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
        );
    } catch (Exception e) {
        message(MainActivity.this.getString(R.string.s_ne_udalos_otkryt_papku));
        return;
    }

    // Копирование папки — долгая операция, в UI-потоке она вешала
    // приложение на несколько секунд (ANR).
    message(MainActivity.this.getString(R.string.s_import_nachat_eto_mozhet_zanyat_vremya));
    executor.execute(() -> {
        int imported = importMediaFolder(folderUri);

        runOnUiThread(() ->
                message("Импортировано файлов: " + imported));
    });

    return;
}

// Импорт папки с иконками подарков
if (requestCode == PICK_GIFT_ICONS_FOLDER) {
    if (resultCode != RESULT_OK || data == null
            || data.getData() == null) {
        return;
    }

    final Uri folderUri = data.getData();

    try {
        getContentResolver().takePersistableUriPermission(
                folderUri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
        );
    } catch (Exception e) {
        message(MainActivity.this.getString(R.string.s_ne_udalos_otkryt_papku));
        return;
    }

    message(MainActivity.this.getString(R.string.s_import_ikonok_nachat));

    executor.execute(() -> {
        int added = importGiftIconsFolder(folderUri);

        runOnUiThread(() -> {
            message(added == 0
                    ? "Картинки не найдены. Нужны PNG, JPG или WEBP, "
                            + "названные как подарок: «Роза.png»."
                    : "Иконок добавлено: " + added
                            + ". Открой «🎁 Все подарки».");

            showGiftCatalog();
        });
    });

    return;
}

// Импорт папки со звуками в библиотеку
if (requestCode == PICK_SOUNDS_FOLDER) {
    if (resultCode != RESULT_OK || data == null
            || data.getData() == null) {
        return;
    }

    final Uri folderUri = data.getData();

    try {
        getContentResolver().takePersistableUriPermission(
                folderUri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
        );
    } catch (Exception e) {
        message(MainActivity.this.getString(R.string.s_ne_udalos_otkryt_papku));
        return;
    }

    message(MainActivity.this.getString(R.string.s_import_zvukov_nachat));
    executor.execute(() -> {
        autoAssignedCount = 0;
        int imported = importSoundsFolder(folderUri);
        final int assigned = autoAssignedCount;

        runOnUiThread(() -> message(imported + assigned == 0
                ? "Аудиофайлы не найдены"
                : "Звуков добавлено: " + imported
                        + ", к подаркам: " + assigned));
    });

    return;
}

// Импорт отдельных файлов
if (requestCode == PICK_MEDIA_FILES) {
    if (resultCode != RESULT_OK || data == null) {
        return;
    }

    final ArrayList<Uri> uris = new ArrayList<>();

    if (data.getClipData() != null) {
        android.content.ClipData clips = data.getClipData();

        for (int i = 0; i < clips.getItemCount(); i++) {
            uris.add(clips.getItemAt(i).getUri());
        }

    } else if (data.getData() != null) {
        uris.add(data.getData());
    }

    if (uris.isEmpty()) {
        return;
    }

    executor.execute(() -> {
        int imported = 0;

        for (Uri fileUri : uris) {
            if (importMediaFile(fileUri)) {
                imported++;
            }
        }

        final int total = imported;
        runOnUiThread(() ->
                message("Импортировано файлов: " + total));
    });

    return;
}

        if (requestCode >= PICK_ANIMATION_FOLLOWER
        && requestCode <= PICK_ANIMATION_GIFT) {

    if (resultCode != RESULT_OK
            || data == null
            || data.getData() == null) {
        return;
    }

    Uri uri = data.getData();

    try {
        getContentResolver().takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
        );
    } catch (Exception ignored) {}

    String key;

    if (requestCode == PICK_ANIMATION_FOLLOWER) {
        key = "animation_follower_uri";
    } else if (requestCode == PICK_ANIMATION_DONATION) {
        key = "animation_donation_uri";
    } else {
        if (selectedGiftKey == null) {
            message(MainActivity.this.getString(R.string.s_snachala_vyberi_podarok));
            return;
        }

        key = "animation_gift_" + selectedGiftKey;
    }

    prefs.edit()
            .putString(key, uri.toString())
            .apply();

    message(MainActivity.this.getString(R.string.s_animaciya_sohranena));

    return;
}
// Обработка выбора zip-бэкапа
if (requestCode == PICK_BACKUP) {
    if (resultCode != RESULT_OK || data == null
            || data.getData() == null) {
        return;
    }

    restoreBackup(data.getData());

    return;
}
// Обработка звуков библиотеки
if (requestCode >= 504 && requestCode <= 507) {

    if (resultCode == RESULT_OK
            && data != null
            && data.getData() != null) {

        Uri uri = data.getData();

        String category;

        switch (requestCode) {
            case 504:
                category = "memes";
                break;
            case 505:
                category = "funny";
                break;
            case 506:
                category = "melodies";
                break;
            default:
                category = "effects";
                break;
        }

        try {
            getContentResolver().takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
            );
        } catch (Exception ignored) {}

        // Получаем настоящее имя файла
        String fileName = uri.getLastPathSegment();

        try {
            android.database.Cursor cursor =
                    getContentResolver().query(
                            uri,
                            null,
                            null,
                            null,
                            null
                    );

            if (cursor != null) {
                if (cursor.moveToFirst()) {
                    int nameIndex = cursor.getColumnIndex(
                            android.provider.OpenableColumns.DISPLAY_NAME
                    );

                    if (nameIndex >= 0) {
                        fileName = cursor.getString(nameIndex);
                    }
                }

                cursor.close();
            }
        } catch (Exception ignored) {}

        if (fileName == null || fileName.trim().isEmpty()) {
            fileName = "Аудиозапись";
        }

        // Добавляем файл, не удаляя предыдущие
        JSONArray sounds = getLibrarySounds(category);

        JSONObject newSound = new JSONObject();

        try {
            newSound.put("name", fileName);
            newSound.put("uri", uri.toString());

            sounds.put(newSound);

            prefs.edit()
                    .putString(
                            getLibraryKey(category),
                            sounds.toString()
                    )
                    .apply();

            message("Добавлено: " + fileName);

        } catch (Exception e) {
            message(MainActivity.this.getString(R.string.s_ne_udalos_sohranit_zapis));
        }

        showLibraryCategory(category);
    }

    return;
}
        if (requestCode == PICK_FOLLOW_SOUND) {
            if (resultCode == RESULT_OK
                    && data != null
                    && data.getData() != null) {

                Uri uri = data.getData();

                try {
                    getContentResolver().takePersistableUriPermission(
                            uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
                } catch (Exception ignored) {}

                prefs.edit()
                        .putString("follow_sound_uri", uri.toString())
                        .apply();

                message(MainActivity.this.getString(R.string.s_zvuk_podpiski_sohranen));
            }
            return;
        }

        
if (requestCode == PICK_DONATION_SOUND) {
    if (resultCode == RESULT_OK
            && data != null
            && data.getData() != null) {

        Uri uri = data.getData();

        try {
            getContentResolver().takePersistableUriPermission(
                    uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (Exception ignored) {}

        prefs.edit()
                .putString("donationalerts_sound_uri", uri.toString())
                .apply();

        message(MainActivity.this.getString(R.string.s_zvuk_donata_donationalerts_sohranen));
    }
    return;
}
        if (requestCode != PICK_SOUND
                || resultCode != RESULT_OK
                || data == null
                || data.getData() == null) {
            return;
        }

        if (selectedGiftKey == null) {
            message(MainActivity.this.getString(R.string.s_snachala_vyberi_podarok));
            return;
        }

        Uri uri = data.getData();

        try {
            getContentResolver().takePersistableUriPermission(
                    uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (Exception ignored) {}

        prefs.edit()
                .putString("gift_sound_" + selectedGiftKey,
                        uri.toString())
                .apply();

        message("Звук назначен: " + selectedGiftName);
        soundNameCache.remove(uri.toString());
        previewSoundSpec(uri.toString(), selectedGiftKey);
        showGiftCatalog();
    }

    private void previewSavedSound() {
        if (selectedGiftKey == null) {
            message(MainActivity.this.getString(R.string.s_snachala_vyberi_podarok));
            return;
        }

        String saved = prefs.getString(
                "gift_sound_" + selectedGiftKey, null);

        if (saved == null) {
            message(MainActivity.this.getString(R.string.s_snachala_vyberi_zvukovoy_fayl));
            return;
        }

        stopPreview();

        try {
            previewPlayer = new MediaPlayer();
            previewPlayer.setDataSource(this, Uri.parse(saved));

            previewPlayer.setOnPreparedListener(player ->
                    player.start());

            previewPlayer.setOnCompletionListener(player ->
                    stopPreview());

            previewPlayer.setOnErrorListener((player, what, extra) -> {
                stopPreview();
                message(MainActivity.this.getString(R.string.s_ne_udalos_vosproizvesti_fayl));
                return true;
            });

            previewPlayer.prepareAsync();
        } catch (Exception e) {
            stopPreview();
            message(MainActivity.this.getString(R.string.s_oshibka_vosproizvedeniya));
        }
    }

    private void stopPreview() {
    if (previewPlayer != null) {
        try {
            previewPlayer.setOnPreparedListener(null);
            previewPlayer.setOnCompletionListener(null);
            previewPlayer.setOnErrorListener(null);

            if (previewPlayer.isPlaying()) {
                previewPlayer.stop();
            }

            previewPlayer.release();

        } catch (Exception ignored) {}

        previewPlayer = null;
    }

    playingLibrarySound = -1;
}

    
    private void showBadWordFilterDialog() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(dp(16), dp(8), dp(16), dp(8));

        CheckBox enabled = new CheckBox(this);
        enabled.setText("Включить фильтр плохих слов");
        enabled.setTextColor(Color.WHITE);
        enabled.setTextSize(16);
        enabled.setChecked(prefs.getBoolean(
                "chat_filter_enabled", false));
        layout.addView(enabled);

        TextView hint = new TextView(this);
        hint.setText("Слова через запятую или с новой строки. "
                + "Найденные в комментарии заменяются на *** "
                + "и не озвучиваются целиком.");
        hint.setTextColor(0xFFBEC8F0);
        hint.setTextSize(13);
        hint.setPadding(0, dp(6), 0, dp(8));
        layout.addView(hint);

        EditText words = new EditText(this);
        words.setText(prefs.getString(
                "chat_filter_words",
                OverlayService.DEFAULT_FILTER_WORDS));
        words.setHint("слово1, слово2");
        words.setTextSize(14);
        words.setMinLines(4);
        words.setGravity(Gravity.TOP | Gravity.START);
        layout.addView(words);

        new AlertDialog.Builder(this)
                .setTitle("🚫 Фильтр плохих слов")
                .setView(layout)
                .setPositiveButton("Сохранить", (dialog, which) -> {
                    boolean on = enabled.isChecked();

                    prefs.edit()
                            .putBoolean("chat_filter_enabled", on)
                            .putString("chat_filter_words",
                                    words.getText().toString().trim())
                            .apply();

                    message(on
                            ? "Фильтр слов включён"
                            : "Фильтр слов выключен");
                })
                .setNegativeButton("Отмена", null)
                .show();
    }

    private void showTeamVoiceDialog() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(dp(16), dp(8), dp(16), dp(8));

        CheckBox onlyTeam = new CheckBox(this);
        onlyTeam.setText("Озвучивать только команду и модераторов");
        onlyTeam.setTextColor(Color.WHITE);
        onlyTeam.setTextSize(16);
        onlyTeam.setChecked(prefs.getBoolean(
                "chat_voice_team_only", false));
        layout.addView(onlyTeam);

        TextView hint = new TextView(this);
        hint.setText("Модераторы, подписчики, друзья и топ-донатеры "
                + "определяются сервером автоматически. Остальных "
                + "добавь в список: по одному нику через запятую.\n\n"
                + "Когда режим выключен — озвучиваются все комментарии.");
        hint.setTextColor(0xFFBEC8F0);
        hint.setTextSize(13);
        hint.setPadding(0, dp(6), 0, dp(8));
        layout.addView(hint);

        EditText members = new EditText(this);
        members.setText(prefs.getString("chat_team_list", ""));
        members.setHint("@ник1, @ник2");
        members.setTextSize(14);
        members.setMinLines(3);
        members.setGravity(Gravity.TOP | Gravity.START);
        layout.addView(members);

        new AlertDialog.Builder(this)
                .setTitle("👥 Озвучка команды")
                .setView(layout)
                .setPositiveButton("Сохранить", (dialog, which) -> {
                    boolean on = onlyTeam.isChecked();

                    prefs.edit()
                            .putBoolean("chat_voice_team_only", on)
                            .putString("chat_team_list",
                                    members.getText().toString().trim())
                            .apply();

                    message(on
                            ? "Озвучиваются только команда и модераторы"
                            : "Озвучиваются все комментарии");
                })
                .setNegativeButton("Отмена", null)
                .show();
    }

    private void showVoiceSettings() {
        final float savedPitch = prefs.getFloat("voice_pitch", 1.0f);
        final float savedRate = prefs.getFloat("voice_rate", 0.95f);
        final int savedVolume = prefs.getInt("voice_volume", 100);

        final float[] pitch = {savedPitch};
        final float[] rate = {savedRate};
        final int[] volume = {savedVolume};

        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(dp(16), dp(8), dp(16), dp(8));

        ScrollView scroll = new ScrollView(this);
        scroll.addView(layout);

        TextView voiceRow = new TextView(this);
        voiceRow.setText("🗣 Голос: " + currentVoiceLabel());
        voiceRow.setTextColor(Color.WHITE);
        voiceRow.setTextSize(17);
        voiceRow.setPadding(dp(10), dp(14), dp(10), dp(14));

        GradientDrawable voiceBackground = new GradientDrawable();
        voiceBackground.setColor(0xFF141B33);
        voiceBackground.setCornerRadius(dp(12));
        voiceRow.setBackground(voiceBackground);

        voiceRow.setOnClickListener(v -> displayVoiceSettings());

        layout.addView(voiceRow);

        TextView pitchLabel = new TextView(this);
        pitchLabel.setText("🎚 Тон: " + Math.round(pitch[0] * 100) + "%");
        pitchLabel.setTextColor(Color.WHITE);
        pitchLabel.setTextSize(16);
        pitchLabel.setPadding(0, dp(14), 0, 0);
        layout.addView(pitchLabel);

        android.widget.SeekBar pitchBar = new android.widget.SeekBar(this);
        pitchBar.setMax(60);
        pitchBar.setProgress(Math.round((pitch[0] - 0.7f) * 100));
        layout.addView(pitchBar);

        pitchBar.setOnSeekBarChangeListener(
                new android.widget.SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(
                    android.widget.SeekBar bar, int progress, boolean fromUser) {
                pitch[0] = 0.7f + progress / 100f;
                pitchLabel.setText(
                        "🎚 Тон: " + Math.round(pitch[0] * 100) + "%");
            }

            @Override
            public void onStartTrackingTouch(android.widget.SeekBar bar) {
            }

            @Override
            public void onStopTrackingTouch(android.widget.SeekBar bar) {
            }
        });

        TextView rateLabel = new TextView(this);
        rateLabel.setText("⚡ Скорость: " + Math.round(rate[0] * 100) + "%");
        rateLabel.setTextColor(Color.WHITE);
        rateLabel.setTextSize(16);
        rateLabel.setPadding(0, dp(10), 0, 0);
        layout.addView(rateLabel);

        android.widget.SeekBar rateBar = new android.widget.SeekBar(this);
        rateBar.setMax(60);
        rateBar.setProgress(Math.round((rate[0] - 0.7f) * 100));
        layout.addView(rateBar);

        rateBar.setOnSeekBarChangeListener(
                new android.widget.SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(
                    android.widget.SeekBar bar, int progress, boolean fromUser) {
                rate[0] = 0.7f + progress / 100f;
                rateLabel.setText(
                        "⚡ Скорость: " + Math.round(rate[0] * 100) + "%");
            }

            @Override
            public void onStartTrackingTouch(android.widget.SeekBar bar) {
            }

            @Override
            public void onStopTrackingTouch(android.widget.SeekBar bar) {
            }
        });

        TextView volumeLabel = new TextView(this);
        volumeLabel.setText("🔊 Громкость: " + volume[0] + "%");
        volumeLabel.setTextColor(Color.WHITE);
        volumeLabel.setTextSize(16);
        volumeLabel.setPadding(0, dp(10), 0, 0);
        layout.addView(volumeLabel);

        android.widget.SeekBar volumeBar = new android.widget.SeekBar(this);
        volumeBar.setMax(100);
        volumeBar.setProgress(volume[0]);
        layout.addView(volumeBar);

        volumeBar.setOnSeekBarChangeListener(
                new android.widget.SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(
                    android.widget.SeekBar bar, int progress, boolean fromUser) {
                volume[0] = progress;
                volumeLabel.setText("🔊 Громкость: " + progress + "%");
            }

            @Override
            public void onStartTrackingTouch(android.widget.SeekBar bar) {
            }

            @Override
            public void onStopTrackingTouch(android.widget.SeekBar bar) {
            }
        });

        android.widget.CheckBox chatBox = new android.widget.CheckBox(this);
        chatBox.setText(MainActivity.this.getString(R.string.s_ozvuchivat_chat));
        chatBox.setTextColor(Color.WHITE);
        chatBox.setTextSize(16);
        chatBox.setChecked(prefs.getBoolean("chat_speech_enabled", true));
        layout.addView(chatBox);

        android.widget.CheckBox nickBox = new android.widget.CheckBox(this);
        nickBox.setText(MainActivity.this.getString(R.string.s_nazyvat_nik_avtora));
        nickBox.setTextColor(Color.WHITE);
        nickBox.setTextSize(16);
        nickBox.setChecked(prefs.getBoolean("chat_speech_nick", true));
        layout.addView(nickBox);

        android.widget.CheckBox giftSpeechBox = new android.widget.CheckBox(this);
        giftSpeechBox.setText("🎁 Озвучивать подарки голосом (выкл = только звук)");
        giftSpeechBox.setTextColor(Color.WHITE);
        giftSpeechBox.setTextSize(16);
        giftSpeechBox.setChecked(prefs.getBoolean("gift_speech_enabled", true));
        layout.addView(giftSpeechBox);

        android.widget.CheckBox giftNickBox = new android.widget.CheckBox(this);
        giftNickBox.setText("🎁 Называть ник отправителя подарка");
        giftNickBox.setTextColor(Color.WHITE);
        giftNickBox.setTextSize(16);
        giftNickBox.setChecked(prefs.getBoolean("gift_speech_nick", true));
        layout.addView(giftNickBox);

        Button personas = new Button(this);
        personas.setText(MainActivity.this.getString(R.string.s_obrazy_golosa));
        personas.setOnClickListener(v -> {
            final String[] names = {
                    "🎤 Блогер — энергичный",
                    "😎 Стример — спокойный",
                    "🎬 Актёр — низкий",
                    "📺 Диктор — ровный",
                    "🤪 Мем — высокий",
                    "👶 Мультяшный",
                    "👹 Демон",
                    "🤖 Робот",
                    "🐿️ Быстрый",
                    "🐢 Медленный",
                    "😂 Весёлый",
                    "😴 Спокойный",
                    "👧 Девочка",
                    "👦 Мальчик",
                    "🗣 Ведущий"
            };

            final float[] personaPitch = {
                    1.05f, 0.98f, 0.85f, 0.95f, 1.25f,
                    1.35f, 0.70f, 0.85f, 1.10f, 0.95f,
                    1.15f, 0.90f, 1.30f, 1.15f, 1.00f
            };

            final float[] personaRate = {
                    1.08f, 1.00f, 0.92f, 0.92f, 1.15f,
                    1.10f, 0.85f, 0.85f, 1.25f, 0.80f,
                    1.10f, 0.85f, 1.05f, 1.05f, 1.00f
            };

            new AlertDialog.Builder(this)
                    .setTitle(MainActivity.this.getString(R.string.s_obrazy_golosa))
                    .setItems(names, (d, which) -> {
                        pitch[0] = personaPitch[which];
                        rate[0] = personaRate[which];

                        pitchBar.setProgress(
                                Math.round((pitch[0] - 0.7f) * 100));
                        rateBar.setProgress(
                                Math.round((rate[0] - 0.7f) * 100));

                        previewVoiceWith(
                                pitch[0], rate[0], volume[0],
                                prefs.getString("selected_voice_name", ""));

                        message("Образ: " + names[which]);
                    })
                    .setNegativeButton(MainActivity.this.getString(R.string.s_zakryt), null)
                    .show();
        });
        layout.addView(personas);

        Button test = new Button(this);
        test.setText(MainActivity.this.getString(R.string.s_proverit_golos));
        test.setOnClickListener(v -> previewVoiceWith(
                pitch[0], rate[0], volume[0],
                prefs.getString("selected_voice_name", "")));
        layout.addView(test);

        Button natural = new Button(this);
        natural.setText(MainActivity.this.getString(R.string.s_estestvennyy_golos));
        natural.setOnClickListener(v -> {
            pitch[0] = 1.0f;
            rate[0] = 0.95f;
            volume[0] = 100;

            pitchBar.setProgress(30);
            rateBar.setProgress(25);
            volumeBar.setProgress(100);

            prefs.edit()
                    .putFloat("voice_pitch", 1.0f)
                    .putFloat("voice_rate", 0.95f)
                    .putInt("voice_volume", 100)
                    .apply();

            previewVoiceWith(1.0f, 0.95f, 100,
                    prefs.getString("selected_voice_name", ""));

            message(MainActivity.this.getString(R.string.s_vernul_estestvennye_ton_i_skorost));
        });
        layout.addView(natural);

        new AlertDialog.Builder(this)
                .setTitle(MainActivity.this.getString(R.string.s_ozvuchka_chata))
                .setView(scroll)
                .setPositiveButton(MainActivity.this.getString(R.string.s_sohranit), (dialog, which) -> {
                    prefs.edit()
                            .putFloat("voice_pitch", pitch[0])
                            .putFloat("voice_rate", rate[0])
                            .putInt("voice_volume", volume[0])
                            .putBoolean("chat_speech_enabled", chatBox.isChecked())
                            .putBoolean("chat_speech_nick", nickBox.isChecked())
                            .putBoolean("gift_speech_enabled", giftSpeechBox.isChecked())
                            .putBoolean("gift_speech_nick", giftNickBox.isChecked())
                            .apply();

                    Intent intent = new Intent(
                            this, OverlayService.class);
                    intent.setAction(chatBox.isChecked()
                            ? OverlayService.ACTION_START_CHAT_SPEECH
                            : OverlayService.ACTION_STOP_CHAT_SPEECH);

                    try {
                        startService(intent);
                    } catch (Exception ignored) {
                    }

                    message(MainActivity.this.getString(R.string.s_nastroyki_ozvuchki_sohraneny));
                })
                .setNegativeButton(MainActivity.this.getString(R.string.s_otmena), null)
                .show();
    }

    private String currentVoiceLabel() {
        String saved = prefs.getString("selected_voice_name", "");

        if (saved.isEmpty()) {
            return "авто (лучший)";
        }

        return saved.replace("-network", " · сеть")
                .replace("ru-ru-", "")
                .replace("ru-RU-", "");
    }

    private void previewVoiceWith(
            float pitch, float rate, int volume, String voiceName) {

        if (voicePreview == null || !voicePreviewReady) {
            message(MainActivity.this.getString(R.string.s_ozvuchka_esche_ne_gotova_poprobuy_pozzhe));
            return;
        }

        applyPreviewVoice(voiceName);

        voicePreview.setPitch(pitch);
        voicePreview.setSpeechRate(rate);

        Bundle params = new Bundle();
        params.putFloat(
                TextToSpeech.Engine.KEY_PARAM_VOLUME,
                volume / 100f);

        voicePreview.speak(
                "Привет! Так будет звучать озвучка чата в эфире.",
                TextToSpeech.QUEUE_FLUSH,
                params,
                "voice_preview");
    }

    private void displayVoiceSettings() {
        if (!voicePreviewReady || voicePreview == null) {
            message("Русская озвучка ещё не готова. "
                    + "Проверь синтез речи Android.");
            return;
        }

        ArrayList<String> labels = new ArrayList<>();
        ArrayList<String> names = new ArrayList<>();

        labels.add("🤖 Авто — лучший голос");
        names.add("");

        try {
            List<Voice> voices = new ArrayList<>();

            for (Voice voice : voicePreview.getVoices()) {
                Locale locale = voice.getLocale();

                if (locale != null
                        && "ru".equalsIgnoreCase(locale.getLanguage())) {
                    voices.add(voice);
                }
            }

            Collections.sort(voices, (left, right) -> {
                if (left.getQuality() != right.getQuality()) {
                    return right.getQuality() - left.getQuality();
                }

                if (left.isNetworkConnectionRequired()
                        != right.isNetworkConnectionRequired()) {
                    return left.isNetworkConnectionRequired() ? -1 : 1;
                }

                return left.getName().compareTo(right.getName());
            });

            for (Voice voice : voices) {
                String name = voice.getName()
                        .replace("ru-ru-", "")
                        .replace("ru-RU-", "");

                String mark = voice.isNetworkConnectionRequired()
                        ? " · сеть"
                        : "";

                labels.add("🎙 " + name + mark);
                names.add(voice.getName());
            }
        } catch (Exception ignored) {
        }

        if (labels.size() == 1) {
            message("Установи русский голос: "
                    + "Настройки Android → Язык и ввод → "
                    + "Синтез речи");
            return;
        }

        String selected = prefs.getString("selected_voice_name", "");
        int checked = names.indexOf(selected);

        if (checked < 0) checked = 0;

        final int[] choice = {checked};

        new AlertDialog.Builder(this)
                .setTitle("🗣 Голоса (" + (labels.size() - 1) + ")")
                .setSingleChoiceItems(
                        labels.toArray(new String[0]),
                        checked,
                        (dialog, which) -> {
                            choice[0] = which;
                            applyPreviewVoice(names.get(which));
                            testVoice(names.get(which));
                        })
                .setPositiveButton(MainActivity.this.getString(R.string.s_sohranit), (dialog, which) -> {
                    String name = names.get(choice[0]);

                    prefs.edit()
                            .putString("selected_voice_name", name)
                            .apply();

                    applyPreviewVoice(name);
                    showVoiceSettings();
                    message(MainActivity.this.getString(R.string.s_golos_sohranen));
                })
                .setNegativeButton(MainActivity.this.getString(R.string.s_otmena), null)
                .show();
    }

    private void applyPreviewVoice(String voiceName) {
        if (voicePreview == null || !voicePreviewReady) return;

        try {
            if (voiceName == null || voiceName.isEmpty()) {
                voicePreview.setLanguage(new Locale("ru", "RU"));
                return;
            }

            for (Voice voice : voicePreview.getVoices()) {
                if (voice.getName().equals(voiceName)) {
                    voicePreview.setVoice(voice);
                    return;
                }
            }
        } catch (Exception ignored) {}
    }

    private void testVoice(String voiceName) {
        if (voicePreview == null || !voicePreviewReady) {
            message(MainActivity.this.getString(R.string.s_ozvuchka_esche_ne_gotova));
            return;
        }

        applyPreviewVoice(voiceName);

        voicePreview.speak(
                "Привет! Это проверка голоса LiveGiftStudio.",
                TextToSpeech.QUEUE_FLUSH,
                null,
                "lgs_voice_test");
    }

    // Люди копируют токен по-разному: целиком ссылку, с #, с &token_type.
    // Приводим всё к чистому токену.
    private String sanitizeDaToken(String raw) {
        if (raw == null) return "";

        String token = raw.trim();

        int hash = token.indexOf('#');
        if (hash >= 0) {
            token = token.substring(hash + 1);
        }

        int marker = token.indexOf("access_token=");
        if (marker >= 0) {
            token = token.substring(marker + "access_token=".length());
        }

        if (token.startsWith("Bearer ")) {
            token = token.substring(7);
        }

        int amp = token.indexOf('&');
        if (amp >= 0) {
            token = token.substring(0, amp);
        }

        return token.replace("\"", "")
                .replace("'", "")
                .replace(" ", "")
                .trim();
    }

    private String buildStreamReport() {
        StringBuilder out = new StringBuilder();
        out.append("📊 ОТЧЁТ ОБ ЭФИРЕ\n");
        out.append(new SimpleDateFormat(
                "dd.MM.yyyy HH:mm", Locale.getDefault()).format(new Date()))
                .append("\n\n");

        List<EventLog.Entry> events = EventLog.snapshot();

        long first = 0;
        long last = 0;
        int gifts = 0;
        int donations = 0;
        int follows = 0;
        int chats = 0;
        int likes = 0;

        Map<Long, Integer> perMinute = new HashMap<>();

        for (EventLog.Entry row : events) {
            if (first == 0 || row.at < first) first = row.at;
            if (row.at > last) last = row.at;

            String type = row.type.toLowerCase(Locale.ROOT);

            if (type.contains("gift")) gifts++;
            if (type.contains("donation")) donations++;
            if (type.contains("follow")) follows++;
            if (type.contains("chat")) chats++;
            if (type.contains("like")) likes++;

            long minute = row.at / 60000L;
            Integer count = perMinute.get(minute);
            perMinute.put(minute, count == null ? 1 : count + 1);
        }

        if (first > 0 && last >= first) {
            long minutes = Math.max(1, (last - first) / 60000L);
            out.append("Длительность по событиям: ")
                    .append(minutes).append(" мин\n");
        }

        int peak = 0;

        for (Integer count : perMinute.values()) {
            if (count != null && count > peak) peak = count;
        }

        out.append("Пик активности: ")
                .append(peak).append(" событий/мин\n")
                .append("Подарков: ").append(gifts).append('\n')
                .append("Подписок: ").append(follows).append('\n')
                .append("Сообщений чата: ").append(chats).append('\n')
                .append("Лайков: ").append(likes).append('\n')
                .append("Донат-событий (включая дубли): ")
                .append(donations).append('\n');

        double total = 0;
        int uniqueDonors = 0;
        Map<String, Double> byDonor = new HashMap<>();

        try {
            String raw = prefs.getString("donor_log", "[]");
            org.json.JSONArray log = new org.json.JSONArray(raw);

            for (int i = 0; i < log.length(); i++) {
                org.json.JSONObject item = log.optJSONObject(i);

                if (item == null) continue;

                String donor = item.optString("donor", "Без ника");
                double rub = item.optDouble("rub", 0);

                total += rub;

                Double old = byDonor.get(donor);
                byDonor.put(donor, (old == null ? 0 : old) + rub);
            }

            uniqueDonors = byDonor.size();
        } catch (Exception ignored) {
        }

        out.append("\n💰 Сумма донатов: ")
                .append(Math.round(total)).append(" ₽\n")
                .append("Уникальных донатеров: ")
                .append(uniqueDonors).append('\n');

        List<Map.Entry<String, Double>> top =
                new ArrayList<>(byDonor.entrySet());

        Collections.sort(top, new Comparator<Map.Entry<String, Double>>() {
            @Override
            public int compare(
                    Map.Entry<String, Double> left,
                    Map.Entry<String, Double> right) {

                return Double.compare(right.getValue(), left.getValue());
            }
        });

        out.append("\n🏆 ТОП-5 ДОНАТЕРОВ\n");

        if (top.isEmpty()) {
            out.append("пока нет донатов\n");
        } else {
            for (int i = 0; i < Math.min(5, top.size()); i++) {
                Map.Entry<String, Double> row = top.get(i);

                out.append(i + 1).append(". @")
                        .append(row.getKey())
                        .append(" — ")
                        .append(Math.round(row.getValue()))
                        .append(" ₽\n");
            }
        }

        return out.toString();
    }

    private void showStreamReport() {
        if (isFinishing() || isDestroyed()) return;

        final String report = buildStreamReport();

        new AlertDialog.Builder(this)
                .setTitle("Отчёт об эфире")
                .setMessage(report)
                .setPositiveButton("Скопировать", (dialog, which) ->
                        copyReportText(report))
                .setNeutralButton("Лог событий", (dialog, which) ->
                        showEventLog())
                .setNegativeButton("Закрыть", null)
                .show();
    }

    private void copyStreamReport() {
        if (isFinishing() || isDestroyed()) return;

        copyReportText(buildStreamReport());
    }

    private void copyReportText(String report) {
        ClipboardManager clipboard =
                (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);

        if (clipboard != null) {
            clipboard.setPrimaryClip(
                    ClipData.newPlainText("LiveGiftStudio", report));
        }

        message("Отчёт скопирован");
    }

    private List<EventLog.Entry> filterEvents(
            List<EventLog.Entry> rows, String fragment) {

        List<EventLog.Entry> out = new ArrayList<>();

        for (EventLog.Entry row : rows) {
            if (row.type.toLowerCase(Locale.ROOT).contains(fragment)
                    || row.text.toLowerCase(Locale.ROOT).contains(fragment)) {
                out.add(row);
            }
        }

        return out;
    }

    private void showEventList(
            List<EventLog.Entry> rows, String title) {

        SimpleDateFormat timeFormat =
                new SimpleDateFormat("HH:mm:ss", Locale.getDefault());

        List<String> lines = new ArrayList<>();

        for (EventLog.Entry row : rows) {
            lines.add(timeFormat.format(new Date(row.at))
                    + "  " + row.type + "\n"
                    + row.text);
        }

        ListView list = new ListView(this);
        list.setAdapter(new ArrayAdapter<String>(
                this,
                android.R.layout.simple_list_item_1,
                lines
        ));

        new AlertDialog.Builder(this)
                .setTitle(title + " (" + rows.size() + ")")
                .setView(list)
                .setPositiveButton("Закрыть", null)
                .show();
    }

    private void showEventLog() {
        if (isFinishing() || isDestroyed()) return;

        final List<EventLog.Entry> all = EventLog.snapshot();
        String[] options = {
                "Все события",
                "Донаты",
                "Подарки",
                "Чат",
                "Подписки",
                "Экспорт в CSV",
                "Экспорт в JSON",
                "Очистить лог"
        };

        new AlertDialog.Builder(this)
                .setTitle("📜 Лог событий (" + all.size() + ")")
                .setItems(options, (dialog, which) -> {
                    if (which == 5) {
                        exportEventLog(true);
                    } else if (which == 6) {
                        exportEventLog(false);
                    } else if (which == 7) {
                        EventLog.clear();
                        message("Лог событий очищен");
                    } else if (which == 0) {
                        showEventList(all, "Все события");
                    } else {
                        String[] fragments = {
                                "", "donation", "gift", "chat", "follow"
                        };
                        String[] titles = {
                                "", "Донаты", "Подарки", "Чат", "Подписки"
                        };
                        showEventList(
                                filterEvents(all, fragments[which]),
                                titles[which]
                        );
                    }
                })
                .setNegativeButton("Закрыть", null)
                .show();
    }

    private void exportEventLog(final boolean csv) {
        if (isFinishing() || isDestroyed()) return;

        final List<EventLog.Entry> rows = EventLog.snapshot();

        if (rows.isEmpty()) {
            message("Лог событий пуст");
            return;
        }

        final String content = csv
                ? EventLog.toCsv(rows)
                : EventLog.toJson(rows);
        final String name = "livegiftstudio-events-"
                + new SimpleDateFormat(
                        "yyyyMMdd-HHmmss", Locale.ROOT).format(new Date())
                + (csv ? ".csv" : ".json");

        executor.execute(() -> {
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    ContentValues values = new ContentValues();
                    values.put(
                            MediaStore.MediaColumns.DISPLAY_NAME, name);
                    values.put(
                            MediaStore.MediaColumns.MIME_TYPE,
                            csv ? "text/csv" : "application/json");
                    values.put(
                            MediaStore.MediaColumns.RELATIVE_PATH,
                            Environment.DIRECTORY_DOWNLOADS
                                    + "/LiveGiftStudio");

                    android.net.Uri uri = getContentResolver().insert(
                            MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                            values);

                    if (uri == null) {
                        throw new IOException("Не удалось создать файл");
                    }

                    try (OutputStream out =
                                 getContentResolver().openOutputStream(uri)) {
                        if (out == null) {
                            throw new IOException("Нет потока для записи");
                        }

                        out.write(content.getBytes(StandardCharsets.UTF_8));
                    }

                    final String path =
                            "Download/LiveGiftStudio/" + name;

                    runOnUiThread(() ->
                            message("Экспортировано: " + path));
                } else {
                    File dir = new File(
                            Environment.getExternalStorageDirectory(),
                            "Download/LiveGiftStudio");

                    if (!dir.exists()) {
                        dir.mkdirs();
                    }

                    File file = new File(dir, name);

                    try (FileOutputStream out = new FileOutputStream(file)) {
                        out.write(content.getBytes(StandardCharsets.UTF_8));
                    }

                    runOnUiThread(() ->
                            message("Экспортировано: "
                                    + file.getAbsolutePath()));
                }
            } catch (Exception error) {
                runOnUiThread(() ->
                        message("Ошибка экспорта: " + error.getMessage()));
            }
        });
    }

    // Секретные ключи в бэкап не пишем: файл лежит в общей папке
    // Download, где его может прочитать другое приложение. Их вводят
    // один раз заново в меню «Ключи доступа» / «Токен DonationAlerts».
    private static final java.util.Set<String> BACKUP_SECRET_KEYS =
            new java.util.HashSet<>(java.util.Arrays.asList(
                    "da_token", "server_switch_key", "server_orders_key"));

    // Папки с пользовательскими файлами: скачанные из интернета звуки,
    // медиатека и иконки подарков.
    private static final String[] BACKUP_FILE_DIRS = {
            "tf_online", "media_library", "gift_icons"
    };

    private void exportBackup() {
        if (isFinishing() || isDestroyed()) return;

        message("Сохраняю бэкап…");

        executor.execute(() -> {
            try {
                JSONObject prefsJson = new JSONObject();
                Map<String, ?> all = prefs.getAll();

                for (Map.Entry<String, ?> entry : all.entrySet()) {
                    if (entry == null) continue;

                    String key = entry.getKey();

                    if (key == null || BACKUP_SECRET_KEYS.contains(key)) {
                        continue;
                    }

                    // Все значения SharedPreferences строковые или
                    // примитивы — для бэкапа хватает строки.
                    prefsJson.put(key, String.valueOf(entry.getValue()));
                }

                // Список файлов writeBackupZip соберёт сам и положит
                // в backup.json уже с ним.

                String name = "livegiftstudio-backup-"
                        + new SimpleDateFormat("yyyyMMdd-HHmmss",
                                Locale.ROOT).format(new Date())
                        + ".zip";

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    ContentValues values = new ContentValues();

                    values.put(
                            MediaStore.MediaColumns.DISPLAY_NAME, name);
                    values.put(
                            MediaStore.MediaColumns.MIME_TYPE,
                            "application/zip");
                    values.put(
                            MediaStore.MediaColumns.RELATIVE_PATH,
                            Environment.DIRECTORY_DOWNLOADS
                                    + "/LiveGiftStudio");

                    android.net.Uri uri = getContentResolver().insert(
                            MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                            values);

                    if (uri == null) {
                        throw new IOException(
                                "Не удалось создать файл");
                    }

                    try (OutputStream out =
                                 getContentResolver()
                                         .openOutputStream(uri)) {
                        if (out == null) {
                            throw new IOException(
                                    "Нет потока для записи");
                        }

                        writeBackupZip(out, prefsJson);
                    }

                    final String path =
                            "Download/LiveGiftStudio/" + name;

                    runOnUiThread(() ->
                            message("Бэкап готов: " + path));
                } else {
                    File dir = new File(
                            Environment.getExternalStorageDirectory(),
                            "Download/LiveGiftStudio");

                    if (!dir.exists()) {
                        dir.mkdirs();
                    }

                    File file = new File(dir, name);

                    try (FileOutputStream out =
                                 new FileOutputStream(file)) {
                        writeBackupZip(out, prefsJson);
                    }

                    runOnUiThread(() ->
                            message("Бэкап готов: "
                                    + file.getAbsolutePath()));
                }
            } catch (Exception error) {
                runOnUiThread(() ->
                        message("Ошибка бэкапа: " + error.getMessage()));
            }
        });
    }

    // Записывает zip: backup.json + файлы из папок tf_online /
    // media_library / gift_icons. Имена в backup.json — те же
    // относительные пути, по которым импорт раскладывает их обратно.
    private void writeBackupZip(OutputStream output, JSONObject prefsJson)
            throws Exception {
        // Сначала собираем список файлов: backup.json должен содержать
        // его целиком, а zip пишется последовательно.
        JSONArray filesJson = new JSONArray();

        for (String dirName : BACKUP_FILE_DIRS) {
            File dir = new File(getFilesDir(), dirName);

            File[] list = dir.listFiles();

            if (list == null) continue;

            for (File file : list) {
                if (file.isFile()) {
                    filesJson.put(dirName + "/" + file.getName());
                }
            }
        }

        JSONObject backup = new JSONObject();

        backup.put("app", "LiveGiftStudio");
        backup.put("backup_version", 1);
        backup.put("exported_at",
                new SimpleDateFormat("yyyy-MM-dd HH:mm:ss",
                        Locale.ROOT).format(new Date()));
        backup.put("prefs", prefsJson);
        backup.put("files", filesJson);

        java.util.zip.ZipOutputStream zip =
                new java.util.zip.ZipOutputStream(output);
        byte[] buffer = new byte[8192];

        try {
            zip.putNextEntry(new java.util.zip.ZipEntry("backup.json"));

            zip.write(backup.toString()
                    .getBytes(StandardCharsets.UTF_8));

            zip.closeEntry();

            for (int i = 0; i < filesJson.length(); i++) {
                String entryName = filesJson.optString(i);

                File file = new File(getFilesDir(), entryName);

                if (!file.isFile()) continue;

                zip.putNextEntry(
                        new java.util.zip.ZipEntry(
                                "files/" + entryName));

                try (java.io.FileInputStream in =
                             new java.io.FileInputStream(file)) {
                    int read;

                    while ((read = in.read(buffer)) > 0) {
                        zip.write(buffer, 0, read);
                    }
                }

                zip.closeEntry();
            }
        } finally {
            try {
                zip.close();
            } catch (Exception ignored) {
            }
        }
    }

    private void importBackup() {
        if (isFinishing() || isDestroyed()) return;

        new AlertDialog.Builder(this)
                .setTitle("♻️ Восстановление из бэкапа")
                .setMessage("Выбери файл livegiftstudio-backup-*.zip "
                        + "из папки Download/LiveGiftStudio. Настройки "
                        + "и файлы добавятся к текущим, ничего не удалится.")
                .setPositiveButton("Выбрать файл",
                        (dialog, which) -> {
                            Intent intent =
                                    new Intent(
                                            Intent.ACTION_OPEN_DOCUMENT);

                            intent.addCategory(
                                    Intent.CATEGORY_OPENABLE);
                            intent.setType("application/zip");
                            intent.putExtra(
                                    Intent.EXTRA_MIME_TYPES,
                                    new String[]{
                                            "application/zip",
                                            "application/x-zip-compressed",
                                            "application/octet-stream"
                                    });
                            intent.addFlags(
                                    Intent.FLAG_GRANT_READ_URI_PERMISSION);

                            try {
                                startActivityForResult(
                                        intent, PICK_BACKUP);
                            } catch (Exception error) {
                                message(
                                        "Не удалось открыть выбор файла: "
                                                + error.getMessage());
                            }
                        })
                .setNegativeButton("Отмена", null)
                .show();
    }

    private void restoreBackup(Uri zipUri) {
        message("Восстанавливаю бэкап…");

        executor.execute(() -> {
            int filesRestored = 0;
            int prefsRestored = 0;

            try {
                java.util.zip.ZipInputStream zip =
                        new java.util.zip.ZipInputStream(
                                getContentResolver().openInputStream(zipUri));

                JSONObject backup = null;
                byte[] buffer = new byte[8192];

                try {
                    java.util.zip.ZipEntry entry;

                    while ((entry = zip.getNextEntry()) != null) {
                        String entryName = entry.getName();

                        if (entryName == null
                                || entryName.contains("..")) {
                            continue;
                        }

                        if ("backup.json".equals(entryName)) {
                            java.io.ByteArrayOutputStream bytes =
                                    new java.io.ByteArrayOutputStream();
                            int read;

                            while ((read = zip.read(buffer)) > 0) {
                                bytes.write(buffer, 0, read);
                            }

                            backup = new JSONObject(
                                    new String(
                                            bytes.toByteArray(),
                                            StandardCharsets.UTF_8));

                            continue;
                        }

                        if (!entryName.startsWith("files/")
                                || entry.isDirectory()) {
                            continue;
                        }

                        String relative = entryName.substring(
                                "files/".length());

                        // Раскладываем только в свои папки: tf_online,
                        // media_library, gift_icons.
                        String[] parts = relative.split("/", 2);

                        if (parts.length != 2
                                || !java.util.Arrays.asList(
                                        BACKUP_FILE_DIRS)
                                        .contains(parts[0])) {
                            continue;
                        }

                        File target = new File(
                                new File(getFilesDir(), parts[0]),
                                new File(parts[1]).getName());

                        File parent = target.getParentFile();

                        if (parent != null && !parent.exists()) {
                            parent.mkdirs();
                        }

                        try (FileOutputStream out =
                                     new FileOutputStream(target)) {
                            int read;

                            while ((read = zip.read(buffer)) > 0) {
                                out.write(buffer, 0, read);
                            }
                        }

                        filesRestored++;
                    }
                } finally {
                    try {
                        zip.close();
                    } catch (Exception ignored) {
                    }
                }

                if (backup == null) {
                    final int files = filesRestored;

                    runOnUiThread(() ->
                            message("В backup.json нет данных. "
                                    + "Восстановлено файлов: " + files));
                    return;
                }

                JSONObject prefsJson = backup.optJSONObject("prefs");
                SharedPreferences.Editor editor = prefs.edit();

                if (prefsJson != null) {
                    java.util.Iterator<String> keys =
                            prefsJson.keys();

                    while (keys.hasNext()) {
                        String key = keys.next();

                        if (key == null
                                || BACKUP_SECRET_KEYS.contains(key)) {
                            continue;
                        }

                        editor.putString(key, prefsJson.optString(key));
                        prefsRestored++;
                    }

                    editor.apply();
                }

                final int files = filesRestored;
                final int prefsCount = prefsRestored;

                runOnUiThread(() -> {
                    message("Готово: настроек " + prefsCount
                            + ", файлов " + files
                            + ". Токены (DonationAlerts, ключи доступа) "
                            + "не переносятся — введи их во вкладке API.");
                });
            } catch (Exception error) {
                runOnUiThread(() ->
                        message("Ошибка восстановления: "
                                + error.getMessage()));
            }
        });
    }

    private void showCurrencyDialog() {
        if (isFinishing() || isDestroyed()) return;

        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(dp(12), dp(8), dp(12), dp(8));

        TextView info = new TextView(this);
        long cachedAt = prefs.getLong("currency_rates_at", 0);
        info.setText(cachedAt > 0
                ? "Автокурс кэширован. Ниже — ручной запасной курс на случай, если API недоступен."
                : "Автокурс ещё не получен. Задай ручной запасной курс — он будет использован, пока сеть недоступна.");
        info.setTextColor(Color.rgb(190, 200, 240));
        info.setTextSize(13);
        layout.addView(info);

        String[] codes = {"EUR", "USD", "KZT"};
        String[] names = {"EUR → ₽", "USD → ₽", "KZT → ₽"};
        final EditText[] inputs = new EditText[codes.length];

        for (int i = 0; i < codes.length; i++) {
            TextView label = new TextView(this);
            label.setText(names[i]);
            label.setTextColor(Color.WHITE);
            label.setTextSize(14);
            label.setPadding(0, dp(10), 0, dp(2));
            layout.addView(label);

            inputs[i] = new EditText(this);
            inputs[i].setHint("рублей за 1 " + codes[i]);
            inputs[i].setInputType(
                    android.text.InputType.TYPE_CLASS_NUMBER
                            | android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL);
            inputs[i].setTextSize(13);
            inputs[i].setSingleLine(true);

            float saved = prefs.getFloat("manual_rate_" + codes[i], 0f);
            if (saved > 0) {
                inputs[i].setText(String.valueOf(saved));
            }

            layout.addView(inputs[i]);
        }

        new AlertDialog.Builder(this)
                .setTitle("💱 Ручной курс валют")
                .setView(layout)
                .setPositiveButton("Сохранить", (dialog, which) -> {
                    android.content.SharedPreferences.Editor editor =
                            prefs.edit();

                    for (int i = 0; i < codes.length; i++) {
                        String raw = inputs[i].getText().toString()
                                .replace(',', '.').trim();
                        float value = 0f;

                        try {
                            value = Float.parseFloat(raw);
                        } catch (Exception ignored) {
                        }

                        if (value > 0) {
                            editor.putFloat(
                                    "manual_rate_" + codes[i], value);
                        } else {
                            editor.remove("manual_rate_" + codes[i]);
                        }
                    }

                    editor.apply();
                    message("Ручной курс сохранён");
                })
                .setNegativeButton("Отмена", null)
                .show();
    }

    private String keyHint(String value) {
        if (value == null || value.trim().isEmpty()) {
            return "не задан";
        }

        String clean = value.trim();
        String tail = clean.length() > 4
                ? clean.substring(clean.length() - 4)
                : clean;

        return "…" + tail + " (" + clean.length() + " симв.)";
    }

    private void showServerKeysDialog() {
        if (isFinishing() || isDestroyed()) return;

        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(dp(12), dp(8), dp(12), dp(8));

        TextView info = new TextView(this);
        info.setText("Ключи больше не встраиваются в APK. Введи те же значения, что заданы на сервере (Render → Environment). Они сохранятся только на этом телефоне.\n\nЕсли сервер обновлён до новой версии, ключ переключения не нужен — смена аккаунта работает без него.");
        info.setTextColor(Color.rgb(190, 200, 240));
        info.setTextSize(13);
        layout.addView(info);

        TextView switchLabel = new TextView(this);
        switchLabel.setText("Ключ переключения аккаунта:");
        switchLabel.setTextColor(Color.WHITE);
        switchLabel.setTextSize(14);
        switchLabel.setPadding(0, dp(10), 0, dp(2));
        layout.addView(switchLabel);

        EditText switchInput = new EditText(this);
        switchInput.setHint("x-switch-key");
        switchInput.setText(prefs.getString(PREF_SWITCH_KEY, ""));
        switchInput.setTextSize(13);
        switchInput.setSingleLine(true);
        layout.addView(switchInput);

        TextView ordersLabel = new TextView(this);
        ordersLabel.setText("Ключ заказов:");
        ordersLabel.setTextColor(Color.WHITE);
        ordersLabel.setTextSize(14);
        ordersLabel.setPadding(0, dp(10), 0, dp(2));
        layout.addView(ordersLabel);

        EditText ordersInput = new EditText(this);
        ordersInput.setHint("orders key");
        ordersInput.setText(prefs.getString(PREF_ORDERS_KEY, ""));
        ordersInput.setTextSize(13);
        ordersInput.setSingleLine(true);
        layout.addView(ordersInput);

        new AlertDialog.Builder(this)
                .setTitle("🔐 Ключи доступа к серверу")
                .setView(layout)
                .setPositiveButton("Сохранить", (dialog, which) -> {
                    prefs.edit()
                            .putString(PREF_SWITCH_KEY,
                                    switchInput.getText().toString().trim())
                            .putString(PREF_ORDERS_KEY,
                                    ordersInput.getText().toString().trim())
                            .apply();

                    message("Ключи сохранены на этом устройстве");
                })
                .setNeutralButton("Очистить", (dialog, which) -> {
                    prefs.edit()
                            .remove(PREF_SWITCH_KEY)
                            .remove(PREF_ORDERS_KEY)
                            .apply();

                    message("Сохранённые ключи удалены");
                })
                .setNegativeButton("Отмена", null)
                .show();
    }

    private void showServerKeysStatus() {
        if (isFinishing() || isDestroyed()) return;

        String switchSource = prefs.getString(PREF_SWITCH_KEY, "")
                .trim().isEmpty() ? "из сборки" : "с устройства";
        String ordersSource = prefs.getString(PREF_ORDERS_KEY, "")
                .trim().isEmpty() ? "из сборки" : "с устройства";

        message("Переключение: " + keyHint(switchKey())
                + " (" + switchSource + ")\nЗаказы: "
                + keyHint(ordersKey())
                + " (" + ordersSource + ")");
    }

    // Экшены наружу: события эфира уходят POST-запросом в любой
    // сервис (n8n, Make, OBS-мост на ПК, свой бот). Это замена
    // «Actions» из TikFinity без привязки к Windows.
    private void showWebhookSettings() {
        String savedUrl = prefs.getString("webhook_url", "");
        String savedSecret = prefs.getString("webhook_secret", "");
        String savedEvents = prefs.getString("webhook_events", "");

        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(dp(12), dp(8), dp(12), dp(8));

        CheckBox enabled = new CheckBox(this);
        enabled.setText("Включить вебхуки");
        enabled.setTextColor(Color.WHITE);
        enabled.setChecked(
                prefs.getBoolean("webhook_enabled", false));
        layout.addView(enabled);

        TextView hint = new TextView(this);
        hint.setText("Каждое событие эфира уходит POST-запросом "
                + "в ваш сервис: n8n, Make, OBS-мост или свой бот.");
        hint.setTextSize(12);
        hint.setTextColor(0xFF9AA7D0);
        hint.setPadding(0, dp(4), 0, dp(6));
        layout.addView(hint);

        EditText url = new EditText(this);
        url.setHint("https://ваш-сервис/webhook");
        url.setText(savedUrl);
        url.setTextSize(13);
        url.setSingleLine(true);
        layout.addView(url);

        EditText secret = new EditText(this);
        secret.setHint("Секрет (необязательно), уйдёт в заголовке");
        secret.setText(savedSecret);
        secret.setTextSize(13);
        secret.setSingleLine(true);
        layout.addView(secret);

        TextView eventsTitle = new TextView(this);
        eventsTitle.setText("Какие события отправлять");
        eventsTitle.setTextColor(0xFF7C8BB8);
        eventsTitle.setTextSize(12);
        eventsTitle.setPadding(0, dp(8), 0, dp(2));
        layout.addView(eventsTitle);

        String[] keys = {
                "gift", "follow", "donation", "chat", "like"
        };
        String[] labels = {
                "🎁 Подарки", "💖 Подписки", "💰 Донаты",
                "💬 Чат", "❤️ Лайки"
        };

        CheckBox[] boxes = new CheckBox[keys.length];

        for (int i = 0; i < keys.length; i++) {
            boxes[i] = new CheckBox(this);
            boxes[i].setText(labels[i]);
            boxes[i].setTextColor(Color.WHITE);

            // Пустой список = отправляем всё, так проще не потерять
            // событие при первом запуске.
            boxes[i].setChecked(savedEvents.isEmpty()
                    || savedEvents.contains(keys[i]));

            layout.addView(boxes[i]);
        }

        Button save = new Button(this);
        save.setText("Сохранить");
        save.setOnClickListener(v -> {
            StringBuilder picked = new StringBuilder();

            for (int i = 0; i < keys.length; i++) {
                if (!boxes[i].isChecked()) {
                    continue;
                }

                if (picked.length() > 0) {
                    picked.append(",");
                }

                picked.append(keys[i]);
            }

            prefs.edit()
                    .putBoolean("webhook_enabled", enabled.isChecked())
                    .putString("webhook_url",
                            url.getText().toString().trim())
                    .putString("webhook_secret",
                            secret.getText().toString().trim())
                    .putString("webhook_events", picked.toString())
                    .apply();

            message(picked.length() == 0
                    ? "Сохранено. Список пуст — шлём все события."
                    : "Сохранено: " + picked);
        });
        layout.addView(save);

        Button test = new Button(this);
        test.setText("Отправить тестовый запрос");
        test.setOnClickListener(v -> {
            // Тест идёт по введённому адресу сразу, не дожидаясь
            // «Сохранить»: опечатку в URL видно мгновенно.
            prefs.edit()
                    .putString("webhook_url",
                            url.getText().toString().trim())
                    .putString("webhook_secret",
                            secret.getText().toString().trim())
                    .apply();

            testWebhook();
        });
        layout.addView(test);

        new AlertDialog.Builder(this)
                .setTitle("🔌 Вебхуки и экшены")
                .setView(layout)
                .setNegativeButton("Закрыть", null)
                .show();
    }

    // Тестовый POST: {type: "test"} на адрес из настроек.
    // Проверяем именно доставку, а не «сохранено ли».
    private void testWebhook() {
        String url = prefs.getString("webhook_url", "").trim();

        if (!url.startsWith("http://")
                && !url.startsWith("https://")) {
            message("Сначала укажите адрес https://…");
            return;
        }

        String secret = prefs.getString("webhook_secret", "").trim();

        executor.execute(() -> {
            String result;

            try {
                JSONObject json = new JSONObject();
                json.put("type", "test");
                json.put("receivedAt", System.currentTimeMillis());
                json.put("event",
                        new JSONObject().put(
                                "source", "LiveGiftStudio"));

                okhttp3.Request.Builder builder =
                        new okhttp3.Request.Builder()
                                .url(url)
                                .post(okhttp3.RequestBody.create(
                                        okhttp3.MediaType.parse(
                                                "application/json; charset=utf-8"),
                                        json.toString()))
                                .header(
                                        "X-LiveGiftStudio-Event",
                                        "test");

                if (!secret.isEmpty()) {
                    builder.header(
                            "X-LiveGiftStudio-Secret", secret);
                }

                try (okhttp3.Response response =
                             // switchHttpClient — быстрый клиент (10/15 с),
                             // чтобы тест не висел минуту.
                             switchHttpClient
                                     .newCall(builder.build())
                                     .execute()) {
                    result = response.isSuccessful()
                            ? "Тест доставлен: код " + response.code()
                            : "Сервис ответил кодом " + response.code();
                }
            } catch (Exception error) {
                result = "Не доставлено: " + error.getMessage();
            }

            final String text = result;
            runOnUiThread(() -> message(text));
        });
    }

    private void showDaTokenDialog() {
        String saved = prefs.getString("da_token", "");

        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(dp(12), dp(8), dp(12), dp(8));

        TextView status = new TextView(this);
        status.setText(saved.trim().isEmpty()
                ? "Токен не задан"
                : "Токен сохранён ✅ (" + saved.length()
                        + " символов, …"
                        + (saved.length() > 4
                                ? saved.substring(saved.length() - 4)
                                : saved)
                        + ")");
        status.setTextColor(saved.trim().isEmpty()
                ? 0xFFFF8A80 : 0xFF7CFFB2);
        status.setTextSize(15);
        layout.addView(status);

        EditText input = new EditText(this);
        input.setHint(MainActivity.this.getString(R.string.s_vstav_access_token));
        input.setText(saved);
        input.setTextSize(13);
        input.setSingleLine(false);
        input.setMinLines(2);
        input.setMaxLines(4);
        layout.addView(input);

        Button authorize = new Button(this);
        authorize.setText(MainActivity.this.getString(R.string.s_otkryt_ssylku_razresheniya));
        authorize.setOnClickListener(v -> {
            String clientId = prefs.getString(
                    "da_client_id", "22326").trim();

            openLink("https://www.donationalerts.com/oauth/authorize"
                    + "?client_id=" + clientId
                    + "&redirect_uri=https%3A%2F%2Fwww.donationalerts.com%2F"
                    + "&response_type=token"
                    + "&scope=oauth-user-show%20oauth-donation-index");
        });
        layout.addView(authorize);

        Button paste = new Button(this);
        paste.setText(MainActivity.this.getString(R.string.s_vstavit_iz_bufera));
        paste.setOnClickListener(v -> {
            try {
                android.content.ClipboardManager clipboard =
                        (android.content.ClipboardManager)
                                getSystemService(CLIPBOARD_SERVICE);

                CharSequence clip = clipboard.getText();

                if (clip == null) {
                    message(MainActivity.this.getString(R.string.s_bufer_pust));
                    return;
                }

                String token = sanitizeDaToken(clip.toString());

                input.setText(token);

                message("Вставлено символов: " + token.length());
            } catch (Exception error) {
                message(MainActivity.this.getString(R.string.s_ne_udalos_prochitat_bufer));
            }
        });
        layout.addView(paste);

        TextView hint = new TextView(this);
        hint.setText("Токен хранится только на телефоне. "
                + "Сервер для донатов больше не нужен.\n"
                + "Токен — длинная строка из букв и цифр, "
                + "обычно 40+ символов.");
        hint.setTextColor(0xFF9AA7C7);
        hint.setTextSize(12);
        hint.setPadding(0, dp(6), 0, 0);
        layout.addView(hint);

        new AlertDialog.Builder(this)
                .setTitle(MainActivity.this.getString(R.string.s_token_donationalerts))
                .setView(layout)
                .setPositiveButton(MainActivity.this.getString(R.string.s_sohranit), (dialog, which) -> {
                    String token = sanitizeDaToken(
                            input.getText().toString());

                    prefs.edit().putString("da_token", token).apply();

                    if (token.isEmpty()) {
                        message(MainActivity.this.getString(R.string.s_token_udalen));
                    } else {
                        message(MainActivity.this.getString(R.string.s_token_sohranen_proveryayu));
                        checkDaToken(token);
                    }
                })
                .setNeutralButton(MainActivity.this.getString(R.string.s_proverit), (dialog, which) ->
                        checkDaToken(sanitizeDaToken(
                                input.getText().toString())))
                .setNegativeButton(MainActivity.this.getString(R.string.s_zakryt), null)
                .show();
    }

    private void checkDaToken(String token) {
        if (token == null || token.trim().isEmpty()) {
            message(MainActivity.this.getString(R.string.s_snachala_vstav_token));
            return;
        }

        final String value = token.trim();

        if (value.length() < 40) {
            message("Это не похоже на токен: " + value.length()
                    + " символов. Токен длинный, обычно начинается "
                    + "с «eyJ» или это строка 40+ символов.");
        }

        executor.execute(() -> {
            String result;

            try {
                java.net.HttpURLConnection connection =
                        (java.net.HttpURLConnection) new URL(
                                "https://www.donationalerts.com"
                                        + "/api/v1/alerts/donations?page=1")
                                .openConnection();

                connection.setRequestProperty(
                        "Authorization", "Bearer " + value);
                connection.setRequestProperty(
                        "Accept", "application/json");
                connection.setConnectTimeout(15000);
                connection.setReadTimeout(15000);

                int code = connection.getResponseCode();

                if (code == 200) {
                    int count = 0;

                    try {
                        StringBuilder body = new StringBuilder();

                        try (java.io.BufferedReader reader =
                                     new java.io.BufferedReader(
                                             new java.io.InputStreamReader(
                                                     connection.getInputStream(),
                                                     java.nio.charset.StandardCharsets.UTF_8))) {

                            String line;

                            while ((line = reader.readLine()) != null) {
                                body.append(line);
                            }
                        }

                        String raw = body.toString().trim();

                        org.json.JSONArray list = raw.startsWith("{")
                                ? new org.json.JSONObject(raw)
                                        .optJSONArray("data")
                                : new org.json.JSONArray(raw);

                        count = list == null ? 0 : list.length();
                    } catch (Exception ignored) {
                    }

                    result = "✅ Токен работает. Донатов в истории: "
                            + count;
                } else if (code == 401) {
                    String detail = "";

                    try {
                        java.io.InputStream stream =
                                connection.getErrorStream();

                        if (stream != null) {
                            java.io.BufferedReader reader =
                                    new java.io.BufferedReader(
                                            new java.io.InputStreamReader(
                                                    stream,
                                                    java.nio.charset.StandardCharsets.UTF_8));

                            StringBuilder body = new StringBuilder();
                            String line;

                            while ((line = reader.readLine()) != null) {
                                body.append(line);
                            }

                            detail = body.toString().trim();
                        }
                    } catch (Exception ignored) {
                    }

                    if (detail.contains("Invalid scope")) {
                        result = "⚠️ Токен без нужного доступа. "
                                + "Нажми «🌐 Открыть ссылку разрешения», "
                                + "разреши доступ и вставь новый токен.";
                    } else {
                        result = "❌ Токен не подошёл (401). "
                                + (detail.isEmpty() ? "" : detail + " ")
                                + "Проверь, что скопирован access_token, "
                                + "а не ключ API.";
                    }
                } else {
                    result = "❌ Ответ сервера: HTTP " + code;
                }

                connection.disconnect();
            } catch (Exception error) {
                result = "❌ Нет связи: " + error.getMessage();
            }

            final String text = result;
            runOnUiThread(() -> message(text));
        });
    }

    private void showDaTokenHelp() {
        String text = "1. Открой donationalerts.com/application/clients\n\n"
                + "2. «Создать приложение» → название любое, "
                + "Redirect URI: https://www.donationalerts.com/\n\n"
                + "3. Скопируй Client ID.\n\n"
                + "4. Открой ссылку:\n"
                + "donationalerts.com/oauth/authorize"
                + "?client_id=ТВОЙ_ID"
                + "&redirect_uri=https%3A%2F%2Fwww.donationalerts.com%2F"
                + "&response_type=token"
                + "&scope=oauth-user-show%20oauth-donation-index\n\n"
                + "5. Нажми «Разрешить» — в адресной строке появится "
                + "#access_token=...\n\n"
                + "6. Скопируй этот токен и вставь в "
                + "«🔑 Токен DonationAlerts».\n\n"
                + "После этого донаты приходят прямо на телефон.";

        new AlertDialog.Builder(this)
                .setTitle(MainActivity.this.getString(R.string.s_kak_poluchit_token))
                .setMessage(text)
                .setPositiveButton(MainActivity.this.getString(R.string.s_otkryt_sayt), (dialog, which) ->
                        openLink("https://www.donationalerts.com/application/clients"))
                .setNegativeButton(MainActivity.this.getString(R.string.s_zakryt), null)
                .show();
    }

    private void chooseFollowSound() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("audio/*");
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        intent.addFlags(Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);

        try {
            startActivityForResult(intent, PICK_FOLLOW_SOUND);
        } catch (Exception e) {
            message(MainActivity.this.getString(R.string.s_ne_udalos_otkryt_vybor_zvuka));
        }
    }
    private void chooseDonationAlertSound() {
    Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
    intent.addCategory(Intent.CATEGORY_OPENABLE);
    intent.setType("audio/*");
    intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
    intent.addFlags(Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);

    try {
        startActivityForResult(intent, PICK_DONATION_SOUND);
    } catch (Exception e) {
        message(MainActivity.this.getString(R.string.s_ne_udalos_otkryt_vybor_zvuka_donata));
    }
}
private void chooseMediaFolder() {
    Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
    intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
    intent.addFlags(Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);

    try {
        startActivityForResult(intent, PICK_MEDIA_FOLDER);
    } catch (Exception e) {
        message(MainActivity.this.getString(R.string.s_ne_udalos_otkryt_vybor_papki));
    }
}

// ------------------------------------------------------------------
// Иконки подарков: картинка с именем подарка становится его иконкой,
// а незнакомое имя добавляет новый подарок в список.
// ------------------------------------------------------------------

private File giftIconsDir() {
    File dir = new File(getFilesDir(), "gift_icons");

    if (!dir.exists()) {
        dir.mkdirs();
    }

    return dir;
}

private ArrayList<String[]> allGifts() {
    ArrayList<String[]> gifts = new ArrayList<>();
    Collections.addAll(gifts, giftCatalog);

    try {
        JSONArray custom = new JSONArray(
                prefs.getString("custom_gifts", "[]"));

        for (int i = 0; i < custom.length(); i++) {
            JSONObject item = custom.optJSONObject(i);

            if (item == null) continue;

            String key = item.optString("key", "");
            String name = item.optString("name", "");

            if (key.isEmpty() || name.isEmpty()) continue;

            boolean exists = false;

            for (String[] gift : gifts) {
                if (gift[0].equals(key)) {
                    exists = true;
                    break;
                }
            }

            if (!exists) {
                gifts.add(new String[]{key, name});
            }
        }
    } catch (Exception ignored) {
    }

    return gifts;
}

// Новый подарок из имени файла. Если такой уже есть — возвращаем его ключ.
private String addCustomGift(String rawName) {
    String name = giftNameFromFile(rawName);

    if (name.isEmpty()) return null;

    String known = matchGiftKey(rawName);

    if (known != null) return known;

    String normalized = normalizeName(name);

    if (normalized.isEmpty()) return null;

    String key = "custom_" + normalized.replace(' ', '_');

    for (String[] gift : allGifts()) {
        if (gift[0].equals(key)) return key;
    }

    String label = name;

    try {
        JSONArray custom = new JSONArray(
                prefs.getString("custom_gifts", "[]"));

        JSONObject item = new JSONObject();
        item.put("key", key);
        item.put("name", "🎁 " + label);
        custom.put(item);

        prefs.edit()
                .putString("custom_gifts", custom.toString())
                .apply();
    } catch (Exception ignored) {
        return null;
    }

    return key;
}

private String giftIconPath(String key) {
    return prefs.getString("gift_icon_" + key, "");
}

private android.graphics.Bitmap loadGiftIcon(String key) {
    android.graphics.Bitmap cached = giftIconCache.get(key);

    if (cached != null) return cached;

    String path = giftIconPath(key);

    if (path.isEmpty()) return null;

    try {
        android.graphics.BitmapFactory.Options bounds =
                new android.graphics.BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        android.graphics.BitmapFactory.decodeFile(path, bounds);

        int target = 120;
        int sample = 1;

        while (bounds.outWidth / (sample * 2) >= target
                && bounds.outHeight / (sample * 2) >= target) {
            sample *= 2;
        }

        android.graphics.BitmapFactory.Options options =
                new android.graphics.BitmapFactory.Options();
        options.inSampleSize = sample;

        android.graphics.Bitmap bitmap =
                android.graphics.BitmapFactory.decodeFile(path, options);

        if (bitmap != null) {
            giftIconCache.put(key, bitmap);
        }

        return bitmap;
    } catch (Throwable error) {
        return null;
    }
}

private boolean copyGiftIcon(
        String key, String fileName, java.io.InputStream input) {

    try {
        String ext = "png";
        int dot = fileName.lastIndexOf('.');

        if (dot >= 0) {
            ext = fileName.substring(dot + 1).toLowerCase(Locale.ROOT);
        }

        if (!ext.equals("png")
                && !ext.equals("jpg")
                && !ext.equals("jpeg")
                && !ext.equals("webp")) {
            ext = "png";
        }

        File target = new File(giftIconsDir(), key + "." + ext);

        try (java.io.OutputStream output =
                     new java.io.FileOutputStream(target)) {
            byte[] buffer = new byte[8192];
            int read;

            while ((read = input.read(buffer)) > 0) {
                output.write(buffer, 0, read);
            }
        }

        prefs.edit()
                .putString("gift_icon_" + key, target.getAbsolutePath())
                .apply();

        return true;
    } catch (Exception error) {
        return false;
    }
}

private String stripExtension(String name) {
    int dot = name.lastIndexOf('.');
    return dot > 0 ? name.substring(0, dot) : name;
}

private boolean looksLikeGiftIcon(String name) {
    String lower = name.toLowerCase(Locale.ROOT);

    if (!lower.endsWith(".png")
            && !lower.endsWith(".jpg")
            && !lower.endsWith(".jpeg")
            && !lower.endsWith(".webp")) {
        return false;
    }

    // Скриншоты и фото из галереи подарками не считаем.
    return !lower.startsWith("screenshot")
            && !lower.startsWith("img_")
            && !lower.startsWith("photo_");
}

private void chooseGiftIconsFolder() {
    Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
    intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
    intent.addFlags(Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);

    try {
        startActivityForResult(intent, PICK_GIFT_ICONS_FOLDER);
    } catch (Exception error) {
        message(MainActivity.this.getString(R.string.s_ne_udalos_otkryt_vybor_papki));
    }
}

private int importGiftIconsFolder(Uri treeUri) {
    try {
        return collectGiftIcons(
                treeUri,
                android.provider.DocumentsContract
                        .getTreeDocumentId(treeUri),
                "",
                true);
    } catch (Exception error) {
        return 0;
    }
}

private int collectGiftIcons(
        Uri treeUri,
        String parentId,
        String parentName,
        boolean replace) {

    int added = 0;

    Uri childrenUri =
            android.provider.DocumentsContract
                    .buildChildDocumentsUriUsingTree(treeUri, parentId);

    try (android.database.Cursor cursor =
                 getContentResolver().query(
                         childrenUri,
                         new String[]{
                                 android.provider.DocumentsContract
                                         .Document.COLUMN_DOCUMENT_ID,
                                 android.provider.DocumentsContract
                                         .Document.COLUMN_DISPLAY_NAME,
                                 android.provider.DocumentsContract
                                         .Document.COLUMN_MIME_TYPE
                         },
                         null, null, null)) {

        if (cursor == null) return added;

        while (cursor.moveToNext()) {
            String id = cursor.getString(0);
            String name = cursor.getString(1);
            String mime = cursor.getString(2);

            if (android.provider.DocumentsContract.Document.MIME_TYPE_DIR
                    .equals(mime)) {
                added += collectGiftIcons(
                        treeUri,
                        id,
                        name == null ? parentName : name,
                        replace);
                continue;
            }

            if (mime == null || !mime.startsWith("image/")) {
                continue;
            }

            if ("image/gif".equals(mime)) {
                continue;
            }

            String fileName = name == null ? "" : name;

            if (!looksLikeGiftIcon(fileName)) {
                continue;
            }

            String giftKey = matchGiftKey(fileName);

            // Название папки — подсказка: Подарки/Роза/1.png — это Роза.
            if (giftKey == null && !parentName.isEmpty()) {
                giftKey = matchGiftKey(parentName + " " + fileName);
            }

            if (giftKey == null) {
                giftKey = addCustomGift(fileName);
            }

            if (giftKey == null) continue;

            int coins = giftCoinsFromFile(fileName);

            if (coins > 0 && !prefs.contains("gift_coins_" + giftKey)) {
                prefs.edit()
                        .putInt("gift_coins_" + giftKey, coins)
                        .apply();
            }

            // При выборе папки вручную иконки обновляются,
            // при автоимпорте уже назначенные не трогаем.
            if (!replace && !giftIconPath(giftKey).isEmpty()) continue;

            Uri uri = android.provider.DocumentsContract
                    .buildDocumentUriUsingTree(treeUri, id);

            try (java.io.InputStream input =
                         getContentResolver().openInputStream(uri)) {
                if (input != null
                        && copyGiftIcon(giftKey, fileName, input)) {
                    added++;
                }
            } catch (Exception ignored) {
            }
        }
    } catch (Exception ignored) {
    }

    return added;
}

private int importGiftIconsFromMediaStore() {
    Uri collection = MediaStore.Images.Media.EXTERNAL_CONTENT_URI;

    String[] projection = {
            MediaStore.Images.Media._ID,
            MediaStore.Images.Media.DISPLAY_NAME,
            MediaStore.Images.Media.MIME_TYPE
    };

    String selection;
    String[] args;

    if (Build.VERSION.SDK_INT >= 29) {
        selection = MediaStore.Images.Media.RELATIVE_PATH + " LIKE ?";
        args = new String[]{"Download/LGS/%"};
    } else {
        selection = MediaStore.Images.Media.DATA + " LIKE ?";
        args = new String[]{"%/Download/LGS/%"};
    }

    int added = 0;

    try (android.database.Cursor cursor =
                 getContentResolver().query(
                         collection,
                         projection,
                         selection,
                         args,
                         null)) {

        if (cursor == null) return 0;

        while (cursor.moveToNext()) {
            String name = cursor.getString(1);
            String mime = cursor.getString(2);

            if (name == null || "image/gif".equals(mime)) {
                continue;
            }

            if (!looksLikeGiftIcon(name)) {
                continue;
            }

            String giftKey = matchGiftKey(name);

            if (giftKey == null) {
                giftKey = addCustomGift(name);
            }

            if (giftKey == null) continue;

            int coins = giftCoinsFromFile(name);

            if (coins > 0 && !prefs.contains("gift_coins_" + giftKey)) {
                prefs.edit()
                        .putInt("gift_coins_" + giftKey, coins)
                        .apply();
            }

            if (!giftIconPath(giftKey).isEmpty()) continue;

            Uri uri = ContentUris.withAppendedId(
                    collection, cursor.getLong(0));

            try (java.io.InputStream input =
                         getContentResolver().openInputStream(uri)) {
                if (input != null
                        && copyGiftIcon(giftKey, name, input)) {
                    added++;
                }
            } catch (Exception ignored) {
            }
        }
    } catch (Exception ignored) {
    }

    return added;
}

private void autoImportFromPhoneFolder() {
    String audioPermission = Build.VERSION.SDK_INT >= 33
            ? "android.permission.READ_MEDIA_AUDIO"
            : android.Manifest.permission.READ_EXTERNAL_STORAGE;

    if (checkSelfPermission(audioPermission)
            != android.content.pm.PackageManager.PERMISSION_GRANTED) {

        if (Build.VERSION.SDK_INT >= 33) {
            requestPermissions(new String[]{
                    "android.permission.READ_MEDIA_AUDIO",
                    "android.permission.READ_MEDIA_IMAGES"
            }, 901);
        } else {
            requestPermissions(new String[]{
                    android.Manifest.permission.READ_EXTERNAL_STORAGE
            }, 901);
        }

        return;
    }

    executor.execute(() -> {
        autoAssignedCount = 0;

        int sounds = importFolderSoundsFromMediaStore();
        int gifs = importFolderGifsFromMediaStore();
        int icons = importGiftIconsFromMediaStore();

        final int soundCount = sounds;
        final int gifCount = gifs;
        final int iconCount = icons;
        final int assigned = autoAssignedCount;

        if (soundCount + gifCount + iconCount + assigned > 0) {
            runOnUiThread(() -> message(
                    "Из папки LGS: звуков " + soundCount
                            + ", гифок " + gifCount
                            + ", иконок " + iconCount
                            + ", сразу к подаркам " + assigned));
        }
    });
}

@Override
public void onRequestPermissionsResult(
        int requestCode,
        String[] permissions,
        int[] grantResults) {

    super.onRequestPermissionsResult(
            requestCode, permissions, grantResults);

    if (requestCode == 901 && grantResults.length > 0) {
        boolean audioGranted = grantResults[0]
                == android.content.pm.PackageManager.PERMISSION_GRANTED;
        boolean allGranted = audioGranted;

        for (int result : grantResults) {
            if (result != android.content.pm.PackageManager
                    .PERMISSION_GRANTED) {
                allGranted = false;
                break;
            }
        }

        if (audioGranted) {
            if (!allGranted) {
                message("Звуки импортирую, картинки пропущу — нет разрешения на изображения");
            }

            autoImportFromPhoneFolder();
        }
    }
}

private String normalizeName(String raw) {
    if (raw == null) return "";

    return raw.toLowerCase(Locale.ROOT)
            .replace('ё', 'е')
            .replaceAll("\\.[a-z0-9]{2,4}$", "")
            .replaceAll("[^a-zа-я0-9]+", " ")
            .trim();
}

private boolean containsPhrase(String haystack, String needle) {
    if (needle == null || needle.isEmpty()) return false;

    return (" " + haystack + " ").contains(" " + needle + " ");
}

// Ищет подарок по названию файла или папки: «Роза.mp3», «rose.wav»,
// «подарок лев.mp3» — всё это найдёт нужный подарок.
// «a-bubbly-time-150-coins.webp» → «A Bubbly Time»:
// убираем цену и расширение, дефисы превращаем в пробелы.
private String giftNameFromFile(String rawName) {
    if (rawName == null) return "";

    String name = stripExtension(rawName.trim());

    name = name.replaceAll("(?i)[-_]\\d+[-_]coins?$", "");
    name = name.replaceAll("(?i)[-_]coins?$", "");
    name = name.replaceAll("[-_]+", " ").trim();
    name = name.replaceAll("\\s+", " ");

    if (name.isEmpty()) return "";

    StringBuilder pretty = new StringBuilder();

    for (String word : name.split(" ")) {
        if (word.isEmpty()) continue;

        if (pretty.length() > 0) pretty.append(' ');

        pretty.append(Character.toUpperCase(word.charAt(0)));

        if (word.length() > 1) {
            pretty.append(word.substring(1));
        }
    }

    return pretty.toString();
}

// Цена из имени файла: «rose-1-coins» → 1. Нет цены → -1.
private int giftCoinsFromFile(String rawName) {
    if (rawName == null) return -1;

    java.util.regex.Matcher matcher = java.util.regex.Pattern
            .compile("(?i)[-_](\\d+)[-_]coins?$")
            .matcher(stripExtension(rawName.trim()));

    if (!matcher.find()) return -1;

    try {
        return Integer.parseInt(matcher.group(1));
    } catch (Exception error) {
        return -1;
    }
}

private String matchGiftKey(String rawName) {
    String name = normalizeName(giftNameFromFile(rawName));

    if (name.isEmpty()) {
        name = normalizeName(rawName);
    }

    if (name.isEmpty()) return null;

    // 1. Точное совпадение с ключом («ice cream cone») или
    //    названием подарка («рожок мороженого»).
    for (String[] gift : allGifts()) {
        String key = gift[0].replace('_', ' ').toLowerCase(Locale.ROOT);
        String label = gift[1]
                .replaceAll("[^\\p{L}\\p{N}]+", " ")
                .toLowerCase(Locale.ROOT)
                .replace('ё', 'е')
                .trim();

        if (name.equals(key) || name.equals(label)) {
            return gift[0];
        }
    }

    // 2. Совпадение по фразе: «2025 glasses» → «glasses».
    for (String[] gift : allGifts()) {
        String key = gift[0].replace('_', ' ').toLowerCase(Locale.ROOT);

        if (key.length() >= 3 && containsPhrase(name, key)) {
            return gift[0];
        }

        String label = gift[1]
                .replaceAll("[^\\p{L}\\p{N}]+", " ")
                .toLowerCase(Locale.ROOT)
                .replace('ё', 'е')
                .trim();

        if (label.length() >= 3 && containsPhrase(name, label)) {
            return gift[0];
        }
    }

    return null;
}

private int importFolderSoundsFromMediaStore() {
    JSONArray library = getLibrarySounds("memes");

    java.util.HashSet<String> existing = new java.util.HashSet<>();

    for (int i = 0; i < library.length(); i++) {
        JSONObject item = library.optJSONObject(i);

        if (item != null) {
            existing.add(item.optString("uri", ""));
        }
    }

    Uri collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI;

    String[] projection = {
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.DISPLAY_NAME
    };

    String selection;
    String[] args;

    if (Build.VERSION.SDK_INT >= 29) {
        selection = MediaStore.Audio.Media.RELATIVE_PATH + " LIKE ?";
        args = new String[]{"Download/LGS/%"};
    } else {
        selection = MediaStore.Audio.Media.DATA + " LIKE ?";
        args = new String[]{"%/Download/LGS/%"};
    }

    int added = 0;

    try (android.database.Cursor cursor =
                 getContentResolver().query(
                         collection,
                         projection,
                         selection,
                         args,
                         null)) {

        if (cursor == null) return 0;

        while (cursor.moveToNext()) {
            long id = cursor.getLong(0);
            String name = cursor.getString(1);

            Uri uri = ContentUris.withAppendedId(collection, id);

            if (existing.contains(uri.toString())) continue;

            // Если файл назван как подарок — сразу привязываем звук.
            String giftKey = matchGiftKey(name);

            if (giftKey != null
                    && !prefs.contains("gift_sound_" + giftKey)) {

                prefs.edit()
                        .putString("gift_sound_" + giftKey, uri.toString())
                        .apply();

                autoAssignedCount++;
                existing.add(uri.toString());
                continue;
            }

            JSONObject item = new JSONObject();

            try {
                item.put("name", name == null ? "Звук" : name);
                item.put("uri", uri.toString());

                library.put(item);
                existing.add(uri.toString());
                added++;
            } catch (Exception ignored) {
            }
        }
    } catch (Exception ignored) {
    }

    if (added > 0) {
        prefs.edit()
                .putString(LIBRARY_MEMES, library.toString())
                .apply();
    }

    return added;
}

private int importFolderGifsFromMediaStore() {
    java.util.HashSet<String> existing = new java.util.HashSet<>();

    try {
        JSONArray items = new JSONArray(
                prefs.getString("media_library_items", "[]"));

        for (int i = 0; i < items.length(); i++) {
            JSONObject item = items.optJSONObject(i);

            if (item != null) {
                existing.add(item.optString("name", ""));
            }
        }
    } catch (Exception ignored) {
    }

    Uri collection = MediaStore.Images.Media.EXTERNAL_CONTENT_URI;

    String[] projection = {
            MediaStore.Images.Media._ID,
            MediaStore.Images.Media.DISPLAY_NAME,
            MediaStore.Images.Media.MIME_TYPE
    };

    String selection;
    String[] args;

    if (Build.VERSION.SDK_INT >= 29) {
        selection = MediaStore.Images.Media.RELATIVE_PATH + " LIKE ?";
        args = new String[]{"Download/LGS/%"};
    } else {
        selection = MediaStore.Images.Media.DATA + " LIKE ?";
        args = new String[]{"%/Download/LGS/%"};
    }

    int added = 0;

    try (android.database.Cursor cursor =
                 getContentResolver().query(
                         collection,
                         projection,
                         selection,
                         args,
                         null)) {

        if (cursor == null) return 0;

        while (cursor.moveToNext()) {
            String name = cursor.getString(1);
            String mime = cursor.getString(2);

            if (name == null) continue;

            String lower = name.toLowerCase(Locale.ROOT);

            if (!lower.endsWith(".gif")
                    && (mime == null || !mime.equals("image/gif"))) {
                continue;
            }

            if (existing.contains(name)) continue;

            Uri uri = ContentUris.withAppendedId(
                    collection, cursor.getLong(0));

            if (!importMediaFile(uri)) continue;

            existing.add(name);
            added++;

            assignAnimationByName(name);
        }
    } catch (Exception ignored) {
    }

    return added;
}

// Гифка с именем подарка сразу становится анимацией этого подарка.
// «подписка.gif» и «донат.gif» — анимациями события.
private void assignAnimationByName(String fileName) {
    if (lastImportedFileName == null) return;

    String path = "file://" + new File(
            new File(getFilesDir(), "media_library"),
            lastImportedFileName).getAbsolutePath();

    String normalized = normalizeName(fileName);

    if (containsPhrase(normalized, "подписка")
            || containsPhrase(normalized, "подписчик")
            || containsPhrase(normalized, "follower")
            || containsPhrase(normalized, "follow")) {

        prefs.edit()
                .putString("animation_follower_uri", path)
                .apply();

        autoAssignedCount++;
        return;
    }

    if (containsPhrase(normalized, "донат")
            || containsPhrase(normalized, "donation")
            || containsPhrase(normalized, "donate")) {

        prefs.edit()
                .putString("animation_donation_uri", path)
                .apply();

        autoAssignedCount++;
        return;
    }

    String giftKey = matchGiftKey(fileName);

    if (giftKey == null) return;

    if (prefs.contains("animation_gift_" + giftKey)) return;

    prefs.edit()
            .putString("animation_gift_" + giftKey, path)
            .apply();

    autoAssignedCount++;
}

private void distributeSoundsByNames() {
    ArrayList<String> labels = new ArrayList<>();
    ArrayList<String> specs = new ArrayList<>();

    String[] categories = {"memes", "funny", "melodies", "effects"};

    for (String category : categories) {
        JSONArray sounds = getLibrarySounds(category);

        for (int i = 0; i < sounds.length(); i++) {
            JSONObject sound = sounds.optJSONObject(i);

            if (sound == null) continue;

            String uri = sound.optString("uri", "");

            if (uri.isEmpty()) continue;

            labels.add(sound.optString("name", ""));
            specs.add(uri);
        }
    }

    if (labels.isEmpty()) {
        message(MainActivity.this.getString(R.string.s_snachala_importiruy_zvuki));
        return;
    }

    int assigned = 0;
    int skipped = 0;

    SharedPreferences.Editor editor = prefs.edit();

    for (int i = 0; i < labels.size(); i++) {
        String giftKey = matchGiftKey(labels.get(i));

        if (giftKey == null) {
            skipped++;
            continue;
        }

        if (prefs.contains("gift_sound_" + giftKey)) {
            skipped++;
            continue;
        }

        editor.putString("gift_sound_" + giftKey, specs.get(i));
        assigned++;
    }

    editor.apply();

    if (assigned == 0) {
        message("По названиям не нашёл подарков. "
                + "Назови файлы как подарки: «Роза.mp3», «Лев.mp3».");
    } else {
        message("Привязано к подаркам: " + assigned
                + (skipped > 0 ? ", пропущено: " + skipped : ""));
    }

    showGiftCatalog();
}

private void chooseSoundsFolder() {
    Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
    intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
    intent.addFlags(Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);

    try {
        startActivityForResult(intent, PICK_SOUNDS_FOLDER);
    } catch (Exception e) {
        message(MainActivity.this.getString(R.string.s_ne_udalos_otkryt_vybor_papki));
    }
}

private int countLibrarySounds() {
    int total = 0;
    String[] categories = {"memes", "funny", "melodies", "effects"};

    for (String category : categories) {
        total += getLibrarySounds(category).length();
    }

    return total;
}

private int importSoundsFolder(Uri treeUri) {
    JSONArray target;

    try {
        target = new JSONArray(
                prefs.getString(LIBRARY_MEMES, "[]"));
    } catch (Exception e) {
        target = new JSONArray();
    }

    int added = collectAudioFiles(
            treeUri,
            android.provider.DocumentsContract.getTreeDocumentId(treeUri),
            "",
            target);

    if (added > 0) {
        prefs.edit()
                .putString(LIBRARY_MEMES, target.toString())
                .apply();
    }

    return added;
}

private int collectAudioFiles(
        Uri treeUri, String parentId, String parentName, JSONArray target) {

    int added = 0;

    Uri childrenUri =
            android.provider.DocumentsContract
                    .buildChildDocumentsUriUsingTree(treeUri, parentId);

    try (android.database.Cursor cursor =
                 getContentResolver().query(
                         childrenUri,
                         new String[]{
                                 android.provider.DocumentsContract
                                         .Document.COLUMN_DOCUMENT_ID,
                                 android.provider.DocumentsContract
                                         .Document.COLUMN_DISPLAY_NAME,
                                 android.provider.DocumentsContract
                                         .Document.COLUMN_MIME_TYPE
                         },
                         null, null, null)) {

        if (cursor == null) return added;

        while (cursor.moveToNext()) {
            String id = cursor.getString(0);
            String name = cursor.getString(1);
            String mime = cursor.getString(2);

            if (android.provider.DocumentsContract.Document.MIME_TYPE_DIR
                    .equals(mime)) {
                added += collectAudioFiles(
                        treeUri,
                        id,
                        name == null ? parentName : name,
                        target);
                continue;
            }

            if (mime == null || !mime.startsWith("audio/")) {
                continue;
            }

            String uri = android.provider.DocumentsContract
                    .buildDocumentUriUsingTree(treeUri, id)
                    .toString();

            // Название папки тоже учитываем: LGS/Роза/1.mp3 — это Роза.
            String giftKey = matchGiftKey(
                    (parentName == null ? "" : parentName) + " "
                            + (name == null ? "" : name));

            if (giftKey != null
                    && !prefs.contains("gift_sound_" + giftKey)) {

                prefs.edit()
                        .putString("gift_sound_" + giftKey, uri)
                        .apply();

                autoAssignedCount++;
                continue;
            }

            JSONObject item = new JSONObject();

            try {
                item.put("name", name == null ? "Звук" : name);
                item.put("uri", uri);
                target.put(item);
                added++;
            } catch (Exception ignored) {
            }
        }
    } catch (Exception ignored) {
    }

    return added;
}

private void chooseMediaFiles() {
    Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
    intent.addCategory(Intent.CATEGORY_OPENABLE);
    intent.setType("*/*");
    intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
    intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
    intent.addFlags(Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);

    try {
        startActivityForResult(intent, PICK_MEDIA_FILES);
    } catch (Exception e) {
        message(MainActivity.this.getString(R.string.s_ne_udalos_otkryt_vybor_faylov));
    }
}
    
private boolean importMediaFile(Uri uri) {
    if (uri == null) return false;

    try {
        getContentResolver().takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
        );
    } catch (Exception ignored) {}

    String name = "media_file";
    String mime = getContentResolver().getType(uri);

    try (android.database.Cursor cursor =
            getContentResolver().query(
                    uri, null, null, null, null)) {
        if (cursor != null && cursor.moveToFirst()) {
            int index = cursor.getColumnIndex(
                    android.provider.OpenableColumns.DISPLAY_NAME);
            if (index >= 0) {
                name = cursor.getString(index);
            }
        }
    } catch (Exception ignored) {}

    return copyMediaToApp(uri, name, mime);
}

private int importMediaFolder(Uri treeUri) {
    return importMediaFolderContents(treeUri,
            android.provider.DocumentsContract.getTreeDocumentId(treeUri));
}

private int importMediaFolderContents(Uri treeUri, String parentId) {
    int imported = 0;

    android.net.Uri childrenUri =
            android.provider.DocumentsContract.buildChildDocumentsUriUsingTree(
                    treeUri, parentId);

    try (android.database.Cursor cursor =
            getContentResolver().query(
                    childrenUri,
                    new String[] {
                            android.provider.DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                            android.provider.DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                            android.provider.DocumentsContract.Document.COLUMN_MIME_TYPE
                    },
                    null, null, null)) {

        if (cursor == null) return imported;

        while (cursor.moveToNext()) {
            String id = cursor.getString(0);
            String name = cursor.getString(1);
            String mime = cursor.getString(2);

            if (android.provider.DocumentsContract.Document.MIME_TYPE_DIR
                    .equals(mime)) {
                imported += importMediaFolderContents(treeUri, id);
            } else {
                Uri fileUri =
                        android.provider.DocumentsContract.buildDocumentUriUsingTree(
                                treeUri, id);
                if (copyMediaToApp(fileUri, name, mime)) {
                    imported++;
                }
            }
        }
    } catch (Exception e) {
        message("Ошибка чтения папки: " + e.getMessage());
    }

    return imported;
}

private boolean copyMediaToApp(Uri uri, String name, String mime) {
    java.io.File directory =
            new java.io.File(getFilesDir(), "media_library");

    if (!directory.exists() && !directory.mkdirs()) {
        message(MainActivity.this.getString(R.string.s_ne_udalos_sozdat_hranilische));
        return false;
    }

    String safeName = name == null ? "media_file" :
            name.replaceAll("[\\\\/:*?\"<>|]", "_");

    String storedName = System.currentTimeMillis()
            + "_" + safeName;

    java.io.File destination =
            new java.io.File(directory, storedName);

    try (java.io.InputStream input =
                 getContentResolver().openInputStream(uri);
         java.io.OutputStream output =
                 new java.io.FileOutputStream(destination)) {

        if (input == null) {
            message("Не удалось прочитать файл: " + safeName);
            return false;
        }

        byte[] buffer = new byte[8192];
        int length;

        while ((length = input.read(buffer)) != -1) {
            output.write(buffer, 0, length);
        }

        JSONArray library;
        try {
            library = new JSONArray(
                    prefs.getString("media_library_items", "[]"));
        } catch (Exception e) {
            library = new JSONArray();
        }

        JSONObject item = new JSONObject();
        item.put("name", safeName);
        item.put("file", storedName);
        item.put("mime", mime == null ? "" : mime);

        library.put(item);

        prefs.edit()
                .putString("media_library_items", library.toString())
                .apply();

        lastImportedFileName = storedName;

        return true;

    } catch (Exception e) {
        if (destination.exists()) destination.delete();
        message("Ошибка сохранения: " + safeName);
        return false;
    }
}

private void showMediaLibrary() {
    final JSONArray mediaLibrary;

    try {
        mediaLibrary = new JSONArray(
                prefs.getString("media_library_items", "[]"));
    } catch (Exception e) {
        message(MainActivity.this.getString(R.string.s_ne_udalos_prochitat_mediateku));
        return;
    }

    if (mediaLibrary.length() == 0) {
        new AlertDialog.Builder(this)
                .setTitle(MainActivity.this.getString(R.string.s_moya_mediateka))
                .setMessage("Пока нет файлов.\nСкачай GIF, видео или фото "
                        + "из интернета либо загрузи файлы с телефона.")
                .setPositiveButton("📥 Загрузить или скачать",
                        (dialog, which) -> showMediaSourceDialog())
                .setNegativeButton(MainActivity.this.getString(R.string.s_zakryt), null)
                .show();
        return;
    }

    String[] names = new String[mediaLibrary.length()];

    for (int i = 0; i < mediaLibrary.length(); i++) {
        JSONObject item = mediaLibrary.optJSONObject(i);
        String name = item == null ? "Файл" :
                item.optString("name", "Файл");
        String mime = item == null ? "" :
                item.optString("mime", "");

        String type = "Файл";
        if (mime.startsWith("audio/")) type = "🔊 Звук";
        else if (mime.startsWith("video/")) type = "🎬 Видео";
        else if (mime.equals("image/gif")) type = "✨ GIF";
        else if (mime.startsWith("image/")) type = "🖼️ Фото";

        names[i] = type + " — " + name;
    }

    new AlertDialog.Builder(this)
            .setTitle(MainActivity.this.getString(R.string.s_moya_mediateka))
            .setItems(names, (dialog, which) -> {
                final JSONObject item =
                        mediaLibrary.optJSONObject(which);
                if (item == null) return;

                String name = item.optString("name", "Файл");
                String mime = item.optString("mime", "");
                String storedName = item.optString("file", "");

                new AlertDialog.Builder(this)
        .setTitle(name)
        .setMessage("Тип: " + mime)
        .setView(createMediaPreview(mime, storedName))
                        
                        .setPositiveButton(MainActivity.this.getString(R.string.s_naznachit), (d, w) -> {
                            
if (mime == null || mime.isEmpty()) {
    message(MainActivity.this.getString(R.string.s_ne_udalos_opredelit_tip_fayla));
    return;
}
                            if (storedName.isEmpty()) {
                                message(MainActivity.this.getString(R.string.s_ne_nayden_fayl_v_mediateke));
                                return;
                            }

                            File mediaDir = new File(
                                    getFilesDir(), "media_library");
                            File mediaFile = new File(mediaDir, storedName);

                            if (!mediaFile.exists()) {
                                message(MainActivity.this.getString(R.string.s_fayl_ne_nayden_2));
                                return;
                            }

                            String fileUri =
                                    Uri.fromFile(mediaFile).toString();

                            new AlertDialog.Builder(this)
                                    .setTitle(mime != null && mime.startsWith("audio/")
        ? "🔊 Куда назначить звук?"
        : "🎞️ Куда назначить анимацию?")
.setItems(mime != null && mime.startsWith("audio/")
        ? new String[]{
                "🔔 Подписка",
                "🎁 Подарок",
                "💰 Донат DonationAlerts"
        }
        : new String[]{
                "🔔 Подписка",
                "🎁 Подарок",
                "💰 Донат DonationAlerts"
        }, (targetDialog, choice) -> {
    boolean isAudio = mime != null && mime.startsWith("audio/");

    if (choice == 0) {
        prefs.edit()
                .putString(
                        isAudio ? "follow_sound_uri" : "animation_follower_uri",
                        fileUri)
                .apply();

        message(isAudio
                ? "Звук подписки назначен!"
                : "Анимация подписки назначена!");

    } else if (choice == 1) {
        ArrayList<String[]> gifts = allGifts();
        String[] giftNames = new String[gifts.size()];

        for (int i = 0; i < gifts.size(); i++) {
            giftNames[i] = gifts.get(i)[1];
        }

        new AlertDialog.Builder(this)
                .setTitle(MainActivity.this.getString(R.string.s_vyberi_podarok_2))
                .setItems(giftNames, (gd, giftIndex) -> {
                    String giftKey = gifts.get(giftIndex)[0];

                    prefs.edit()
                            .putString(
                                    (isAudio ? "gift_sound_" : "animation_gift_")
                                            + giftKey,
                                    fileUri)
                            .apply();

                    message(isAudio
                            ? "Звук подарка назначен!"
                            : "Анимация подарка назначена!");
                })
                .setNegativeButton(MainActivity.this.getString(R.string.s_otmena), null)
                .show();

    } else {
        prefs.edit()
                .putString(
                        isAudio
                                ? "donationalerts_sound_uri"
                                : "animation_donation_uri",
                        fileUri)
                .apply();

        message(isAudio
                ? "Звук доната сохранён. Для автоматического запуска нужен обработчик DonationAlerts."
                : "Анимация доната назначена!");
    }
})
.setNegativeButton(MainActivity.this.getString(R.string.s_otmena), null)
.show();
})
                        .setNeutralButton(MainActivity.this.getString(R.string.s_zagruzit_esche), (d, w) ->
                                showMediaSourceDialog())
                        .setNegativeButton(MainActivity.this.getString(R.string.s_nazad),
                                (d, w) -> showMediaLibrary())
                        .show();
            })
            .setPositiveButton("📥 Загрузить или скачать",
                    (dialog, which) -> showMediaSourceDialog())
            .setNegativeButton(MainActivity.this.getString(R.string.s_zakryt), null)
            .show();
}

private void showMediaSourceDialog() {
    new AlertDialog.Builder(this)
            .setTitle("📥 Добавить медиа")
            .setItems(new String[]{
                    "🌐 Скачать из интернета (GIF, видео, фото)",
                    "📁 Загрузить папку",
                    "📄 Загрузить файлы"
            }, (dialog, which) -> {
                if (which == 0) {
                    showOnlineMediaDialog();
                } else if (which == 1) {
                    chooseMediaFolder();
                } else {
                    chooseMediaFiles();
                }
            })
            .setNegativeButton(MainActivity.this.getString(R.string.s_zakryt), null)
            .show();
}

private void showOnlineMediaDialog() {
    LinearLayout layout = new LinearLayout(this);
    layout.setOrientation(LinearLayout.VERTICAL);
    layout.setPadding(dp(12), dp(8), dp(12), dp(4));

    TextView directLabel = new TextView(this);
    directLabel.setText("🔗 Прямая ссылка на файл (GIF, MP4, JPG, PNG, WEBP)");
    directLabel.setTextColor(0xFF172033);
    directLabel.setTextSize(14);
    directLabel.setTypeface(null, Typeface.BOLD);
    layout.addView(directLabel);

    EditText urlInput = new EditText(this);
    urlInput.setHint("https://...");
    urlInput.setSingleLine(true);
    layout.addView(urlInput);

    Button downloadUrl = new Button(this);
    downloadUrl.setText("⬇ Скачать по ссылке");
    downloadUrl.setAllCaps(false);
    layout.addView(downloadUrl);

    TextView searchLabel = new TextView(this);
    searchLabel.setText("🔎 Найти в интернете");
    searchLabel.setTextColor(0xFF172033);
    searchLabel.setTextSize(14);
    searchLabel.setTypeface(null, Typeface.BOLD);
    searchLabel.setPadding(0, dp(8), 0, 0);
    layout.addView(searchLabel);

    EditText query = new EditText(this);
    query.setHint("Кот, смех, танец…");
    query.setSingleLine(true);
    layout.addView(query);

    LinearLayout searchButtons = new LinearLayout(this);
    searchButtons.setOrientation(LinearLayout.HORIZONTAL);

    Button gifBtn = new Button(this);
    gifBtn.setText("🎞 GIF и видео");
    gifBtn.setAllCaps(false);
    searchButtons.addView(gifBtn, new LinearLayout.LayoutParams(
            0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

    Button photoBtn = new Button(this);
    photoBtn.setText("🖼 Фото");
    photoBtn.setAllCaps(false);
    searchButtons.addView(photoBtn, new LinearLayout.LayoutParams(
            0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

    layout.addView(searchButtons);

    TextView status = new TextView(this);
    status.setText("Вставь ссылку или найди GIF, видео и фото. "
            + "Скачанное попадёт в «Мою медиатеку».");
    status.setTextColor(0xFF334155);
    status.setTextSize(13);
    status.setPadding(0, dp(4), 0, dp(4));
    layout.addView(status);

    ScrollView scroll = new ScrollView(this);
    LinearLayout results = new LinearLayout(this);
    results.setOrientation(LinearLayout.VERTICAL);
    scroll.addView(results);
    layout.addView(scroll, new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(320)));

    AlertDialog dialog = new AlertDialog.Builder(this)
            .setTitle("🌐 Скачать из интернета")
            .setView(layout)
            .setNegativeButton(MainActivity.this.getString(R.string.s_zakryt), null)
            .create();

    downloadUrl.setOnClickListener(v -> downloadMediaFromUrl(
            urlInput.getText().toString().trim(), status, results));
    gifBtn.setOnClickListener(v -> searchTenorMedia(
            query.getText().toString().trim(), results, status));
    photoBtn.setOnClickListener(v -> searchOpenversePhotos(
            query.getText().toString().trim(), results, status));

    dialog.show();
}

private void addMediaActionButton(
        LinearLayout row, String text, int color, Runnable action) {
    TextView button = new TextView(this);
    button.setText(text);
    button.setTextColor(color);
    button.setTextSize(13);
    button.setTypeface(null, Typeface.BOLD);
    button.setPadding(dp(8), dp(6), dp(8), dp(6));
    button.setClickable(true);

    GradientDrawable background = new GradientDrawable();
    background.setColor(0xFFEAF2FF);
    background.setCornerRadius(dp(8));
    button.setBackground(background);

    button.setOnClickListener(v -> action.run());

    LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT);
    params.setMargins(dp(4), 0, 0, 0);
    row.addView(button, params);
}

private void downloadMediaFromUrl(
        String rawUrl, TextView status, LinearLayout results) {
    String input = rawUrl == null ? "" : rawUrl.trim();

    if (input.isEmpty()) {
        status.setText("Вставь ссылку на файл");
        return;
    }

    final String urlText =
            (input.startsWith("http://") || input.startsWith("https://"))
                    ? input : "https://" + input;

    status.setText("⬇ Скачиваю файл…");

    new Thread(() -> {
        try {
            okhttp3.Request request = new okhttp3.Request.Builder()
                    .url(urlText)
                    .header("User-Agent", "Mozilla/5.0 (Linux; Android 13)")
                    .build();

            byte[] data;
            String contentType;

            try (okhttp3.Response response =
                         httpClient.newCall(request).execute()) {
                if (!response.isSuccessful() || response.body() == null) {
                    throw new IOException("Сервер ответил " + response.code());
                }

                long length = response.body().contentLength();
                if (length > 60L * 1024L * 1024L) {
                    throw new IOException("Файл больше 60 МБ");
                }

                contentType = response.header("Content-Type");
                data = response.body().bytes();
            }

            if (data.length == 0) throw new IOException("Пустой файл");
            if (data.length > 60 * 1024 * 1024) {
                throw new IOException("Файл больше 60 МБ");
            }

            String mime = resolveDownloadedMediaMime(
                    urlText, contentType, data);

            if (mime == null) {
                throw new IOException(
                        "Это не GIF/видео/фото. Нужна прямая ссылка на файл, "
                                + "а не на страницу.");
            }

            String name = guessDownloadedMediaName(urlText, mime);
            String saved = saveDownloadedMedia(data, name, mime);

            if (saved == null) {
                throw new IOException("Не удалось сохранить файл");
            }

            runOnUiThread(() ->
                    status.setText("✅ Сохранено в медиатеку: " + saved));
        } catch (Exception e) {
            String msg = e.getMessage();
            if (msg == null || msg.trim().isEmpty()) {
                msg = "ошибка загрузки";
            }
            final String errorText = msg;
            runOnUiThread(() -> status.setText("❌ " + errorText));
        }
    }).start();
}

private String resolveDownloadedMediaMime(
        String url, String contentType, byte[] data) {
    String ct = contentType == null
            ? "" : contentType.toLowerCase(Locale.ROOT).trim();
    int semicolon = ct.indexOf(';');
    if (semicolon >= 0) ct = ct.substring(0, semicolon).trim();

    if (ct.startsWith("image/") || ct.startsWith("video/")) {
        if (ct.contains("svg")) return null;
        return ct;
    }

    // Если сервер не указал тип, определяем по сигнатуре файла.
    if (data.length >= 6
            && data[0] == 'G' && data[1] == 'I'
            && data[2] == 'F' && data[3] == '8') {
        return "image/gif";
    }
    if (data.length >= 8
            && (data[0] & 0xFF) == 0x89
            && data[1] == 'P' && data[2] == 'N' && data[3] == 'G') {
        return "image/png";
    }
    if (data.length >= 3
            && (data[0] & 0xFF) == 0xFF
            && (data[1] & 0xFF) == 0xD8
            && (data[2] & 0xFF) == 0xFF) {
        return "image/jpeg";
    }
    if (data.length >= 12
            && data[0] == 'R' && data[1] == 'I'
            && data[2] == 'F' && data[3] == 'F'
            && data[8] == 'W' && data[9] == 'E'
            && data[10] == 'B' && data[11] == 'P') {
        return "image/webp";
    }
    if (data.length >= 12
            && data[4] == 'f' && data[5] == 't'
            && data[6] == 'y' && data[7] == 'p') {
        return "video/mp4";
    }
    if (data.length >= 4
            && (data[0] & 0xFF) == 0x1A
            && (data[1] & 0xFF) == 0x45
            && (data[2] & 0xFF) == 0xDF
            && (data[3] & 0xFF) == 0xA3) {
        return "video/webm";
    }

    String path = Uri.parse(url).getPath();
    String lower = path == null ? "" : path.toLowerCase(Locale.ROOT);

    if (lower.endsWith(".gif")) return "image/gif";
    if (lower.endsWith(".mp4") || lower.endsWith(".m4v")) return "video/mp4";
    if (lower.endsWith(".webm")) return "video/webm";
    if (lower.endsWith(".mov")) return "video/quicktime";
    if (lower.endsWith(".3gp")) return "video/3gpp";
    if (lower.endsWith(".jpg") || lower.endsWith(".jpeg")) {
        return "image/jpeg";
    }
    if (lower.endsWith(".png")) return "image/png";
    if (lower.endsWith(".webp")) return "image/webp";

    return null;
}

private String guessDownloadedMediaName(String url, String mime) {
    String name = "";

    try {
        String path = Uri.parse(url).getPath();
        if (path != null) {
            int slash = path.lastIndexOf('/');
            name = Uri.decode(slash >= 0 ? path.substring(slash + 1) : path);
        }
    } catch (Exception ignored) {
    }

    name = name == null ? "" : name.trim();
    name = name.replaceAll("[\\\\/:*?\"<>|]", "_");

    if (name.isEmpty()) {
        name = "media_" + System.currentTimeMillis();
    }

    if (!name.toLowerCase(Locale.ROOT).contains(".")) {
        String ext = "bin";
        if ("image/gif".equals(mime)) ext = "gif";
        else if ("image/png".equals(mime)) ext = "png";
        else if ("image/jpeg".equals(mime)) ext = "jpg";
        else if ("image/webp".equals(mime)) ext = "webp";
        else if ("video/mp4".equals(mime)) ext = "mp4";
        else if ("video/webm".equals(mime)) ext = "webm";
        else if ("video/quicktime".equals(mime)) ext = "mov";
        else if ("video/3gpp".equals(mime)) ext = "3gp";
        name = name + "." + ext;
    }

    if (name.length() > 70) {
        int dot = name.lastIndexOf('.');
        String ext = dot > 0 ? name.substring(dot) : "";
        name = name.substring(0, 60) + ext;
    }

    return name;
}

private String saveDownloadedMedia(byte[] data, String safeName, String mime) {
    File destination = null;

    try {
        File directory = new File(getFilesDir(), "media_library");

        if (!directory.exists() && !directory.mkdirs()) {
            return null;
        }

        String storedName = System.currentTimeMillis() + "_" + safeName;
        destination = new File(directory, storedName);

        try (FileOutputStream output =
                     new FileOutputStream(destination)) {
            output.write(data);
        }

        JSONArray library;
        try {
            library = new JSONArray(
                    prefs.getString("media_library_items", "[]"));
        } catch (Exception e) {
            library = new JSONArray();
        }

        JSONObject item = new JSONObject();
        item.put("name", safeName);
        item.put("file", storedName);
        item.put("mime", mime == null ? "" : mime);

        library.put(item);

        prefs.edit()
                .putString("media_library_items", library.toString())
                .apply();

        lastImportedFileName = storedName;
        return safeName;
    } catch (Exception e) {
        if (destination != null && destination.exists()) {
            destination.delete();
        }
        return null;
    }
}

private String decodeHtmlText(String raw) {
    if (raw == null) return "";

    try {
        return android.text.Html.fromHtml(raw).toString().trim();
    } catch (Exception e) {
        return raw.trim();
    }
}

private ArrayList<String[]> parseTenorResults(String html) {
    ArrayList<String[]> out = new ArrayList<>();

    if (html == null) return out;

    String[] blocks = html.split("<figure class=\"UniversalGifListItem");

    for (int i = 1; i < blocks.length; i++) {
        String block = blocks[i];
        int blockEnd = block.indexOf("</figure>");
        if (blockEnd > 0) block = block.substring(0, blockEnd);

        String mp4 = "";
        int mp4Tag = block.indexOf("type=\"video/mp4\"");
        if (mp4Tag >= 0) {
            int srcset = block.indexOf("srcset=\"", mp4Tag);
            if (srcset >= 0) {
                int start = srcset + 8;
                int stop = block.indexOf('"', start);
                if (stop > start) {
                    String value = block.substring(start, stop).trim();
                    int space = value.indexOf(' ');
                    if (space > 0) value = value.substring(0, space);
                    if (value.startsWith("http")) mp4 = value;
                }
            }
        }

        String gif = "";
        String alt = "";
        int imgTag = block.indexOf("<img ");

        if (imgTag >= 0) {
            int tagEnd = block.indexOf('>', imgTag);
            String tag = tagEnd > imgTag
                    ? block.substring(imgTag, tagEnd)
                    : block.substring(imgTag);

            int src = tag.indexOf("src=\"");
            if (src >= 0) {
                int start = src + 5;
                int stop = tag.indexOf('"', start);
                if (stop > start) {
                    String value = tag.substring(start, stop);
                    if (value.startsWith("http")) gif = value;
                }
            }

            int altPos = tag.indexOf("alt=\"");
            if (altPos >= 0) {
                int start = altPos + 5;
                int stop = tag.indexOf('"', start);
                if (stop > start) {
                    alt = decodeHtmlText(tag.substring(start, stop));
                }
            }
        }

        if (mp4.isEmpty() && gif.isEmpty()) continue;

        String name = alt.trim();
        if (name.isEmpty()) name = "GIF";
        if (name.length() > 44) name = name.substring(0, 43) + "…";

        out.add(new String[]{name, mp4, gif});
    }

    return out;
}

private void searchTenorMedia(
        String query, LinearLayout results, TextView status) {
    final String q = query == null ? "" : query.trim();

    if (q.isEmpty()) {
        status.setText("Напиши, что искать: кот, смех, танец…");
        return;
    }

    status.setText("⏳ Ищу GIF и видео…");
    results.removeAllViews();

    new Thread(() -> {
        ArrayList<String[]> items = new ArrayList<>();
        String error = null;

        try {
            String slug = Uri.encode(q.replaceAll("\\s+", "-"));
            String url = "https://tenor.com/search/" + slug + "-gifs";

            okhttp3.Request request = new okhttp3.Request.Builder()
                    .url(url)
                    .header("User-Agent", "Mozilla/5.0 (Linux; Android 13)")
                    .build();

            try (okhttp3.Response response =
                         httpClient.newCall(request).execute()) {
                if (response.isSuccessful() && response.body() != null) {
                    items.addAll(parseTenorResults(response.body().string()));
                } else {
                    error = "Tenor ответил " + response.code();
                }
            }
        } catch (Exception e) {
            error = "Нет связи с Tenor: " + e.getMessage();
        }

        final ArrayList<String[]> found = items;
        final String failure = error;

        runOnUiThread(() -> {
            results.removeAllViews();

            if (found.isEmpty()) {
                status.setText(failure != null
                        ? "❌ " + failure
                        : "Ничего не нашлось. Попробуй другой запрос.");
                return;
            }

            status.setText("Найдено: " + found.size()
                    + ". Нажми ⬇ GIF или ⬇ MP4 — файл попадёт в медиатеку.");

            for (String[] item : found) {
                final String name = item[0];
                final String mp4 = item[1];
                final String gif = item[2];

                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(0, dp(4), 0, dp(4));

                TextView titleView = new TextView(this);
                titleView.setText(name);
                titleView.setTextColor(0xFF172033);
                titleView.setTextSize(14);
                titleView.setSingleLine(true);
                titleView.setEllipsize(android.text.TextUtils.TruncateAt.END);
                row.addView(titleView, new LinearLayout.LayoutParams(
                        0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

                if (!gif.isEmpty()) {
                    addMediaActionButton(row, "⬇ GIF", 0xFF087BFF,
                            () -> downloadMediaFromUrl(gif, status, results));
                }
                if (!mp4.isEmpty()) {
                    addMediaActionButton(row, "⬇ MP4", 0xFF008C43,
                            () -> downloadMediaFromUrl(mp4, status, results));
                }

                results.addView(row);
            }
        });
    }).start();
}

private void searchOpenversePhotos(
        String query, LinearLayout results, TextView status) {
    final String q = query == null ? "" : query.trim();

    if (q.isEmpty()) {
        status.setText("Напиши, что искать: кот, природа, город…");
        return;
    }

    status.setText("⏳ Ищу фото…");
    results.removeAllViews();

    new Thread(() -> {
        ArrayList<String[]> items = new ArrayList<>();
        String error = null;

        try {
            String url = "https://api.openverse.org/v1/images/"
                    + "?page_size=20&q=" + Uri.encode(q);

            okhttp3.Request request = new okhttp3.Request.Builder()
                    .url(url)
                    .header("User-Agent", "Mozilla/5.0 (Linux; Android 13)")
                    .build();

            try (okhttp3.Response response =
                         httpClient.newCall(request).execute()) {
                if (response.isSuccessful() && response.body() != null) {
                    JSONObject root = new JSONObject(response.body().string());
                    JSONArray array = root.optJSONArray("results");

                    if (array != null) {
                        for (int i = 0; i < array.length(); i++) {
                            JSONObject item = array.optJSONObject(i);
                            if (item == null) continue;

                            String imageUrl = item.optString("url", "");
                            if (imageUrl.isEmpty()) continue;

                            String title = item.optString("title", "Фото");
                            if (title.trim().isEmpty()) title = "Фото";

                            items.add(new String[]{
                                    title,
                                    imageUrl,
                                    item.optString("creator", ""),
                                    item.optString("license", "")
                            });
                        }
                    }
                } else {
                    error = "Openverse ответил " + response.code();
                }
            }
        } catch (Exception e) {
            error = "Нет связи с Openverse: " + e.getMessage();
        }

        final ArrayList<String[]> found = items;
        final String failure = error;

        runOnUiThread(() -> {
            results.removeAllViews();

            if (found.isEmpty()) {
                status.setText(failure != null
                        ? "❌ " + failure
                        : "Ничего не нашлось. Попробуй другой запрос.");
                return;
            }

            status.setText("Найдено фото: " + found.size()
                    + ". Нажми ⬇ Фото — файл попадёт в медиатеку.");

            for (String[] item : found) {
                final String titleText = item[0];
                final String imageUrl = item[1];
                final String creator = item[2];
                final String license = item[3];

                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(0, dp(4), 0, dp(4));

                String label = titleText;
                if (!creator.trim().isEmpty()) {
                    label += " · " + creator.trim();
                }
                if (!license.trim().isEmpty()) {
                    label += " · " + license.trim().toUpperCase(Locale.ROOT);
                }

                TextView photoView = new TextView(this);
                photoView.setText(label);
                photoView.setTextColor(0xFF172033);
                photoView.setTextSize(14);
                photoView.setSingleLine(true);
                photoView.setEllipsize(android.text.TextUtils.TruncateAt.END);
                row.addView(photoView, new LinearLayout.LayoutParams(
                        0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

                addMediaActionButton(row, "⬇ Фото", 0xFF087BFF,
                        () -> downloadMediaFromUrl(imageUrl, status, results));

                results.addView(row);
            }
        });
    }).start();
}

private android.view.View createMediaPreview(
        String mime, String storedName) {

    File mediaDir = new File(getFilesDir(), "media_library");
    File mediaFile = new File(mediaDir, storedName);

    android.widget.FrameLayout container =
            new android.widget.FrameLayout(this);

    container.setLayoutParams(
            new android.view.ViewGroup.LayoutParams(
                    android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                    500));

    if (!mediaFile.exists()) {
        android.widget.TextView error =
                new android.widget.TextView(this);
        error.setText(MainActivity.this.getString(R.string.s_fayl_ne_nayden));
        error.setGravity(android.view.Gravity.CENTER);
        container.addView(error);
        return container;
    }

    Uri uri = Uri.fromFile(mediaFile);

    if (mime.startsWith("image/")) {
        android.widget.ImageView image =
                new android.widget.ImageView(this);

        android.graphics.Bitmap bitmap =
                decodeSampledBitmap(uri, 1080, 1080);

        if (bitmap != null) {
            image.setImageBitmap(bitmap);
        }

        image.setScaleType(
                android.widget.ImageView.ScaleType.FIT_CENTER);

        container.addView(image,
                new android.widget.FrameLayout.LayoutParams(
                        -1, -1));

    } else if (mime.startsWith("video/")) {
        android.widget.VideoView video =
                new android.widget.VideoView(this);

        container.addView(video,
                new android.widget.FrameLayout.LayoutParams(
                        -1, -1));

        video.setVideoURI(uri);

        android.widget.MediaController controls =
                new android.widget.MediaController(this);
        controls.setAnchorView(video);
        video.setMediaController(controls);

    } else {
        android.widget.TextView info =
                new android.widget.TextView(this);

        info.setText(mime.startsWith("audio/")
                ? "🔊 Аудиофайл"
                : "Предпросмотр недоступен для этого типа файла");

        info.setGravity(android.view.Gravity.CENTER);

        container.addView(info,
                new android.widget.FrameLayout.LayoutParams(
                        -1, -1));
    }

    return container;
}
    private void startOverlay() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M
                && !Settings.canDrawOverlays(this)) {

            new AlertDialog.Builder(this)
                    .setTitle(MainActivity.this.getString(R.string.s_razreshenie))
                    .setMessage("Разреши приложению показывать анимацию "
                            + "поверх других приложений.")
                    .setNegativeButton(MainActivity.this.getString(R.string.s_otmena), null)
                    .setPositiveButton(MainActivity.this.getString(R.string.s_nastroyki), (d, w) -> {
                        Intent intent = new Intent(
                                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                Uri.parse("package:" + getPackageName()));
                        startActivity(intent);
                    })
                    .show();
            return;
        }

        try {
            
Intent intent = new Intent(this, OverlayService.class);
intent.putExtra("overlay_text", "🎁 ТЕСТ ОВЕРЛЕЯ!");

if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
    startForegroundService(intent);
} else {
    startService(intent);
}
            message(MainActivity.this.getString(R.string.s_komanda_animacii_otpravlena));
        } catch (Exception e) {
            message(MainActivity.this.getString(R.string.s_ne_udalos_zapustit_animaciyu));
        }
    }

private void testDonation() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M
            && !Settings.canDrawOverlays(this)) {
        message(MainActivity.this.getString(R.string.s_razreshi_pokaz_poverh_drugih_prilozheniy));
        Intent settingsIntent = new Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:" + getPackageName())
        );
        startActivity(settingsIntent);
        return;
    }

    Intent intent = new Intent(this, OverlayService.class);
    intent.putExtra("test_donation", "yes");

    try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(intent);
        } else {
            startService(intent);
        }
        message(MainActivity.this.getString(R.string.s_zapuschen_test_donata_50));
    } catch (Exception e) {
        message(MainActivity.this.getString(R.string.s_ne_udalos_zapustit_test_donata));
    }
}

    private void createOrder(String service, int amount) {
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(16, 8, 16, 8);

        EditText nameInput = new EditText(this);
        nameInput.setHint(MainActivity.this.getString(R.string.s_tvoy_nik_v_tiktok_ili_telegram));
        form.addView(nameInput);

        EditText detailsInput = new EditText(this);
        detailsInput.setHint(MainActivity.this.getString(R.string.s_opisanie_zakaza));
        detailsInput.setMinLines(2);
        form.addView(detailsInput);

        EditText priceInput = null;

        if (amount == 0) {
            priceInput = new EditText(this);
            priceInput.setHint(MainActivity.this.getString(R.string.s_cena_v_rublyah));
            priceInput.setInputType(2);
            form.addView(priceInput);
        }

        final EditText finalPriceInput = priceInput;

        new AlertDialog.Builder(this)
                .setTitle("Заказ: " + service)
                .setMessage(amount == 0
                        ? "Опиши услугу"
                        : "Стоимость: " + amount + " ₽")
                .setView(form)
                .setNegativeButton(MainActivity.this.getString(R.string.s_otmena), null)
                .setPositiveButton(MainActivity.this.getString(R.string.s_otpravit), (d, w) -> {
                    String name = nameInput.getText().toString().trim();
                    String details = detailsInput.getText()
                            .toString().trim();

                    if (name.isEmpty() || details.isEmpty()) {
                        message(MainActivity.this.getString(R.string.s_ukazhi_nik_i_opisanie_zakaza));
                        return;
                    }

                    int price = amount;

                    if (finalPriceInput != null) {
                        try {
                            price = Integer.parseInt(
                                    finalPriceInput.getText()
                                            .toString().trim());
                        } catch (Exception e) {
                            message(MainActivity.this.getString(R.string.s_ukazhi_korrektnuyu_cenu));
                            return;
                        }

                        if (price < 0) {
                            message(MainActivity.this.getString(R.string.s_cena_ne_mozhet_byt_otricatelnoy));
                            return;
                        }
                    }

                    saveOrder(service, price, name, details);
                    sendOrderToTelegram(service, price, name, details);
                    openTelegram(makeOrderText(
                            service, price, name, details));
                })
                .show();
    }

    private String makeOrderText(
            String service, int price, String client, String details) {

        return "Новый заказ LiveGiftStudio\n\n"
                + "Услуга: " + service + "\n"
                + "Цена: " + price + " ₽\n"
                + "Клиент: " + client + "\n"
                + "Описание: " + details;
    }

    private void sendOrderToTelegram(
            String service, int price, String client, String details) {

        if (ordersKey().isEmpty()) {
            message(MainActivity.this.getString(R.string.s_otpravka_zakaza_na_server_ne_nastroena_v_etoy_sbor));
            return;
        }

        executor.execute(() -> {
            HttpURLConnection connection = null;

            try {
                JSONObject data = new JSONObject();
                data.put("key", ordersKey());
                data.put("service", service);
                data.put("price", price);
                data.put("client", client);
                data.put("description", details);

                connection = (HttpURLConnection)
                        new URL(SERVER_URL).openConnection();

                connection.setRequestMethod("POST");
                connection.setDoOutput(true);
                connection.setConnectTimeout(15000);
                connection.setReadTimeout(20000);
                connection.setRequestProperty(
                        "Content-Type",
                        "application/json; charset=UTF-8");

                byte[] bytes = data.toString()
                        .getBytes(StandardCharsets.UTF_8);

                try (OutputStream output = connection.getOutputStream()) {
                    output.write(bytes);
                }

                int code = connection.getResponseCode();

                runOnUiThread(() -> {
                    if (code >= 200 && code < 300) {
                        message(MainActivity.this.getString(R.string.s_zakaz_otpravlen_na_server));
                    } else {
                        message("Сервер вернул ошибку: " + code);
                    }
                });

            } catch (Exception e) {
                runOnUiThread(() ->
                        message(MainActivity.this.getString(R.string.s_ne_udalos_otpravit_zakaz_na_server)));
            } finally {
                if (connection != null) {
                    connection.disconnect();
                }
            }
        });
    }

    private void openTelegram(String text) {
        try {
            Intent intent = new Intent(Intent.ACTION_SEND);
            intent.setType("text/plain");
            intent.putExtra(Intent.EXTRA_TEXT, text);
            startActivity(Intent.createChooser(
                    intent, "Отправить заказ"));
        } catch (Exception e) {
            message(MainActivity.this.getString(R.string.s_ne_udalos_otkryt_menyu_otpravki));
        }
    }

    private void openLink(String link) {
        try {
            startActivity(new Intent(
                    Intent.ACTION_VIEW, Uri.parse(link)));
        } catch (Exception e) {
            message(MainActivity.this.getString(R.string.s_ne_udalos_otkryt_ssylku));
        }
    }

    private void saveOrder(
            String service, int price, String client, String details) {

        try {
            JSONArray history = new JSONArray(
                    prefs.getString("orders_history", "[]"));

            JSONObject order = new JSONObject();
            order.put("service", service);
            order.put("price", price);
            order.put("client", client);
            order.put("details", details);
            order.put("date", System.currentTimeMillis());

            history.put(order);

            prefs.edit()
                    .putString("orders_history", history.toString())
                    .putInt("orders", prefs.getInt("orders", 0) + 1)
                    .apply();

            loadStats();
            updateStats();
        } catch (Exception e) {
            message(MainActivity.this.getString(R.string.s_ne_udalos_sohranit_zakaz));
        }
    }

    private void showHistory() {
        JSONArray history;

        try {
            history = new JSONArray(
                    prefs.getString("orders_history", "[]"));
        } catch (Exception e) {
            history = new JSONArray();
        }

        StringBuilder text = new StringBuilder();

        for (int i = history.length() - 1; i >= 0; i--) {
            JSONObject item = history.optJSONObject(i);
            if (item == null) {
                continue;
            }

            text.append("Услуга: ")
                    .append(item.optString("service"))
                    .append("\nЦена: ")
                    .append(item.optInt("price"))
                    .append(" ₽\nКлиент: ")
                    .append(item.optString("client"))
                    .append("\nОписание: ")
                    .append(item.optString("details"))
                    .append("\n\n");
        }

        if (text.length() == 0) {
            text.append("Заказов пока нет.");
        }

        new AlertDialog.Builder(this)
                .setTitle(MainActivity.this.getString(R.string.s_istoriya_zakazov))
                .setMessage(text.toString())
                .setPositiveButton(MainActivity.this.getString(R.string.s_zakryt), null)
                .show();
    }

    private void addDonation(String type) {
        EditText input = new EditText(this);
        input.setHint(MainActivity.this.getString(R.string.s_summa_v_rublyah));
        input.setInputType(2);

        new AlertDialog.Builder(this)
                .setTitle(type.equals("gift")
                        ? "Записать подарок" : "Записать донат")
                .setView(input)
                .setNegativeButton(MainActivity.this.getString(R.string.s_otmena), null)
                .setPositiveButton(MainActivity.this.getString(R.string.s_sohranit), (d, w) -> {
                    try {
                        int amount = Integer.parseInt(
                                input.getText().toString().trim());

                        if (amount < 0) {
                            message(MainActivity.this.getString(R.string.s_summa_ne_mozhet_byt_otricatelnoy));
                            return;
                        }

                        if (type.equals("gift")) {
                            gifts++;
                            giftIncome += amount;
                            prefs.edit()
                                    .putInt("gifts", gifts)
                                    .putInt("giftIncome", giftIncome)
                                    .apply();
                        } else {
                            donations++;
                            donationIncome += amount;
                            prefs.edit()
                                    .putInt("donations", donations)
                                    .putInt("donationIncome", donationIncome)
                                    .apply();
                        }

                        updateStats();
                        message(MainActivity.this.getString(R.string.s_statistika_obnovlena));
                    } catch (Exception e) {
                        message(MainActivity.this.getString(R.string.s_vvedi_summu_ciframi));
                    }
                })
                .show();
    }

    private void loadStats() {
        gifts = prefs.getInt("gifts", 0);
        donations = prefs.getInt("donations", 0);
        donationIncome = prefs.getInt("donationIncome", 0);
        giftIncome = prefs.getInt("giftIncome", 0);
        orders = prefs.getInt("orders", 0);
    }

    private void updateStats() {
        if (statsText == null) {
            return;
        }

        statsText.setText(
                "📊 Твоя статистика\n\n"
                        + "🎁 Подарки: " + gifts + "\n"
                        + "💰 Донаты: " + donations + "\n"
                        + "💵 Сумма донатов: " + donationIncome + " ₽\n"
                        + "🎁 Сумма подарков: " + giftIncome + " ₽\n"
                        + "📋 Заказы: " + orders);
    }

    private void showStats() {
        loadStats();

        new AlertDialog.Builder(this)
                .setTitle(MainActivity.this.getString(R.string.s_statistika))
                .setMessage(
                        "🎁 Подарки: " + gifts + "\n"
                                + "💰 Донаты: " + donations + "\n"
                                + "💵 Сумма донатов: "
                                + donationIncome + " ₽\n"
                                + "🎁 Сумма подарков: "
                                + giftIncome + " ₽\n"
                                + "📋 Заказы: " + orders)
                .setPositiveButton(MainActivity.this.getString(R.string.s_zakryt), null)
                .show();
    }

    private void resetStats() {
        new AlertDialog.Builder(this)
                .setTitle(MainActivity.this.getString(R.string.s_sbros_statistiki))
                .setMessage(MainActivity.this.getString(R.string.s_obnulit_podarki_donaty_i_zakazy))
                .setNegativeButton(MainActivity.this.getString(R.string.s_otmena), null)
                .setPositiveButton(MainActivity.this.getString(R.string.s_sbrosit), (d, w) -> {
                    gifts = 0;
                    donations = 0;
                    donationIncome = 0;
                    giftIncome = 0;
                    orders = 0;

                    prefs.edit()
                            .putInt("gifts", 0)
                            .putInt("donations", 0)
                            .putInt("donationIncome", 0)
                            .putInt("giftIncome", 0)
                            .putInt("orders", 0)
                            .putString("orders_history", "[]")
                            .apply();

                    updateStats();
                    message(MainActivity.this.getString(R.string.s_statistika_sbroshena));
                })
                .show();
    }

    
    private void message(String text) {
        // Импорт медиа идёт в фоновом потоке, а Toast можно показывать
        // только из потока с Looper.
        if (android.os.Looper.myLooper()
                == android.os.Looper.getMainLooper()) {
            Toast.makeText(this, text, Toast.LENGTH_LONG).show();
        } else {
            runOnUiThread(() ->
                    Toast.makeText(this, text, Toast.LENGTH_LONG).show());
        }
    }

    private android.graphics.Bitmap decodeSampledBitmap(
            Uri uri, int reqWidth, int reqHeight) {
        try {
            android.graphics.BitmapFactory.Options options =
                    new android.graphics.BitmapFactory.Options();

            options.inJustDecodeBounds = true;

            try (java.io.InputStream input =
                         getContentResolver().openInputStream(uri)) {
                if (input == null) return null;
                android.graphics.BitmapFactory.decodeStream(
                        input, null, options);
            }

            options.inSampleSize = calculateInSampleSize(
                    options.outWidth, options.outHeight,
                    reqWidth, reqHeight);
            options.inJustDecodeBounds = false;

            try (java.io.InputStream input =
                         getContentResolver().openInputStream(uri)) {
                if (input == null) return null;
                return android.graphics.BitmapFactory.decodeStream(
                        input, null, options);
            }
        } catch (Exception e) {
            return null;
        }
    }

    private int calculateInSampleSize(
            int width, int height, int reqWidth, int reqHeight) {
        int sampleSize = 1;

        if (width <= 0 || height <= 0) {
            return sampleSize;
        }

        while (width / (sampleSize * 2) >= reqWidth
                && height / (sampleSize * 2) >= reqHeight) {
            sampleSize *= 2;
        }

        return sampleSize;
    }

    
private String[] getTikTokAccounts() {
    return new String[] {
        prefs.getString("tiktok_account_1", "vinnipyh99"),
        prefs.getString("tiktok_account_2", ""),
        prefs.getString("tiktok_account_3", "")
    };
}


private void showTikTokAccounts() {
    if (isFinishing() || isDestroyed()) return;

    String[] accounts = getTikTokAccounts();
    String active = prefs.getString(
            "active_tiktok_account", "vinnipyh99");

    String[] labels = new String[accounts.length];

    for (int i = 0; i < accounts.length; i++) {
        String nick = accounts[i].isEmpty()
                ? "Не задан"
                : "@" + accounts[i];

        labels[i] = nick
                + (accounts[i].equalsIgnoreCase(active)
                ? "  ✓ АКТИВЕН"
                : "");
    }

    new AlertDialog.Builder(this)
            .setTitle(MainActivity.this.getString(R.string.s_vyberi_aktivnyy_akkaunt))
            .setItems(labels, (dialog, which) -> {

                if (accounts[which].isEmpty()) {
                    editTikTokAccount(which);
                    return;
                }

                new AlertDialog.Builder(this)
                        .setTitle("Аккаунт @" + accounts[which])
                        .setItems(
                                new String[]{
                                        "✅ Сделать активным",
                                        "✏️ Изменить ник",
                                        "🔎 Проверить подключение",
                                        "🔄 Подключить сейчас"
                                },
                                (d, action) -> {

                                    if (action == 0) {
                                        switchServerAccount(accounts[which]);

                                    } else if (action == 1) {
                                        editTikTokAccount(which);

                                    } else if (action == 2) {
                                        checkServerConnection(
                                                accounts[which]);

                                    } else if (action == 3) {
                                        forceReconnectNow();
                                    }
                                }
                        )
                        .setNegativeButton(MainActivity.this.getString(R.string.s_zakryt), null)
                        .show();
            })
            .setNegativeButton(MainActivity.this.getString(R.string.s_zakryt), null)
            .setNeutralButton(MainActivity.this.getString(R.string.s_diagnostika), (d, w) ->
                    showConnectionDiagnostics())
            .show();
}

    // ------------------------------------------------------------------
    // Диагностика соединения: одна кнопка, один экран.
    // Видно, жив ли сокет, в эфире ли TikTok и доходят ли события.
    // ------------------------------------------------------------------
    // ===== ВИДЖЕТЫ ЭФИРА =====

    private void showGoalSettings() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(dp(18), dp(10), dp(18), dp(10));

        EditText titleInput = new EditText(this);
        titleInput.setHint(MainActivity.this.getString(R.string.s_nazvanie_sbora));
        titleInput.setText(prefs.getString(
                "widget_goal_title", "Сбор"));
        layout.addView(titleInput);

        EditText targetInput = new EditText(this);
        targetInput.setHint(MainActivity.this.getString(R.string.s_cel_naprimer_5000));
        targetInput.setInputType(
                android.text.InputType.TYPE_CLASS_NUMBER);
        targetInput.setText(String.valueOf(
                prefs.getInt("widget_goal_target", 1000)));
        layout.addView(targetInput);

        EditText baseInput = new EditText(this);
        baseInput.setHint(MainActivity.this.getString(R.string.s_uzhe_sobrano_do_prilozheniya));
        baseInput.setInputType(
                android.text.InputType.TYPE_CLASS_NUMBER);
        baseInput.setText(String.valueOf(
                prefs.getInt("widget_goal_base", 0)));
        layout.addView(baseInput);

        TextView metricLabel = new TextView(this);
        metricLabel.setText(MainActivity.this.getString(R.string.s_chto_schitaem));
        metricLabel.setPadding(0, dp(10), 0, dp(4));
        layout.addView(metricLabel);

        Spinner metric = new Spinner(this);

        String[] metricNames = {
                "Монеты 🪙",
                "Лайки ❤️",
                "Подарки 🎁",
                "Рубли ₽"
        };

        String[] metricKeys = {"coins", "likes", "gifts", "rub"};

        metric.setAdapter(new ArrayAdapter<>(
                this,
                android.R.layout.simple_spinner_dropdown_item,
                metricNames));

        String currentMetric = prefs.getString(
                "widget_goal_metric", "coins");

        for (int i = 0; i < metricKeys.length; i++) {
            if (metricKeys[i].equals(currentMetric)) {
                metric.setSelection(i);
            }
        }

        layout.addView(metric);

        TextView hint = new TextView(this);
        hint.setText("Прогресс считается сам: из подарков, лайков,"
                + " донатов. Поле «уже собрано» — то, что было"
                + " до запуска приложения.");
        hint.setTextSize(12);
        hint.setPadding(0, dp(12), 0, 0);
        layout.addView(hint);

        new AlertDialog.Builder(this)
                .setTitle(MainActivity.this.getString(R.string.s_cel_sbora))
                .setView(layout)
                .setPositiveButton(MainActivity.this.getString(R.string.s_sohranit), (dialog, which) -> {
                    String title = titleInput.getText()
                            .toString().trim();

                    if (title.isEmpty()) title = "Сбор";

                    int target = parseIntSafe(
                            targetInput.getText().toString(), 1000);
                    int base = parseIntSafe(
                            baseInput.getText().toString(), 0);

                    prefs.edit()
                            .putString("widget_goal_title", title)
                            .putInt("widget_goal_target",
                                    Math.max(1, target))
                            .putInt("widget_goal_base",
                                    Math.max(0, base))
                            .putString("widget_goal_metric",
                                    metricKeys[metric
                                            .getSelectedItemPosition()])
                            .putBoolean("widget_goal_on", true)
                            .putBoolean("widgets_enabled", true)
                            .apply();

                    OverlayService.refreshWidgetsFromPrefs();

                    message(MainActivity.this.getString(R.string.s_cel_sohranena));
                })
                .setNeutralButton(MainActivity.this.getString(R.string.s_sbrosit_progress), (dialog, which) ->
                        resetWidgetStats())
                .setNegativeButton(MainActivity.this.getString(R.string.s_otmena), null)
                .show();
    }

    private boolean sberAccessGranted() {
        String enabled = Settings.Secure.getString(
                getContentResolver(),
                "enabled_notification_listeners");

        return enabled != null && enabled.contains(getPackageName());
    }

    private void openSberAccessSettings() {
        // Сначала пробуем открыть сразу карточку нашего приложения в списке
        // «Доступ к уведомлениям» — так пользователю не нужно искать её самому.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                ComponentName component = new ComponentName(
                        this, SberNotificationListener.class);
                Intent detail = new Intent(
                        Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS);
                detail.putExtra(
                        Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
                        component.flattenToString());
                startActivity(detail);
                return;
            } catch (Exception ignored) {
                // MIUI и некоторые прошивки не поддерживают карточку —
                // откроем общий список ниже.
            }
        }

        try {
            startActivity(new Intent(
                    Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
        } catch (Exception error) {
            message("Не удалось открыть настройки доступа");
        }
    }

    /**
     * Android 13+ запрещает включать «Доступ к уведомлениям» приложениям,
     * установленным не из магазина. Разрешение выдаётся только вручную:
     * страница приложения → ⋮ → «Разрешить ограниченные настройки».
     */
    private void openAppInfo() {
        try {
            startActivity(new Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + getPackageName())));
        } catch (Exception error) {
            message("Не удалось открыть страницу приложения");
        }
    }

    private void testSberDonation() {
        if (!OverlayService.isRunning()) {
            message("Сначала запусти оверлей");
            return;
        }

        boolean sent = OverlayService.handleSberDonation(
                50, "Тест Сбера", "Проверка доната со Сбера");

        message(sent
                ? "Тестовый донат со Сбера отправлен"
                : "Оверлей не отвечает");
    }

    private String buildSberLastInfo() {
        String raw = prefs.getString("sber_last_raw", "");
        long at = prefs.getLong("sber_last_raw_at", 0);
        String result = prefs.getString("sber_last_result", "");

        if (at == 0 && raw.isEmpty()) {
            return "Последний push Сбера: ещё не приходил.";
        }

        StringBuilder info = new StringBuilder();
        info.append("Последний push: ")
                .append(raw.isEmpty() ? "(пустой)" : raw);

        if (!result.isEmpty()) {
            info.append("\nРезультат: ").append(result);
        }

        if (at > 0) {
            info.append("\nКогда: ")
                    .append(ago(System.currentTimeMillis() - at))
                    .append(" назад");
        }

        return info.toString();
    }

    private void showSberSettings() {
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(16), dp(8), dp(16), dp(8));

        boolean granted = sberAccessGranted();

        TextView status = new TextView(this);
        status.setText(granted
                ? "✅ Доступ к уведомлениям включён"
                : "❌ Нет доступа к уведомлениям");
        status.setTextColor(granted ? 0xFF00C853 : 0xFFFF1764);
        status.setPadding(0, 0, 0, dp(8));
        form.addView(status);

        boolean overlayOn = OverlayService.isRunning();

        TextView overlayStatus = new TextView(this);
        overlayStatus.setText(overlayOn
                ? "✅ Оверлей запущен"
                : "❌ Оверлей не запущен — донаты не покажутся");
        overlayStatus.setTextColor(
                overlayOn ? 0xFF00C853 : 0xFFFF1764);
        overlayStatus.setPadding(0, 0, 0, dp(8));
        form.addView(overlayStatus);

        TextView lastPush = new TextView(this);
        lastPush.setText(buildSberLastInfo());
        lastPush.setTextColor(0xFFBEC8F0);
        lastPush.setTextSize(12);
        lastPush.setPadding(0, dp(6), 0, dp(8));
        form.addView(lastPush);

        // Android 13 запрещает включать доступ к уведомлениям для APK,
        // установленных не из магазина. Показываем точный порядок действий.
        if (!granted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            TextView warn = new TextView(this);
            warn.setText("⚠️ Переключатель не включается? Это ограничение "
                    + "Android 13 для приложений не из Play Market."
                    + "\n\n1. Нажми «О приложении» ниже."
                    + "\n2. В правом верхнем углу — ⋮ (три точки)."
                    + "\n3. Выбери «Разрешить ограниченные настройки»."
                    + "\n4. Вернись и включи «Доступ к уведомлениям».");
            warn.setTextColor(0xFFFFB300);
            warn.setTextSize(13);
            warn.setPadding(0, 0, 0, dp(8));
            form.addView(warn);

            Button appInfoButton = new Button(this);
            appInfoButton.setText("1. Открыть «О приложении»");
            appInfoButton.setOnClickListener(v -> openAppInfo());
            form.addView(appInfoButton);

            Button accessButton = new Button(this);
            accessButton.setText("2. Открыть «Доступ к уведомлениям»");
            accessButton.setOnClickListener(v -> openSberAccessSettings());
            form.addView(accessButton);

            TextView recheck = new TextView(this);
            recheck.setText("🔄 Проверить снова");
            recheck.setTextColor(0xFF087BFF);
            recheck.setPadding(0, dp(8), 0, 0);
            recheck.setOnClickListener(v -> {
                if (sberAccessGranted()) {
                    status.setText("✅ Доступ к уведомлениям включён");
                    status.setTextColor(0xFF00C853);
                    message("Доступ к уведомлениям включён");
                } else {
                    message("Доступ пока не включён");
                }
            });
            form.addView(recheck);
        }

        Button inspect = new Button(this);
        inspect.setText("🔍 Показать уведомления Сбера из шторки");
        inspect.setOnClickListener(v -> lastPush.setText(
                SberNotificationListener.inspectActiveNotifications()));
        form.addView(inspect);

        CheckBox enabled = new CheckBox(this);
        enabled.setText("Показывать донаты со Сбера");
        enabled.setChecked(prefs.getBoolean("sber_enabled", true));
        form.addView(enabled);

        CheckBox incomingOnly = new CheckBox(this);
        incomingOnly.setText("Только входящие переводы и пополнения");
        incomingOnly.setChecked(
                prefs.getBoolean("sber_incoming_only", true));
        form.addView(incomingOnly);

        EditText minAmount = new EditText(this);
        minAmount.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        minAmount.setHint("Минимальная сумма, ₽ (0 — любая)");
        minAmount.setSingleLine(true);
        minAmount.setText(String.valueOf(
                prefs.getInt("sber_min_amount", 0)));
        form.addView(minAmount);

        TextView openAccess = new TextView(this);
        openAccess.setText(granted
                ? "⚙️ Настройки доступа к уведомлениям"
                : "🔓 Разрешить доступ к уведомлениям");
        openAccess.setTextColor(0xFF087BFF);
        openAccess.setPadding(0, dp(12), 0, 0);
        openAccess.setOnClickListener(v -> openSberAccessSettings());
        form.addView(openAccess);

        ScrollView scroll = new ScrollView(this);
        scroll.addView(form);

        new AlertDialog.Builder(this)
                .setTitle("🏦 Донаты со СберБанка")
                .setMessage("Приложение читает push СберБанка о поступлении "
                        + "и показывает их как донаты: оверлей, звук, "
                        + "озвучка и сумма в цели сбора."
                        + "\n\nРаботает, пока запущен оверлей."
                        + "\n\nЕсли донаты не приходят: разреши доступ "
                        + "к уведомлениям, включи оверлей и проверь в "
                        + "Сбере, что push показывают текст и сумму "
                        + "(Настройки → Уведомления).")
                .setView(scroll)
                .setPositiveButton("Сохранить", (dialog, which) -> {
                    prefs.edit()
                            .putBoolean("sber_enabled", enabled.isChecked())
                            .putBoolean("sber_incoming_only",
                                    incomingOnly.isChecked())
                            .putInt("sber_min_amount", Math.max(0,
                                    parseIntSafe(
                                            minAmount.getText().toString(), 0)))
                            .apply();

                    if (enabled.isChecked() && !sberAccessGranted()) {
                        message("Не забудь разрешить "
                                + "доступ к уведомлениям");
                        openSberAccessSettings();
                        return;
                    }

                    message("Настройки Сбера сохранены");
                })
                .setNeutralButton("Тест",
                        (dialog, which) -> testSberDonation())
                .setNegativeButton("Закрыть", null)
                .show();
    }

    // === Донатер дня =================================================

    private JSONArray donorLog() {
        try {
            String raw = prefs.getString("donor_log", "");

            if (!raw.isEmpty()) {
                return new JSONArray(raw);
            }
        } catch (Exception ignored) {
        }

        return new JSONArray();
    }

    private JSONObject donorHandles() {
        try {
            String raw = prefs.getString("donor_handles", "");

            if (!raw.isEmpty()) {
                return new JSONObject(raw);
            }
        } catch (Exception ignored) {
        }

        return new JSONObject();
    }

    private String donorHandle(String donor) {
        String clean = donor == null ? "" : donor.trim();

        if (clean.isEmpty()) {
            return "";
        }

        return donorHandles().optString(clean, "");
    }

    private String normalizeHandle(String handle) {
        String clean = handle == null ? "" : handle.trim();

        while (clean.startsWith("@")) {
            clean = clean.substring(1).trim();
        }

        return clean.replace(" ", "");
    }

    // Достаёт @ник из комментария к донату: «спасибо, @ivan_live».
    private String handleFromText(String text) {
        if (text == null || text.isEmpty()) {
            return "";
        }

        java.util.regex.Matcher matcher = java.util.regex.Pattern
                .compile("(?:^|\\s)@([A-Za-z0-9._]{2,30})")
                .matcher(text);

        return matcher.find() ? matcher.group(1) : "";
    }

    private void rememberDonorHandle(String donor, String handle) {
        String cleanDonor = donor == null ? "" : donor.trim();
        String cleanHandle = normalizeHandle(handle);

        if (cleanDonor.isEmpty() || cleanHandle.isEmpty()) {
            return;
        }

        try {
            JSONObject map = donorHandles();
            map.put(cleanDonor, cleanHandle);

            prefs.edit()
                    .putString("donor_handles", map.toString())
                    .apply();
        } catch (Exception ignored) {
        }
    }

    private void copyText(String label, String text) {
        try {
            ClipboardManager clipboard = (ClipboardManager)
                    getSystemService(CLIPBOARD_SERVICE);

            if (clipboard == null) {
                message("Буфер обмена недоступен");
                return;
            }

            clipboard.setPrimaryClip(
                    ClipData.newPlainText(label, text));

            message("Скопировано — вставь в TikTok");
        } catch (Exception error) {
            message("Не удалось скопировать");
        }
    }

    private void openTikTokProfile(String handle) {
        String clean = normalizeHandle(handle);

        if (clean.isEmpty()) {
            message("Сначала укажи @ донатера");
            return;
        }

        try {
            startActivity(new Intent(
                    Intent.ACTION_VIEW,
                    Uri.parse("https://www.tiktok.com/@" + Uri.encode(clean))));
        } catch (Exception error) {
            message("Не удалось открыть профиль @" + clean);
        }
    }

    private void promptDonorHandle(final JSONObject entry) {
        final String donor = entry.optString("donor", "");

        String prefill = donorHandle(donor);

        // Если донатер написал @ в комментарии к DonationAlerts,
        // подставляем его сразу — остаётся только проверить.
        if (prefill.isEmpty()) {
            prefill = handleFromText(entry.optString("text", ""));
        }

        final EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setHint("@ник_в_тиктоке");
        input.setText(prefill);
        input.setSelection(input.getText().length());

        new AlertDialog.Builder(this)
                .setTitle("TikTok-ник"
                        + (donor.isEmpty() ? "" : " · " + donor))
                .setMessage("Из уведомления Сбера ник не приходит — "
                        + "только имя из банка. Впиши @, который донатер "
                        + "оставил в комментарии к переводу. "
                        + "Ник сохранится и подставится в подпись сторис.")
                .setView(input)
                .setPositiveButton("Сохранить", (dialog, which) -> {
                    String handle = normalizeHandle(
                            input.getText().toString());

                    if (handle.isEmpty()) {
                        message("Ник пустой");
                        return;
                    }

                    rememberDonorHandle(donor, handle);
                    message("Ник сохранён: @" + handle);
                })
                .setNeutralButton("Открыть профиль", (dialog, which) ->
                        openTikTokProfile(input.getText().toString()))
                .setNegativeButton("Отмена", null)
                .show();
    }

    private String donorCaption(JSONObject entry) {
        String donor = entry.optString("donor", "");
        String handle = donorHandle(donor);
        String who = handle.isEmpty() ? donor : "@" + handle;

        if (who.isEmpty()) {
            who = "донатер";
        }

        return "💰 " + entry.optLong("rub", 0) + " ₽ · " + who
                + "\n💸 Донатер дня · LiveGiftStudio"
                + "\n#tiktoklive #донат #livegiftstudio";
    }

    private void showDonorActions(final JSONObject entry) {
        final String donor = entry.optString("donor", "");
        final String handle = donorHandle(donor);
        final long rub = entry.optLong("rub", 0);

        String title = "💰 " + rub + " ₽ · "
                + (donor.isEmpty() ? "без имени" : donor);

        String setHandle = handle.isEmpty()
                ? "✏️ Указать @ник донатера"
                : "✏️ Изменить @ник (@" + handle + ")";

        String[] items = {
                setHandle,
                "▶️ Открыть профиль в TikTok",
                "📋 Копировать подпись для сторис",
                "🖼 Как собрать сторис"
        };

        new AlertDialog.Builder(this)
                .setTitle(title)
                .setItems(items, (dialog, which) -> {
                    switch (which) {
                        case 0:
                            promptDonorHandle(entry);
                            break;
                        case 1:
                            openTikTokProfile(handle);
                            break;
                        case 2:
                            copyText("Подпись сторис",
                                    donorCaption(entry));
                            break;
                        default:
                            showStoryKit();
                            break;
                    }
                })
                .setNegativeButton("Закрыть", null)
                .show();
    }

    private void showDonorDay() {
        JSONArray log = donorLog();

        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(16), dp(8), dp(16), dp(8));

        long total = 0;

        for (int i = 0; i < log.length(); i++) {
            JSONObject entry = log.optJSONObject(i);

            if (entry != null) {
                total += entry.optLong("rub", 0);
            }
        }

        TextView summary = new TextView(this);
        summary.setText(log.length() == 0
                ? "Пока пусто. Донаты со Сбера и DonationAlerts "
                        + "записываются сюда сами."
                : "Записей: " + log.length() + " · всего " + total + " ₽");
        summary.setTextColor(0xFF8FE3FF);
        summary.setPadding(0, 0, 0, dp(10));
        form.addView(summary);

        SimpleDateFormat time = new SimpleDateFormat(
                "dd.MM HH:mm", new Locale("ru", "RU"));

        int shown = Math.min(log.length(), 15);

        for (int i = 0; i < shown; i++) {
            final JSONObject entry = log.optJSONObject(i);

            if (entry == null) {
                continue;
            }

            String donor = entry.optString("donor", "");
            String handle = donorHandle(donor);

            String source = "sber".equals(entry.optString("source", ""))
                    ? "🏦 Сбер"
                    : "💰 DonationAlerts";

            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.VERTICAL);
            row.setPadding(dp(12), dp(10), dp(12), dp(10));
            row.setBackgroundColor(0x14141424);

            TextView head = new TextView(this);
            head.setText(entry.optLong("rub", 0) + " ₽  ·  "
                    + (donor.isEmpty() ? "без имени" : donor));
            head.setTextColor(0xFFFFFFFF);
            head.setTextSize(16);
            head.setTypeface(null, Typeface.BOLD);
            row.addView(head);

            TextView details = new TextView(this);
            details.setText(source + " · "
                    + time.format(new Date(entry.optLong("at", 0)))
                    + (handle.isEmpty() ? " · @ не указан" : " · @" + handle));
            details.setTextColor(handle.isEmpty() ? 0xFFFFB900 : 0xFF00D6B7);
            details.setTextSize(12);
            details.setPadding(0, dp(4), 0, 0);
            row.addView(details);

            row.setOnClickListener(v -> showDonorActions(entry));

            LinearLayout.LayoutParams rowParams =
                    new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT);
            rowParams.setMargins(0, 0, 0, dp(8));

            form.addView(row, rowParams);
        }

        ScrollView scroll = new ScrollView(this);
        scroll.addView(form);

        new AlertDialog.Builder(this)
                .setTitle("📸 Донатер дня")
                .setView(scroll)
                .setPositiveButton("Подписи",
                        (dialog, which) -> showStoryCaptions())
                .setNeutralButton("Очистить", (dialog, which) -> {
                    prefs.edit()
                            .putString("donor_log", "[]")
                            .apply();

                    message("Журнал донатов очищен");
                })
                .setNegativeButton("Закрыть", null)
                .show();
    }

    private void showStoryCaptions() {
        JSONArray log = donorLog();
        JSONObject last = log.optJSONObject(0);

        long rub = last == null ? 0 : last.optLong("rub", 0);
        String donor = last == null ? "" : last.optString("donor", "");
        String handle = donorHandle(donor);
        String who = handle.isEmpty() ? donor : "@" + handle;

        if (who.isEmpty()) {
            who = "донатер";
        }

        final String[] captions = {
                "💰 " + rub + " ₽ · " + who
                        + "\n💸 Донатер дня · LiveGiftStudio"
                        + "\n#tiktoklive #донат #livegiftstudio",
                "Он поддержал эфир — и попал в мою историю 😈"
                        + "\n💰 " + rub + " ₽ · " + who
                        + "\n#tiktoklive #донатердня",
                "Спасибо за донат! 💸 " + rub + " ₽ · " + who
                        + "\nСмотри эфир → #livegiftstudio"
        };

        String[] items = last == null
                ? new String[]{"Нет донатов — сначала дождись перевода"}
                : new String[]{
                        "1 · Сумма и ник + хештеги",
                        "2 · «Попал в историю»",
                        "3 · «Спасибо за донат»"
                };

        new AlertDialog.Builder(this)
                .setTitle("🎬 Подпись для сторис")
                .setMessage(last == null
                        ? "Журнал пуст."
                        : "Готовые подписи под последний донат: "
                                + rub + " ₽ · " + who)
                .setItems(items, (dialog, which) -> {
                    if (last == null) {
                        message("Пока нечего копировать");
                        return;
                    }

                    copyText("Подпись сторис", captions[which]);
                })
                .setNeutralButton("Как собрать",
                        (dialog, which) -> showStoryKit())
                .setNegativeButton("Закрыть", null)
                .show();
    }

    private void showStoryKit() {
        new AlertDialog.Builder(this)
                .setTitle("🖼 Сторис из видео донатера")
                .setMessage("Рамка: Pictures/LiveGiftStudio/story-frame.png"
                        + "\n1080×1920, центр прозрачный — под ним видео."
                        + "\n\n1. Запиши 4–6 сек со страницы донатера "
                        + "(запись экрана)."
                        + "\n2. CapCut → 9:16: клип снизу, рамка сверху "
                        + "точка в точку."
                        + "\n3. Сверху сумма, снизу @ник, звук sfx_coin "
                        + "или sfx_tada."
                        + "\n4. Экспорт 1080×1920 → TikTok → Story."
                        + "\n\nТекст держи между 250 и 1849 px — "
                        + "ниже кнопки TikTok."
                        + "\n\nНик бери из комментария к переводу: "
                        + "в донате нажми «Указать @ник».")
                .setPositiveButton("Ок", null)
                .setNeutralButton("Подписи",
                        (dialog, which) -> showStoryCaptions())
                .show();
    }

    private void showLikesSettings() {
        int total = prefs.getInt("stats_like_total", 0);

        String top = formatUsersList(
                prefs.getString("stats_like_users", "{}"),
                5, " ❤️");

        boolean on = prefs.getBoolean("widget_likes_on", true);
        int limit = prefs.getInt("widget_likes_top", 5);

        new AlertDialog.Builder(this)
                .setTitle(MainActivity.this.getString(R.string.s_top_po_laykam))
                .setMessage("Всего лайков: " + total
                        + "\n\nТоп зрителей:\n" + top)
                .setPositiveButton(on ? "Скрыть" : "Показать",
                        (dialog, which) -> {
                            boolean next = !prefs.getBoolean(
                                    "widget_likes_on", true);

                            prefs.edit()
                                    .putBoolean("widget_likes_on", next)
                                    .putBoolean("widgets_enabled", true)
                                    .apply();

                            OverlayService.refreshWidgetsFromPrefs();

                            message(next
                                    ? "Лайки включены"
                                    : "Лайки скрыты");
                        })
                .setNeutralButton("Мест: " + limit,
                        (dialog, which) -> {
                            int next = limit == 3
                                    ? 5
                                    : (limit == 5 ? 10 : 3);

                            prefs.edit()
                                    .putInt("widget_likes_top", next)
                                    .apply();

                            OverlayService.refreshWidgetsFromPrefs();

                            message("Показываю " + next + " мест");
                        })
                .setNegativeButton(MainActivity.this.getString(R.string.s_sbrosit), (dialog, which) -> {
                    prefs.edit()
                            .putInt("stats_like_total", 0)
                            .putString("stats_like_users", "{}")
                            .apply();

                    OverlayService.refreshWidgetsFromPrefs();

                    message(MainActivity.this.getString(R.string.s_schetchiki_laykov_sbrosheny));
                })
                .show();
    }

    private void showTopGiftSettings() {
        int coins = prefs.getInt("stats_gift_coins", 0);
        int count = prefs.getInt("stats_gift_count", 0);
        int limit = prefs.getInt("widget_top_limit", 3);

        String top = formatUsersList(
                prefs.getString("stats_gift_users", "{}"),
                10, " 🪙");

        boolean on = prefs.getBoolean("widget_top_on", true);

        new AlertDialog.Builder(this)
                .setTitle(MainActivity.this.getString(R.string.s_top_po_podarkam))
                .setMessage("Подарено монет: " + coins
                        + "\nПодарков: " + count
                        + "\n\nКто сколько:\n" + top)
                .setPositiveButton(on ? "Скрыть" : "Показать",
                        (dialog, which) -> {
                            boolean next = !prefs.getBoolean(
                                    "widget_top_on", true);

                            prefs.edit()
                                    .putBoolean("widget_top_on", next)
                                    .putBoolean("widgets_enabled", true)
                                    .apply();

                            OverlayService.refreshWidgetsFromPrefs();

                            message(next
                                    ? "Топ подарков включён"
                                    : "Топ подарков скрыт");
                        })
                .setNeutralButton("Мест: " + limit,
                        (dialog, which) -> {
                            int next = limit == 3
                                    ? 5
                                    : (limit == 5 ? 10 : 3);

                            prefs.edit()
                                    .putInt("widget_top_limit", next)
                                    .apply();

                            OverlayService.refreshWidgetsFromPrefs();

                            message("Показываю " + next + " мест");
                        })
                .setNegativeButton(MainActivity.this.getString(R.string.s_sbrosit), (dialog, which) -> {
                    prefs.edit()
                            .putInt("stats_gift_coins", 0)
                            .putInt("stats_gift_count", 0)
                            .putString("stats_gift_users", "{}")
                            .apply();

                    OverlayService.refreshWidgetsFromPrefs();

                    message(MainActivity.this.getString(R.string.s_top_podarkov_sbroshen));
                })
                .show();
    }

    private void toggleWidgets() {
        boolean enabled = !prefs.getBoolean(
                "widgets_enabled", false);

        prefs.edit()
                .putBoolean("widgets_enabled", enabled)
                .apply();

        OverlayService.refreshWidgetsFromPrefs();

        message(enabled
                ? "Виджеты включены"
                : "Виджеты скрыты");
    }

    private void toggleWidgetEdit() {
        boolean edit = !prefs.getBoolean("widgets_edit", false);

        prefs.edit()
                .putBoolean("widgets_edit", edit)
                .putBoolean("widgets_enabled", true)
                .apply();

        OverlayService.refreshWidgetsFromPrefs();

        message(edit
                ? "Каждый виджет двигается отдельно, размер — двумя пальцами"
                : "Виджеты закреплены на месте");
    }

    private void resetWidgetPosition() {
        SharedPreferences.Editor editor = prefs.edit();

        for (String key : new String[]{"goal", "likes", "top"}) {
            editor.remove(key + "_x");
            editor.remove(key + "_y");
            editor.remove(key + "_scale");
        }

        editor.apply();

        OverlayService.refreshWidgetsFromPrefs();

        message(MainActivity.this.getString(R.string.s_vidzhety_vernulis_na_mesto_razmer_obychnyy));
    }

    private void resetWidgetStats() {
        new AlertDialog.Builder(this)
                .setTitle(MainActivity.this.getString(R.string.s_sbrosit_statistiku))
                .setMessage("Обнулить лайки, монеты подарков и донаты?"
                        + "\nНастройки цели останутся.")
                .setPositiveButton(MainActivity.this.getString(R.string.s_sbrosit), (dialog, which) -> {
                    prefs.edit()
                            .putInt("stats_like_total", 0)
                            .putString("stats_like_users", "{}")
                            .putInt("stats_gift_coins", 0)
                            .putInt("stats_gift_count", 0)
                            .putString("stats_gift_users", "{}")
                            .putString("stats_user_avatars", "{}")
                            .putInt("stats_donation_rub", 0)
                            .putInt("widget_goal_base", 0)
                            .apply();

                    OverlayService.refreshWidgetsFromPrefs();

                    message(MainActivity.this.getString(R.string.s_statistika_sbroshena));
                })
                .setNegativeButton(MainActivity.this.getString(R.string.s_otmena), null)
                .show();
    }

    private void testWidgets() {
        message(MainActivity.this.getString(R.string.s_otpravlyayu_testovye_layki_i_podarok));

        executor.execute(() -> {
            sendTestRequest("test-like?count=50&username=ТестЛайк");
            sendTestRequest("test-like?count=30&username=ВторойЗритель");
            sendTestRequest("test-gift");
        });
    }

    private void sendTestRequest(String path) {
        try {
            okhttp3.Request request = new okhttp3.Request.Builder()
                    .url("https://livegiftstudio.onrender.com/" + path)
                    .header("x-switch-key", switchKey())
                    .build();

            try (okhttp3.Response response =
                         httpClient.newCall(request).execute()) {
                response.close();
            }
        } catch (Exception error) {
            runOnUiThread(() -> message(
                    "Тест не отправлен: " + error.getMessage()));
        }
    }

    private String formatUsersList(
            String json, int limit, String suffix) {
        try {
            JSONObject users = new JSONObject(json);

            List<String[]> rows = new ArrayList<>();
            java.util.Iterator<String> keys = users.keys();

            while (keys.hasNext()) {
                String name = keys.next();

                rows.add(new String[]{
                        name,
                        String.valueOf(users.optInt(name, 0))
                });
            }

            Collections.sort(rows, (first, second) -> Integer.compare(
                    Integer.parseInt(second[1]),
                    Integer.parseInt(first[1])));

            StringBuilder out = new StringBuilder();

            for (int i = 0; i < rows.size() && i < limit; i++) {
                out.append(i + 1)
                        .append(". @")
                        .append(rows.get(i)[0])
                        .append(" — ")
                        .append(rows.get(i)[1])
                        .append(suffix)
                        .append('\n');
            }

            if (rows.isEmpty()) {
                out.append("пока пусто\n");
            }

            return out.toString().trim();
        } catch (Exception error) {
            return "пока пусто";
        }
    }

    private int parseIntSafe(String value, int fallback) {
        try {
            return Integer.parseInt(value.trim());
        } catch (Exception error) {
            return fallback;
        }
    }

    private void showConnectionDiagnostics() {
        if (isFinishing() || isDestroyed()) return;

        message(MainActivity.this.getString(R.string.s_proveryayu_soedinenie));

        executor.execute(() -> {
            String report;

            try {
                report = buildDiagnosticsReport();
            } catch (Exception error) {
                report = "Не удалось собрать отчёт: " + error;
            }

            final String text = report;

            runOnUiThread(() -> {
                if (!isFinishing() && !isDestroyed()) {
                    showDiagnosticsDialog(text);
                }
            });
        });
    }

    private String buildDiagnosticsReport() {
        StringBuilder out = new StringBuilder();
        long now = System.currentTimeMillis();

        out.append("ПРИЛОЖЕНИЕ\n");

        boolean serviceAlive = OverlayService.serviceStartedAt > 0;

        out.append("Сервис: ")
                .append(serviceAlive ? "✅ запущен" : "❌ не запущен")
                .append('\n');

        if (serviceAlive) {
            out.append("Работает: ")
                    .append(ago(now - OverlayService.serviceStartedAt))
                    .append('\n');
        }

        out.append("Сокет: ")
                .append(OverlayService.wsConnected
                        ? "✅ подключён"
                        : "❌ нет связи")
                .append('\n');

        if (!OverlayService.lastSocketError.isEmpty()) {
            out.append("Ошибка: ")
                    .append(OverlayService.lastSocketError)
                    .append('\n');
        }

        out.append("Последнее событие: ");

        if (OverlayService.lastEventAt == 0) {
            out.append("не приходило\n");
        } else {
            out.append(OverlayService.lastEventType)
                    .append(" (")
                    .append(ago(now - OverlayService.lastEventAt))
                    .append(" назад)\n");
        }

        out.append("Резервный опрос донатов: ")
                .append(OverlayService.donationFailoverActive
                        ? "✅ активен (WS молчит)"
                        : "выключен (WS работает)")
                .append('\n');

        if (!OverlayService.lastDonationPollError.isEmpty()) {
            out.append("Ошибка опроса: ")
                    .append(OverlayService.lastDonationPollError)
                    .append('\n');
        }

        if (OverlayService.lastDonationPollAt > 0) {
            out.append("Последний опрос: ")
                    .append(ago(now - OverlayService.lastDonationPollAt))
                    .append(" назад\n");
        }

        out.append("\nОЗВУЧКА\n");

        out.append("Движок TTS: ")
                .append(OverlayService.ttsReady
                        ? "✅ готов"
                        : "❌ не готов")
                .append('\n');

        out.append("Озвучка чата: ")
                .append(OverlayService.chatSpeechEnabled
                        ? "включена"
                        : "❌ выключена (включи обратно в "
                        + "«🎙️ Настроить голос и озвучку»)")
                .append('\n');

        long mutedLeft = OverlayService.ttsMutedUntil - now;

        if (mutedLeft > 0) {
            out.append("Пауза TTS: ещё ")
                    .append((mutedLeft + 59999) / 60000)
                    .append(" мин\n");
        }

        out.append("Фраз в очереди: ")
                .append(OverlayService.pendingSpeechCount())
                .append(" из 3\n");

        if (!OverlayService.ttsReady) {
            out.append("Подсказка: проверь в настройках телефона ")
                    .append("«Синтез речи» и наличие русского голоса. ")
                    .append("Если голос есть — сервис повторит запуск ")
                    .append("сам в течение минуты.\n");
        }

        out.append("\nСЕРВЕР\n");

        try {
            okhttp3.Request request = new okhttp3.Request.Builder()
                    .url("https://livegiftstudio.onrender.com/health")
                    .build();

            okhttp3.Response response =
                    httpClient.newCall(request).execute();

            int code = response.code();

            if (code == 502 || code == 503) {
                out.append("Ответ: HTTP ").append(code).append('\n')
                        .append("Подсказка: Render просыпается или ")
                        .append("перезапускается. Подожди 30–60 с ")
                        .append("и открой диагностику снова.\n");
                response.close();
                return out.toString();
            }

            if (code != 200) {
                out.append("Ответ: HTTP ").append(code).append('\n');
                response.close();
                return out.toString();
            }

            JSONObject json;

            try (okhttp3.ResponseBody body = response.body()) {
                json = new JSONObject(
                        body == null ? "{}" : body.string());
            }

            JSONObject tiktok = json.optJSONObject("tiktok");
            JSONObject events = json.optJSONObject("events");

            out.append("Доступен: ✅, работает ")
                    .append(json.optInt("uptimeSeconds") / 60)
                    .append(" мин\n");

            if (tiktok != null) {
                out.append("TikTok @")
                        .append(tiktok.optString("username"))
                        .append(": ")
                        .append(tiktok.optBoolean("connected")
                                ? "✅ в эфире"
                                : "❌ не в эфире")
                        .append('\n');

                String serverError = tiktok.optString("lastError", "");

                if (!serverError.isEmpty()) {
                    out.append("Ошибка TikTok: ")
                            .append(explainTikTokError(serverError))
                            .append('\n');
                }

                if (!tiktok.optBoolean("connected")) {
                    out.append("Подсказка: TikTok отдаёт подарки только")
                            .append(" когда эфир уже идёт. Включите")
                            .append(" прямой эфир в приложении TikTok,")
                            .append(" затем нажмите «🔄 Подключить")
                            .append(" сейчас» в меню аккаунта.\n");
                }

                JSONObject lastSwitch = tiktok.optJSONObject("lastSwitch");

                if (lastSwitch != null) {
                    out.append("Переключение: ")
                            .append(lastSwitch.optString("from"))
                            .append(" → ")
                            .append(lastSwitch.optString("to"))
                            .append(" (")
                            .append(lastSwitch.optString("via"))
                            .append(", ")
                            .append(lastSwitch.optString("at"))
                            .append(")\n");
                }

                if (tiktok.optBoolean("connecting")) {
                    out.append("Сейчас подключается…\n");
                }

                if (!tiktok.optBoolean("apiKey", true)) {
                    out.append("Ключ EulerStream: ❌ не задан\n");
                }

                String limitedUntil =
                        tiktok.optString("rateLimitedUntil", "");

                if (!limitedUntil.isEmpty()
                        && !"null".equals(limitedUntil)) {
                    out.append("Пауза после лимита до: ")
                            .append(limitedUntil)
                            .append('\n');
                }
            }

            out.append("Клиентов на сервере: ")
                    .append(json.optInt("websocketClients"))
                    .append('\n');

            if (events != null) {
                String lastAt = events.optString("lastAt", "");

                out.append("Событий передано: ")
                        .append(events.optInt("forwarded"))
                        .append('\n');

                out.append("Последнее на сервере: ")
                        .append(lastAt.isEmpty()
                                ? "не было"
                                : events.optString("lastType")
                                        + " в " + lastAt)
                        .append('\n');
            }
        } catch (Exception error) {
            out.append("❌ Нет связи с сервером\n")
                    .append(String.valueOf(error))
                    .append('\n');
        }

        return out.toString();
    }

    private String explainTikTokError(String raw) {
        String lower = raw.toLowerCase();

        if (lower.contains("isn't online")
                || lower.contains("is not online")
                || lower.contains("not online")) {
            return "аккаунт сейчас не в эфире ("
                    + raw + ")";
        }

        if (lower.contains("stream ended")) {
            return "эфир закончился или ещё не начался ("
                    + raw + ")";
        }

        if (lower.contains("rate limit")
                || lower.contains("too many")
                || lower.contains("429")) {
            return "лимит запросов к TikTok, нужна пауза ("
                    + raw + ")";
        }

        if (lower.contains("sign")
                || lower.contains("api key")
                || lower.contains("euler")) {
            return "проблема с ключом EulerStream ("
                    + raw + ")";
        }

        return raw;
    }

    private String readStream(java.io.InputStream stream) throws Exception {
        StringBuilder body = new StringBuilder();

        try (java.io.BufferedReader reader =
                     new java.io.BufferedReader(
                             new java.io.InputStreamReader(
                                     stream, StandardCharsets.UTF_8))) {
            String line;

            while ((line = reader.readLine()) != null) {
                body.append(line);
            }
        }

        return body.toString();
    }

    private String ago(long millis) {
        long seconds = Math.max(0, millis / 1000);

        if (seconds < 60) {
            return seconds + " с";
        }

        long minutes = seconds / 60;

        if (minutes < 60) {
            return minutes + " мин";
        }

        return (minutes / 60) + " ч " + (minutes % 60) + " мин";
    }

    private void showDiagnosticsDialog(String report) {
        if (isFinishing() || isDestroyed()) return;

        TextView view = new TextView(this);
        view.setText(report);
        view.setTextSize(12);
        view.setTextColor(0xFF1A2233);
        view.setTypeface(Typeface.MONOSPACE);
        view.setTextIsSelectable(true);
        view.setPadding(dp(16), dp(12), dp(16), dp(12));

        ScrollView scroll = new ScrollView(this);
        scroll.addView(view);

        new AlertDialog.Builder(this)
                .setTitle(MainActivity.this.getString(R.string.s_diagnostika_soedineniya))
                .setView(scroll)
                .setPositiveButton(MainActivity.this.getString(R.string.s_obnovit), (d, w) ->
                        showConnectionDiagnostics())
                .setNeutralButton(MainActivity.this.getString(R.string.s_test_podarka), (d, w) ->
                        sendTestGift())
                .setNegativeButton(MainActivity.this.getString(R.string.s_zakryt), null)
                .show();
    }

    private void sendTestGift() {
        executor.execute(() -> {
            HttpURLConnection connection = null;

            try {
                connection = (HttpURLConnection) new URL(
                        "https://livegiftstudio.onrender.com/test-gift")
                        .openConnection();
                connection.setRequestProperty(
                        "x-switch-key", switchKey());
                connection.setConnectTimeout(20000);
                connection.setReadTimeout(20000);

                int code = connection.getResponseCode();

                runOnUiThread(() -> message(code == 200
                        ? "Тестовый подарок отправлен — жди анимацию"
                        : "Сервер ответил: " + code));
            } catch (Exception error) {
                runOnUiThread(() ->
                        message(MainActivity.this.getString(R.string.s_ne_udalos_otpravit_test)));
            } finally {
                if (connection != null) {
                    connection.disconnect();
                }
            }
        });
    }

private void editTikTokAccount(int index) {
    EditText input = new EditText(this);
    input.setSingleLine(true);
    input.setHint(MainActivity.this.getString(R.string.s_nik_bez));
    input.setText(getTikTokAccounts()[index]);

    new AlertDialog.Builder(this)
            .setTitle("Аккаунт " + (index + 1))
            .setView(input)
            .setNegativeButton(MainActivity.this.getString(R.string.s_otmena), null)
            .setPositiveButton(MainActivity.this.getString(R.string.s_sohranit), (dialog, which) -> {
                String username = input.getText().toString()
                        .trim().replace("@", "");

                if (username.isEmpty()) {
                    message(MainActivity.this.getString(R.string.s_vvedi_nik_tiktok));
                    return;
                }

                prefs.edit()
                        .putString("tiktok_account_" + (index + 1), username)
                        .apply();

                message("Аккаунт @" + username + " сохранён");
                showTikTokAccounts();
            })
            .show();
}
private void switchServerAccount(String rawUsername) {
    String username = String.valueOf(
            rawUsername == null ? "" : rawUsername)
            .trim()
            .replaceFirst("^@", "");

    // Сервер принимает только такие ники. Показываем ошибку сразу,
    // а не после двух минут тишины с «Переключаю…» на экране.
    if (!username.matches("[a-zA-Z0-9._]{2,24}")) {
        showSwitchError("Некорректный ник: @" + username
                + "\nРазрешены латиница, цифры, точка и _ (2–24 символа).");
        return;
    }

    lastSwitchUsername = username;

    message("Переключаю сервер на @" + username + "…");

    switchExecutor.execute(() -> {
        // Render на бесплатном тарифе засыпает после ~15 минут тишины.
        // Пока /health не ответил 200, любой запрос возвращает 502/503.
        // Будим сервер сами и только потом переключаем аккаунт.
        if (!wakeServer(150000)) {
            final String reason = "Сервер Render не проснулся за 2,5 минуты "
                    + "(HTTP 503). Это не ошибка приложения. "
                    + "Подожди минуту и нажми «Повторить».";

            runOnUiThread(() -> {
                if (!isFinishing() && !isDestroyed()) {
                    showSwitchError(reason);
                }
            });
            return;
        }

        // 1. Через уже открытый сокет, если он реально подключён.
        long startedAt = System.currentTimeMillis();

        if (OverlayService.sendAccountSwitch(username, switchKey())) {
            while (System.currentTimeMillis() - startedAt < 7000) {
                if (OverlayService.switchResultAt >= startedAt) {
                    if (OverlayService.switchResultOk) {
                        applyActiveAccount(username);
                        return;
                    }

                    break;
                }

                try {
                    Thread.sleep(250);
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
        }

        // 2. Сокет молчит — идём обычным HTTP. Холодный Render может
        // ответить 502/503 ещё пару раз, поэтому не сдаёмся после первой.
        String error = null;

        for (int attempt = 0; attempt < 3; attempt++) {
            error = trySwitchAccount(username);

            if (error == null) {
                applyActiveAccount(username);
                return;
            }

            if (attempt < 2) {
                boolean waking = error.contains("502")
                        || error.contains("503")
                        || error.contains("429");

                try {
                    Thread.sleep(waking ? 15000L : 3000L);
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
        }

        final String reason = error;

        runOnUiThread(() -> {
            if (!isFinishing() && !isDestroyed()) {
                showSwitchError(reason);
            }
        });
    });
}

/**
 * Будит Render и ждёт, пока /health вернёт 200.
 * Возвращает true, если сервер готов принимать запросы.
 */
private boolean wakeServer(long budgetMs) {
    final String healthUrl =
            "https://livegiftstudio.onrender.com/health";
    long deadline = System.currentTimeMillis() + budgetMs;
    int attempt = 0;

    while (System.currentTimeMillis() < deadline) {
        attempt++;
        HttpURLConnection connection = null;

        try {
            connection = (HttpURLConnection)
                    new URL(healthUrl).openConnection();
            connection.setRequestMethod("GET");
            connection.setConnectTimeout(45000);
            connection.setReadTimeout(45000);
            connection.setRequestProperty(
                    "User-Agent", "LiveGiftStudio-Android");

            if (connection.getResponseCode() == 200) {
                return true;
            }
        } catch (Exception ignored) {
            // Спит, стартует, нет сети — просто пробуем ещё раз.
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }

        long left = deadline - System.currentTimeMillis();
        if (left <= 0) break;

        try {
            Thread.sleep(Math.min(10000L, left));
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    return false;
}

private void showSwitchError(String reason) {
    if (isFinishing() || isDestroyed()) return;

    final String text = String.valueOf(reason);
    String lower = text.toLowerCase(Locale.ROOT);

    // 502/503 — Render спит или перезапускается. Это не настройки
    // и не ключ, поэтому предлагаем просто повторить.
    if (text.contains("502") || text.contains("503")) {
        new AlertDialog.Builder(this)
                .setTitle("Render просыпается")
                .setMessage("Сервер LiveGiftStudio на бесплатном тарифе "
                        + "засыпает без запросов. Сейчас он поднимается "
                        + "и отвечает HTTP 503.\n\n"
                        + "Подожди 1–2 минуты и нажми «Повторить» — "
                        + "данные и ключи при этом не теряются.\n\n"
                        + "Ответ сервера: " + text)
                .setPositiveButton("Повторить", (dialog, which) -> {
                    if (!lastSwitchUsername.isEmpty()) {
                        switchServerAccount(lastSwitchUsername);
                    } else {
                        forceReconnectNow();
                    }
                })
                .setNegativeButton("Закрыть", null)
                .show();
        return;
    }

    // 429 — лимит запросов TikTok/EulerStream. Частые переподключения
    // только продлевают паузу, поэтому просим подождать.
    if (text.contains("429")
            || lower.contains("rate limit")
            || lower.contains("too many")) {
        new AlertDialog.Builder(this)
                .setTitle("Лимит запросов")
                .setMessage("TikTok ограничил частоту подключений (HTTP 429). "
                        + "Обычно пауза длится до 30 минут.\n\n"
                        + "Не нажимай «Подключить сейчас» и «Сделать "
                        + "активным» много раз подряд — от этого лимит "
                        + "только продлевается. Подожди и попробуй снова.\n\n"
                        + "Ответ сервера: " + text)
                .setPositiveButton("Понятно", null)
                .show();
        return;
    }

    // 404 — на сервере старая версия, где нет команды переподключения.
    if (text.contains("404")) {
        new AlertDialog.Builder(this)
                .setTitle("Сервер не знает команду")
                .setMessage("Сервер LiveGiftStudio ещё на старой версии "
                        + "и не поддерживает эту команду (HTTP 404).\n\n"
                        + "Открой список аккаунтов и нажми «Сделать "
                        + "активным» на нужном нике — это работает и на "
                        + "старом сервере.\n\n"
                        + "Ответ сервера: " + text)
                .setPositiveButton("Понятно", null)
                .show();
        return;
    }

    // 403/«Invalid switch key» — сервер ещё на старой версии и требует
    // ключ, которого нет в приложении. Объясняем два выхода, а не
    // показываем сухой «код 403».
    boolean keyProblem = text.contains("403")
            || text.contains("Invalid switch key")
            || text.contains("ключ");

    if (!keyProblem) {
        new AlertDialog.Builder(this)
                .setTitle("Не удалось переключить аккаунт")
                .setMessage(text)
                .setPositiveButton("Понятно", null)
                .show();
        return;
    }

    new AlertDialog.Builder(this)
            .setTitle("Сервер не принял ключ")
            .setMessage("Сервер LiveGiftStudio ещё на старой версии "
                    + "и требует ключ переключения.\n\n"
                    + "Вариант 1 (проще): в Render открой сервис "
                    + "livegiftstudio → Manual Deploy → "
                    + "Deploy latest commit. После обновления ключ "
                    + "больше не нужен.\n\n"
                    + "Вариант 2: Render → Environment → "
                    + "ACCOUNT_SWITCH_KEY — скопируй значение и вставь "
                    + "его в «🔐 Ключи доступа».\n\n"
                    + "Ответ сервера: " + text)
            .setPositiveButton("Ввести ключ",
                    (dialog, which) -> showServerKeysDialog())
            .setNeutralButton("Открыть Render",
                    (dialog, which) -> openUrl(
                            "https://dashboard.render.com"))
            .setNegativeButton("Закрыть", null)
            .show();
}

private void openUrl(String url) {
    try {
        startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
    } catch (Exception error) {
        message("Не удалось открыть ссылку");
    }
}

private void forceReconnectNow() {
    message(MainActivity.this.getString(R.string.s_proshu_server_podklyuchitsya_zanovo));

    executor.execute(() -> {
        // Сначала будим Render: на спящем инстансе сокет не откроется.
        if (!wakeServer(150000)) {
            final String reason = "Сервер Render не проснулся за 2,5 минуты "
                    + "(HTTP 503). Подожди минуту и нажми «Подключить сейчас» ещё раз.";

            runOnUiThread(() -> {
                if (!isFinishing() && !isDestroyed()) {
                    showSwitchError(reason);
                }
            });
            return;
        }

        long startedAt = System.currentTimeMillis();
        boolean answered = false;

        if (OverlayService.sendReconnectRequest(switchKey())) {
            while (System.currentTimeMillis() - startedAt < 8000) {
                if (OverlayService.switchResultAt >= startedAt) {
                    answered = true;
                    break;
                }

                try {
                    Thread.sleep(300);
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
        }

        if (!answered) {
            // Старый сервер не знает /reconnect (отвечает 404), но
            // /switch-account у него есть. Поэтому «Подключить сейчас»
            // сначала пробует переключиться на уже активный ник.
            String current = prefs.getString(
                    "active_tiktok_account", "");

            if (current == null || current.trim().isEmpty()) {
                current = prefs.getString("tiktok_username", "");
            }

            String error;

            if (current != null && !current.trim().isEmpty()) {
                error = trySwitchAccount(current.trim());
            } else {
                error = tryReconnect();
            }

            if (error != null) {
                final String reason = error;

                runOnUiThread(() -> {
                    if (!isFinishing() && !isDestroyed()) {
                        showSwitchError(reason);
                    }
                });
                return;
            }
        }

        runOnUiThread(() -> {
            message(MainActivity.this.getString(R.string.s_server_podklyuchaetsya_k_tiktok_zanovo));

            executor.execute(() -> {
                try {
                    Thread.sleep(6000);
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                    return;
                }

                runOnUiThread(() -> showConnectionDiagnostics());
            });
        });
    });
}

private String tryReconnect() {
    try {
        okhttp3.Request request = new okhttp3.Request.Builder()
                .url("https://livegiftstudio.onrender.com/reconnect")
                .header("x-switch-key", switchKey())
                .post(okhttp3.RequestBody.create(
                        okhttp3.MediaType.parse(
                                "application/json; charset=utf-8"),
                        "{}"))
                .build();

        try (okhttp3.Response response =
                     httpClient.newCall(request).execute()) {
            if (response.isSuccessful()) {
                return null;
            }

            return "код " + response.code();
        }
    } catch (Exception error) {
        return String.valueOf(error.getMessage());
    }
}

private void applyActiveAccount(String username) {
    runOnUiThread(() -> {
        if (isFinishing() || isDestroyed()) return;

        prefs.edit()
                .putString("active_tiktok_account", username)
                .putString("tiktok_username", username)
                .apply();

        message("Сервер переключён на @" + username);

        // Показываем список заново, чтобы галочка переехала.
        showTikTokAccounts();
    });
}

// Возвращает null при успехе, иначе текст причины.
private String trySwitchAccount(String username) {
    try {
        JSONObject json = new JSONObject();
        json.put("username", username);

        okhttp3.RequestBody body = okhttp3.RequestBody.create(
                okhttp3.MediaType.parse(
                        "application/json; charset=utf-8"),
                json.toString());

        okhttp3.Request request = new okhttp3.Request.Builder()
                .url("https://livegiftstudio.onrender.com/switch-account")
                .header("x-switch-key", switchKey())
                .post(body)
                .build();

        try (okhttp3.Response response =
                     switchHttpClient.newCall(request).execute()) {
            if (response.isSuccessful()) {
                return null;
            }

            String text = response.body() == null
                    ? ""
                    : response.body().string();

            if (text.length() > 200) {
                text = text.substring(0, 200);
            }

            return "код " + response.code()
                    + (text.isEmpty() ? "" : " " + text);
        }
    } catch (Exception error) {
        return String.valueOf(error.getMessage());
    }
}

    private void showTikTokConnection() {
        EditText input = new EditText(this);
        input.setHint(MainActivity.this.getString(R.string.s_naprimer_username));
        input.setSingleLine(true);
        input.setInputType(1);
        input.setText(prefs.getString("tiktok_username", "vinnipyh99"));

        new AlertDialog.Builder(this)
                .setTitle(MainActivity.this.getString(R.string.s_podklyuchenie_tiktok_live))
                .setMessage(MainActivity.this.getString(R.string.s_vvedi_nik_tiktok_bez_parolya_server_dolzhen_byt_na))
                .setView(input)
                .setNegativeButton(MainActivity.this.getString(R.string.s_otmena), null)
                .setPositiveButton(MainActivity.this.getString(R.string.s_sohranit_i_podklyuchit), (dialog, which) -> {
                    String username = input.getText()
                            .toString()
                            .trim()
                            .replace("@", "");

                    if (username.isEmpty()) {
                        message(MainActivity.this.getString(R.string.s_snachala_vvedi_nik_tiktok));
                        return;
                    }

                    prefs.edit()
                            .putString("tiktok_username", username)
                            .apply();

                    try {
                        Intent serviceIntent =
        new Intent(MainActivity.this, OverlayService.class);

if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
    startForegroundService(serviceIntent);
} else {
    startService(serviceIntent);
}
                    } catch (Exception e) {
                        message(MainActivity.this.getString(R.string.s_nik_sohranen_no_servis_ne_zapustilsya));
                        return;
                    }

                    message("Проверяю сервер для @" + username);
                    checkServerConnection(username);
                })
                .show();
    }

    private void checkServerConnection(String username) {
        executor.execute(() -> {
            final int maxAttempts = 6;

            for (int attempt = 1; attempt <= maxAttempts; attempt++) {
                HttpURLConnection connection = null;
                final int attemptNo = attempt;

                try {
                    connection = (HttpURLConnection)
                            new URL("https://livegiftstudio.onrender.com/")
                                    .openConnection();
                    connection.setRequestMethod("GET");
                    // Холодный старт Render может занимать до ~50 секунд.
                    connection.setConnectTimeout(45000);
                    connection.setReadTimeout(45000);

                    int code = connection.getResponseCode();

                    // 502/503 — инстанс ещё поднимается после сна или
                    // деплоя. Это не ошибка настроек, поэтому ждём сами.
                    if ((code == 502 || code == 503)
                            && attemptNo < maxAttempts) {
                        runOnUiThread(() -> message(
                                "Render просыпается (HTTP " + code
                                        + "), жду "
                                        + (attemptNo * 10) + " с…"));
                        try {
                            Thread.sleep(attemptNo * 10000L);
                        } catch (InterruptedException ignored) {
                        }
                        continue;
                    }

                    if (code == 502 || code == 503) {
                        runOnUiThread(() -> message(
                                "Сервер не поднялся за 2,5 минуты (HTTP "
                                        + code + "). Это Render, а не "
                                        + "приложение: подожди минуту "
                                        + "и повтори."));
                        return;
                    }

                    if (code < 200 || code >= 300) {
                        runOnUiThread(() ->
                                message("Ошибка сервера: " + code));
                        return;
                    }

                    StringBuilder body = new StringBuilder();

                    try (java.io.BufferedReader reader =
                                 new java.io.BufferedReader(
                                         new java.io.InputStreamReader(
                                                 connection.getInputStream(),
                                                 StandardCharsets.UTF_8))) {
                        String line;
                        while ((line = reader.readLine()) != null) {
                            body.append(line);
                        }
                    }

                    JSONObject status = new JSONObject(body.toString());
                    String serverUsername = status.optString("tiktok", "");
                    boolean enabled = status.optBoolean("tiktokEnabled", false);

                    runOnUiThread(() -> {
                        if (!serverUsername.equalsIgnoreCase(username)) {
                            message("В Render указан другой ник: @" + serverUsername
                                    + ". Проверь TIKTOK_USERNAME.");
                        } else if (!enabled) {
                            message(MainActivity.this.getString(R.string.s_server_rabotaet_no_vklyuchi_tiktok_enabled_true_v));
                        } else {
                            message("Сервер настроен на @" + username
                                    + ". Теперь проверь подключение во время эфира.");
                        }
                    });
                    return;

                } catch (Exception e) {
                    if (attemptNo < maxAttempts) {
                        runOnUiThread(() -> message(
                                "Сервер не отвечает, попытка "
                                        + attemptNo + " из "
                                        + maxAttempts + "…"));
                        try {
                            Thread.sleep(attemptNo * 10000L);
                        } catch (InterruptedException ignored) {
                        }
                        continue;
                    }

                    runOnUiThread(() ->
                            message(MainActivity.this.getString(R.string.s_ne_udalos_proverit_server_prover_internet)));
                    return;
                } finally {
                    if (connection != null) {
                        connection.disconnect();
                    }
                }
            }
        });
    }
@Override
protected void onStart() {
    super.onStart();
}
@Override
protected void onStop() {
    // При уходе с экрана прекращаем только предпрослушивание в настройках.
    // Озвучку чата выключать нельзя: пользователь как раз сворачивает
    // приложение, чтобы открыть TikTok и вести эфир.
    stopPreview();

    if (voicePreview != null) {
        try {
            voicePreview.stop();
        } catch (Exception ignored) {}
    }

    super.onStop();
}
    
    @Override
    protected void onDestroy() {
        stopPreview();
        stopSfxPreview();

        if (voicePreview != null) {
            try {
                voicePreview.stop();
                voicePreview.shutdown();
            } catch (Exception ignored) {}

            voicePreview = null;
        }

        // Предыдущие задачи могут спать в Thread.sleep — обычный shutdown()
        // даёт им договорить и показать диалог уже после гибели Activity.
        executor.shutdownNow();
        super.onDestroy();
    }
    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);

        outState.putString("selected_gift_key", selectedGiftKey);
        outState.putString("selected_gift_name", selectedGiftName);
        outState.putString("library_category", libraryCategory);
    }

    @Override
    protected void onRestoreInstanceState(Bundle savedInstanceState) {
        super.onRestoreInstanceState(savedInstanceState);

        selectedGiftKey = savedInstanceState.getString(
                "selected_gift_key");
        selectedGiftName = savedInstanceState.getString(
                "selected_gift_name");
        libraryCategory = savedInstanceState.getString(
                "library_category");
    }

private int darken(int color) {
    return Color.rgb(
            (int) (Color.red(color) * 0.55f),
            (int) (Color.green(color) * 0.55f),
            (int) (Color.blue(color) * 0.55f)
    );
}

private int lighten(int color) {
    return Color.rgb(
            Math.min(255, Color.red(color) + 60),
            Math.min(255, Color.green(color) + 60),
            Math.min(255, Color.blue(color) + 60)
    );
}
}

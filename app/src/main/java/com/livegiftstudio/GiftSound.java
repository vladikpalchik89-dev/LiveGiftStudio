package com.livegiftstudio;

import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Locale;

/**
 * Единые правила «название подарка → ключ звука/анимации».
 *
 * Раньше ключ угадывался цепочкой contains() в OverlayService, а импорт
 * звуков в MainActivity искал по каталогу — из-за этого «Little Crown»
 * улетал в crown, «Hand Hearts» — в heart, «Ice Cream Cone» — в
 * ice_cream, и звук с карточки не играл. Здесь один список: частные
 * названия идут раньше общих, сравнение — по целым словам.
 */
public final class GiftSound {

    // {ключ каталога, варианты названия...}
    // Порядок важен: «Little Crown» должен проверяться раньше «Crown»,
    // «Ice Cream Cone» — раньше «Ice Cream», «Rose 1» — раньше «Rose»,
    // и все составные «... Heart ...» — раньше «Heart».
    private static final String[][] ALIASES = {
            {"rose_1", "rose 1", "роза 1", "роза 2"},
            {"ice_cream_cone", "ice cream cone", "рожок мороженого", "рожок"},
            {"little_crown", "little crown", "коронка", "маленькая корона"},
            {"hand_hearts", "hand hearts", "ручные сердечки", "сердечки ручные"},
            {"heart_me", "heart me"},
            {"from_the_heart", "from the heart", "от всего сердца"},
            {"heart_from_hands", "heart from hands", "сердце из рук"},
            {"friendship_pendant", "friendship pendant", "friendship necklace",
                    "подвеска дружбы", "подвеска"},
            {"love_more", "love more", "больше любви"},
            {"love_you", "love you", "люблю тебя"},
            {"flying_airplanes", "flying airplanes", "flying airplane",
                    "летающие самолетики", "летающие самолеты"},
            {"money_gun", "money gun", "денежный пистолет"},
            {"you_are_amazing", "you are amazing", "ты потрясающий", "потрясающий"},
            {"intense_reaction", "intense reaction", "сильная реакция"},
            {"slowmo", "slow mo", "slowmo", "замедление"},
            {"hat_moustache", "hat and moustache", "hat moustache", "шляпа с усами"},
            {"finger_heart", "finger heart", "сердечко пальцами"},
            {"teddy_bear", "teddy bear", "мишка"},
            {"sports_car", "sports car", "спорткар"},
            {"dragon_flame", "dragon flame", "дракон"},
            {"paper_crane", "paper crane", "журавлик"},
            {"tiktok", "tiktok", "tik tok", "тик ток", "тикток"},
            {"universe", "universe", "вселенная"},
            {"ice_cream", "ice cream", "мороженое"},
            {"galaxy", "galaxy", "галактика"},
            {"diamond", "diamond", "алмаз", "бриллиант"},
            {"crown", "crown", "корона"},
            {"unicorn", "unicorn", "единорог"},
            {"lion", "lion", "лев"},
            {"tiger", "tiger", "тигр"},
            {"castle", "castle", "замок"},
            {"yacht", "yacht", "яхта"},
            {"phoenix", "phoenix", "феникс"},
            {"rocket", "rocket", "ракета"},
            {"planet", "planet", "планета"},
            {"star", "star", "звезда"},
            {"lightning", "lightning", "молния"},
            {"football", "football", "футбол"},
            {"basketball", "basketball", "баскетбол"},
            {"birthday", "birthday", "день рождения"},
            {"balloon", "balloon", "шарик", "воздушный шарик"},
            {"bouquet", "bouquet", "букет"},
            {"microphone", "microphone", "микрофон"},
            {"guitar", "guitar", "гитара"},
            {"drum", "drum", "барабан"},
            {"motorcycle", "motorcycle", "мотоцикл"},
            {"train", "train", "поезд"},
            {"airplane", "airplane", "самолет"},
            {"plane", "plane", "самолетик"},
            {"house", "house", "дом"},
            {"ring", "ring", "кольцо"},
            {"watch", "watch", "часы"},
            {"money", "money", "деньги"},
            {"gold", "gold", "золото"},
            {"fire", "fire", "огонь"},
            {"rainbow", "rainbow", "радуга"},
            {"flower", "flower", "цветок"},
            {"cat", "cat", "кот"},
            {"dog", "dog", "собака"},
            {"rabbit", "rabbit", "кролик"},
            {"panda", "panda", "панда"},
            {"champagne", "champagne", "шампанское"},
            {"trophy", "trophy", "кубок"},
            {"medal", "medal", "медаль"},
            {"love", "love", "любовь"},
            {"music", "music", "музыка"},
            {"cap", "cap", "кепка"},
            {"sunglasses", "sunglasses", "очки"},
            {"donut", "donut", "doughnut", "пончик"},
            {"swan", "swan", "лебедь"},
            {"concert", "concert", "концерт"},
            {"rose", "rose", "роза"},
            {"butterfly", "butterfly", "бабочка"},
            {"confetti", "confetti", "конфетти"},
            {"ticket", "ticket", "билет"},
            {"bravo", "bravo", "браво"},
            {"corgi", "corgi", "корги"},
            {"squirrel", "squirrel", "белка"},
            {"pomegranate", "pomegranate", "гранат"},
            {"perfume", "perfume", "парфюм"},
            {"coffee", "coffee", "кофе"},
            {"fireworks", "fireworks", "firework", "фейерверк", "салют"},
            {"gg", "gg"},
            {"heart", "heart", "сердце", "сердечко"},
            {"letter", "letter", "письмо"},
            {"chocolate", "chocolate", "шоколад"},
            {"candy", "candy", "конфета"},
            {"lollipop", "lollipop", "леденец"},
            {"popcorn", "popcorn", "попкорн"},
            {"burger", "burger", "бургер"},
            {"pizza", "pizza", "пицца"},
            {"sushi", "sushi", "суши"},
            {"beer", "beer", "пиво"},
            {"cocktail", "cocktail", "коктейль"},
            {"watermelon", "watermelon", "арбуз"},
            {"strawberry", "strawberry", "клубника"},
            {"cherry", "cherry", "черешня", "вишня"},
            {"grape", "grape", "виноград"},
            {"banana", "banana", "банан"},
            {"apple", "apple", "яблоко"},
            {"peach", "peach", "персик"}
    };

    private GiftSound() {
    }

    /** Ключ звука/анимации для подарка с учётом своих подарков из prefs. */
    public static String getGiftKey(SharedPreferences prefs, String gift) {
        // «follower» и «donation» — служебные события, а не подарки.
        if ("follower".equals(gift) || "donation".equals(gift)) {
            return gift;
        }

        if (prefs != null) {
            String customKey = findCustomGiftKey(prefs, gift);

            if (customKey != null) {
                return customKey;
            }
        }

        return keyForName(gift);
    }

    /** Ключ только по названию (без SharedPreferences) — удобно тестировать. */
    public static String keyForName(String gift) {
        String normalized = normalize(gift);

        if (normalized.isEmpty()) {
            return "default";
        }

        String padded = " " + normalized + " ";

        for (String[] entry : ALIASES) {
            for (int i = 1; i < entry.length; i++) {
                if (padded.contains(" " + entry[i] + " ")) {
                    return entry[0];
                }
            }
        }

        // Любой подарок, которого нет в списке выше, получает свой ключ:
        // у него будет отдельный звук и отдельная анимация.
        // Важно: не выбрасываем кириллицу, иначе все русские названия,
        // которых нет в списке, слипаются в «default» и играют чужой
        // стандартный звук вместо назначенного.
        String generic = normalized
                .replaceAll("[^a-z0-9а-я]+", " ")
                .trim()
                .replaceAll("\\s+", "_");

        if (!generic.isEmpty()) {
            return generic;
        }

        return "default";
    }

    private static String findCustomGiftKey(
            SharedPreferences prefs, String gift) {
        String wanted = normalize(gift);

        if (wanted.isEmpty()) return null;

        String padded = " " + wanted + " ";

        try {
            JSONArray custom = new JSONArray(
                    prefs.getString("custom_gifts", "[]"));

            for (int i = 0; i < custom.length(); i++) {
                JSONObject item = custom.optJSONObject(i);

                if (item == null) continue;

                String key = item.optString("key", "");
                String label = normalize(item.optString("name", ""));

                if (key.isEmpty() || label.isEmpty()) continue;

                // Раньше было wanted.contains(label): короткая подпись
                // перехватывала чужие подарки. Теперь только точное
                // совпадение или отдельное слово.
                if (wanted.equals(label)
                        || padded.contains(" " + label + " ")) {
                    return key;
                }
            }
        } catch (Exception ignored) {
        }

        return null;
    }

    /** Встроенный (стандартный) звук для ключа подарка. */
    public static int builtInSoundResource(String key) {
        switch (key == null ? "" : key) {
            case "rose":
            case "rose_1":
                return R.raw.gift_rose;
            case "heart":
            case "finger_heart":
            case "hand_hearts":
            case "heart_me":
            case "from_the_heart":
            case "heart_from_hands":
                return R.raw.gift_heart;
            case "galaxy":
            case "universe":
                return R.raw.gift_galaxy;
            case "lion":
            case "tiger":
            case "unicorn":
                return R.raw.gift_lion;
            case "diamond":
                return R.raw.gift_diamond;
            case "fireworks":
                return R.raw.gift_fireworks;
            case "crown":
            case "little_crown":
                return R.raw.gift_crown;
            default:
                return R.raw.gift_default;
        }
    }

    private static String normalize(String raw) {
        if (raw == null) return "";

        return raw.toLowerCase(Locale.ROOT)
                .replace('ё', 'е')
                .replaceAll("[^a-zа-я0-9]+", " ")
                .trim();
    }
}

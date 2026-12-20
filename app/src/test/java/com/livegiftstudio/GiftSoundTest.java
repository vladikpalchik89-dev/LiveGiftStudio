package com.livegiftstudio;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class GiftSoundTest {

    @Test
    public void trickyNamesMapToTheirOwnKeys() {
        assertEquals("little_crown", GiftSound.keyForName("Little Crown"));
        assertEquals("crown", GiftSound.keyForName("Crown"));
        assertEquals("donut", GiftSound.keyForName("Donut"));
        assertEquals("donut", GiftSound.keyForName("Пончик"));
        assertEquals("crown", GiftSound.keyForName("Корона"));
        assertEquals("little_crown", GiftSound.keyForName("Коронка"));

        assertEquals("rose_1", GiftSound.keyForName("Rose 1"));
        assertEquals("rose", GiftSound.keyForName("Rose"));
        assertEquals("rose_1", GiftSound.keyForName("Роза 2"));

        assertEquals("ice_cream_cone", GiftSound.keyForName("Ice Cream Cone"));
        assertEquals("ice_cream", GiftSound.keyForName("Ice Cream"));
        assertEquals("ice_cream_cone", GiftSound.keyForName("Рожок мороженого"));

        assertEquals("hand_hearts", GiftSound.keyForName("Hand Hearts"));
        assertEquals("heart_me", GiftSound.keyForName("Heart Me"));
        assertEquals("from_the_heart", GiftSound.keyForName("From The Heart"));
        assertEquals("heart_from_hands", GiftSound.keyForName("Heart From Hands"));
        assertEquals("finger_heart", GiftSound.keyForName("Finger Heart"));
        assertEquals("heart", GiftSound.keyForName("Heart"));

        assertEquals("money_gun", GiftSound.keyForName("Money Gun"));
        assertEquals("money", GiftSound.keyForName("Money"));
        assertEquals("love_more", GiftSound.keyForName("Love More"));
        assertEquals("love", GiftSound.keyForName("Love"));
        assertEquals("flying_airplanes", GiftSound.keyForName("Flying Airplanes"));
        assertEquals("airplane", GiftSound.keyForName("Airplane"));
        assertEquals("plane", GiftSound.keyForName("Plane"));
        assertEquals("plane", GiftSound.keyForName("Самолётик"));
        assertEquals("airplane", GiftSound.keyForName("Самолёт"));

        assertEquals("slowmo", GiftSound.keyForName("Slow Mo"));
        assertEquals("slowmo", GiftSound.keyForName("Slowmo"));
        assertEquals("hat_moustache", GiftSound.keyForName("Hat and Moustache"));
        assertEquals("friendship_pendant", GiftSound.keyForName("Friendship Necklace"));
        assertEquals("tiktok", GiftSound.keyForName("TikTok"));
        assertEquals("you_are_amazing", GiftSound.keyForName("You Are Amazing"));
        assertEquals("intense_reaction", GiftSound.keyForName("Intense Reaction"));
        assertEquals("paper_crane", GiftSound.keyForName("Paper Crane"));
        assertEquals("teddy_bear", GiftSound.keyForName("Teddy Bear"));
        assertEquals("sports_car", GiftSound.keyForName("Sports Car"));
        assertEquals("dragon_flame", GiftSound.keyForName("Dragon Flame"));
        assertEquals("fireworks", GiftSound.keyForName("Fireworks"));
        assertEquals("fire", GiftSound.keyForName("Fire"));
    }

    @Test
    public void everyCatalogKeyDerivableFromItsDisplayName() {
        String[] catalogKeys = {
                "rose", "rose_1", "finger_heart", "tiktok", "donut",
                "ice_cream_cone", "bravo", "confetti", "butterfly", "ticket",
                "corgi", "squirrel", "teddy_bear", "pomegranate", "perfume",
                "hat_moustache", "from_the_heart", "heart_from_hands",
                "friendship_pendant", "love_more", "you_are_amazing",
                "flying_airplanes", "intense_reaction", "slowmo", "gg",
                "hand_hearts", "ice_cream", "heart_me", "little_crown",
                "money_gun", "sports_car", "plane", "yacht", "castle",
                "unicorn", "lion", "galaxy", "dragon_flame", "phoenix",
                "rocket", "planet", "star", "lightning", "football",
                "basketball", "cake", "birthday", "balloon", "bouquet",
                "microphone", "guitar", "drum", "motorcycle", "train",
                "airplane", "house", "ring", "watch", "money", "gold",
                "fire", "rainbow", "flower", "cat", "dog", "rabbit", "panda",
                "champagne", "trophy", "medal", "love", "music", "cap",
                "sunglasses", "swan", "concert", "paper_crane", "heart",
                "coffee", "diamond", "crown", "gift", "letter", "chocolate",
                "candy", "lollipop", "popcorn", "burger", "pizza", "sushi",
                "beer", "cocktail", "watermelon", "strawberry", "cherry",
                "grape", "banana", "apple", "peach"
        };

        for (String key : catalogKeys) {
            String displayName = key.replace('_', ' ');
            assertEquals("ключ для " + displayName,
                    key, GiftSound.keyForName(displayName));
        }
    }

    @Test
    public void unknownNamesUseGenericFallback() {
        assertEquals("some_new_gift", GiftSound.keyForName("Some New Gift"));
        assertEquals("default", GiftSound.keyForName(""));

        // Кириллица не выбрасывается: иначе все незнакомые русские
        // подарки получают ключ «default» и играют чужой стандартный
        // звук вместо назначенного.
        assertEquals("неизвестный_подарок",
                GiftSound.keyForName("Неизвестный подарок"));
    }
}

package com.livegiftstudio;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class SeenDonationIdsTest {

    @Test
    public void sameIdIsAcceptedOnce() {
        SeenDonationIds seen = new SeenDonationIds();

        assertTrue(seen.markSeen("donation-42"));
        assertFalse(seen.markSeen("donation-42"));
        assertEquals(1, seen.size());
    }

    @Test
    public void differentIdsAreAccepted() {
        SeenDonationIds seen = new SeenDonationIds();

        assertTrue(seen.markSeen("a"));
        assertTrue(seen.markSeen("b"));
        assertEquals(2, seen.size());
    }

    @Test
    public void blankIdNeverBlocksDonation() {
        SeenDonationIds seen = new SeenDonationIds();

        assertTrue(seen.markSeen(null));
        assertTrue(seen.markSeen(""));
        assertTrue(seen.markSeen(null));
        assertEquals(0, seen.size());
    }

    @Test
    public void clearResetsDedup() {
        SeenDonationIds seen = new SeenDonationIds();

        assertTrue(seen.markSeen("x"));
        assertFalse(seen.markSeen("x"));

        seen.clear();

        assertTrue(seen.markSeen("x"));
    }

    @Test
    public void oldIdsExpire() throws Exception {
        SeenDonationIds seen = new SeenDonationIds(5);

        assertTrue(seen.markSeen("old"));
        Thread.sleep(30);

        assertTrue(seen.markSeen("old"));
    }

    @Test
    public void setIsBounded() {
        SeenDonationIds seen = new SeenDonationIds();

        for (int i = 0; i < 600; i++) {
            seen.markSeen("id-" + i);
        }

        // Лимит — 500 записей; после одного прохода уборки остаётся ~250,
        // затем ids добавляются снова до следующего порога.
        assertTrue(seen.size() <= 500);
        assertTrue(seen.size() >= 250);
    }

    @Test
    public void serializeRestoreKeepsDedup() {
        SeenDonationIds original = new SeenDonationIds();

        assertTrue(original.markSeen("42"));
        assertTrue(original.markSeen("77"));

        String data = original.serialize();

        SeenDonationIds restored = new SeenDonationIds();

        restored.restoreFrom(data);

        assertEquals(2, restored.size());

        // После восстановления тот же id уже не «новый».
        assertFalse(restored.markSeen("42"));
        assertFalse(restored.markSeen("77"));
        assertTrue(restored.markSeen("100"));
    }

    @Test
    public void restoreFromGarbageIsEmpty() {
        SeenDonationIds seen = new SeenDonationIds();

        seen.restoreFrom(null);
        seen.restoreFrom("");
        seen.restoreFrom("мусор,::,42:не-число");

        assertEquals(0, seen.size());

        // После мусора дедуп продолжает нормально работать.
        assertTrue(seen.markSeen("42"));
        assertFalse(seen.markSeen("42"));
    }
}

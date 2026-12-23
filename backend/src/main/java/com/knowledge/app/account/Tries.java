package com.knowledge.app.account;

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;

/**
 * Slows down guessing passwords. The address may be open to the internet, where programs try day and night, from many
 * places at once. So wrong tries count for the place they come from and for the account they are aimed at.
 */
class Tries {
    private record Count(int wrong, Instant last, Instant blockedUntil) {}

    static final int FROM_ONE_PLACE = 5;
    static final int FOR_ONE_ACCOUNT = 30;
    private static final Duration FIRST_BLOCK = Duration.ofMinutes(1);
    private static final Duration LONGEST_BLOCK = Duration.ofHours(1);
    private static final Duration FORGOTTEN_AFTER = Duration.ofDays(1);
    private static final int MOST_PLACES = 10_000;

    private final Map<String, Count> places = new HashMap<>();
    private final Map<Long, Count> accounts = new HashMap<>();

    /** @param account null if nobody has the name */
    synchronized boolean blocked(String place, Long account, Instant now) {
        return blocked(places.get(place), now) || (account != null && blocked(accounts.get(account), now));
    }

    synchronized void wrong(String place, Long account, Instant now) {
        places.values().removeIf(c -> c.last().plus(FORGOTTEN_AFTER).isBefore(now));
        if (places.size() >= MOST_PLACES) places.clear();   // the accounts still count
        places.merge(place, first(now), (c, one) -> next(c, FROM_ONE_PLACE, now));
        if (account != null) accounts.merge(account, first(now), (c, one) -> next(c, FOR_ONE_ACCOUNT, now));
    }

    /** The account goes on counting: its owner logging in must not give those who guess a fresh start. */
    synchronized void right(String place) {
        places.remove(place);
    }

    private static Count first(Instant now) {
        return new Count(1, now, Instant.EPOCH);
    }

    /** From the limit on, each further try costs a longer wait. */
    private static Count next(Count before, int limit, Instant now) {
        if (before.last().plus(FORGOTTEN_AFTER).isBefore(now)) return first(now);
        int wrong = before.wrong() + 1;
        if (wrong < limit) return new Count(wrong, now, Instant.EPOCH);
        Duration wait = FIRST_BLOCK.multipliedBy(1L << Math.min(wrong - limit, 10));
        return new Count(wrong, now, now.plus(wait.compareTo(LONGEST_BLOCK) > 0 ? LONGEST_BLOCK : wait));
    }

    private static boolean blocked(Count count, Instant now) {
        return count != null && count.blockedUntil().isAfter(now);
    }
}

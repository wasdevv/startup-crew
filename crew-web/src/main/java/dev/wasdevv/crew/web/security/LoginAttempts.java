package dev.wasdevv.crew.web.security;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

public final class LoginAttempts {

    private static final int MAX_EMAIL_LENGTH = 254;

    private final int maxPerAccount;
    private final int maxPerAddress;
    private final Duration window;
    private final Clock clock;
    private final Map<String, Counter> accounts;
    private final Map<String, Counter> addresses;

    public LoginAttempts(int maxPerAccount, int maxPerAddress, Duration window, int maxTracked, Clock clock) {
        this.maxPerAccount = maxPerAccount;
        this.maxPerAddress = maxPerAddress;
        this.window = window;
        this.clock = clock;
        this.accounts = bounded(maxTracked);
        this.addresses = bounded(maxTracked);
    }

    public synchronized boolean tryAcquire(String address, String email) {
        Instant now = clock.instant();
        String account = accountKey(address, email);
        if (used(accounts, account, now) >= maxPerAccount || used(addresses, address, now) >= maxPerAddress) {
            return false;
        }
        increment(accounts, account, now);
        increment(addresses, address, now);
        return true;
    }

    public synchronized void succeeded(String address, String email) {
        accounts.remove(accountKey(address, email));
        addresses.computeIfPresent(address, (key, counter) ->
                counter.used() <= 1 ? null : new Counter(counter.used() - 1, counter.expiresAt()));
    }

    synchronized int tracked() {
        return accounts.size() + addresses.size();
    }

    private int used(Map<String, Counter> counters, String key, Instant now) {
        Counter counter = counters.get(key);
        if (counter == null) {
            return 0;
        }
        if (!now.isBefore(counter.expiresAt())) {
            counters.remove(key);
            return 0;
        }
        return counter.used();
    }

    private void increment(Map<String, Counter> counters, String key, Instant now) {
        counters.put(key, new Counter(used(counters, key, now) + 1, now.plus(window)));
    }

    private static String accountKey(String address, String email) {
        String text = email == null ? "" : email.strip().toLowerCase(Locale.ROOT);
        return address + "|" + (text.length() > MAX_EMAIL_LENGTH ? text.substring(0, MAX_EMAIL_LENGTH) : text);
    }

    private static Map<String, Counter> bounded(int max) {
        return new LinkedHashMap<>(16, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, Counter> eldest) {
                return size() > max;
            }
        };
    }

    private record Counter(int used, Instant expiresAt) {}
}

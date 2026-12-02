package ua.kpi.musicplayer.util;

import java.util.concurrent.Callable;

public final class RetryPolicy {

    private static final long[] DELAYS_MS = {1000L, 2000L, 4000L};

    private RetryPolicy() {
    }

    public static <T> T execute(String action, Callable<T> operation) {
        RuntimeException last = null;
        for (int attempt = 0; attempt <= DELAYS_MS.length; attempt++) {
            try {
                return operation.call();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(action + ": запит перервано", e);
            } catch (Exception e) {
                last = new IllegalStateException(action + ": " + e.getMessage(), e);
                if (attempt >= DELAYS_MS.length) {
                    break;
                }
                System.err.println("[RETRY] " + action + " — спроба "
                        + (attempt + 1) + " невдала, повтор через "
                        + DELAYS_MS[attempt] / 1000 + " с");
                sleep(DELAYS_MS[attempt]);
            }
        }
        throw last == null ? new IllegalStateException(action + ": невідома помилка") : last;
    }

    private static void sleep(long delayMs) {
        try {
            Thread.sleep(delayMs);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Очікування повторної спроби перервано", e);
        }
    }
}

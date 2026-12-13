package cn.fantasynetwork.codex;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class StreamRetryTest {
    @Test
    public void usesOfficialDefaultOfFiveStreamRetries() {
        assertEquals(5, CompatibleApiClient.STREAM_MAX_RETRIES);
    }

    @Test
    public void exponentialBackoffIsJitteredAndBounded() {
        for (int retry = 1; retry <= 5; retry++) {
            long delay = CompatibleApiClient.retryDelayMillis(retry);
            long maximum = Math.min(60_000L, 1_000L << (retry - 1));
            assertTrue(delay >= maximum / 2);
            assertTrue(delay <= maximum);
        }
    }
}

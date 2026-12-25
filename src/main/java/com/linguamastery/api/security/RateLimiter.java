package com.linguamastery.api.security;

import io.github.bucket4j.Bandwidth;
import io.github.bucket4j.Bucket;
import io.github.bucket4j.Refill;

import java.time.Duration;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** 依 key（IP 或 Email）限制次數。超過上限時只丟掉最久沒用到的，避免記憶體無限增加 */
public class RateLimiter {

    private static final int MAX_TRACKED = 10_000;

    private final Bandwidth[] limits;
    private final Map<String, Bucket> buckets = Collections.synchronizedMap(new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Bucket> eldest) {
            return size() > MAX_TRACKED;
        }
    });

    public RateLimiter(Bandwidth... limits) {
        this.limits = limits;
    }

    /** 每段時間最多幾次 */
    public static Bandwidth max(int count, Duration period) {
        return Bandwidth.classic(count, Refill.intervally(count, period));
    }

    /** 用掉一次；已達上限時回傳 false */
    public boolean tryUse(String key) {
        return buckets.computeIfAbsent(key, k -> {
            var builder = Bucket.builder();
            for (Bandwidth limit : limits) {
                builder.addLimit(limit);
            }
            return builder.build();
        }).tryConsume(1);
    }

    public void reset(String key) {
        buckets.remove(key);
    }
}

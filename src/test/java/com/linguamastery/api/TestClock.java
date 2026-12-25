package com.linguamastery.api;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;

/** 可調整時間的時鐘；時區沿用 application.yml 的設定 */
class TestClock extends Clock {

    private final ZoneId zone;
    private Instant now = Instant.now();

    TestClock(ZoneId zone) {
        this.zone = zone;
    }

    void reset() {
        now = Instant.now();
    }

    void set(String instant) {
        now = Instant.parse(instant);
    }

    void plusDays(int days) {
        now = now.plus(Duration.ofDays(days));
    }

    @Override
    public ZoneId getZone() {
        return zone;
    }

    @Override
    public Clock withZone(ZoneId zone) {
        return Clock.fixed(now, zone);
    }

    @Override
    public Instant instant() {
        return now;
    }

    @TestConfiguration
    static class Config {
        @Bean
        @Primary
        TestClock testClock(@Value("${app.time-zone}") ZoneId zone) {
            return new TestClock(zone);
        }
    }
}

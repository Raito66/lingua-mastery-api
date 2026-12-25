package com.linguamastery.api;

import com.jayway.jsonpath.JsonPath;
import com.linguamastery.api.model.User;
import com.linguamastery.api.model.WordBook;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.ResultActions;

import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class DailyNewWordsTest extends IntegrationTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    @DisplayName("預設每本每天 10 個新單字，學完複習數歸零，台灣時間隔天再給")
    void limitsNewWordsPerDay() throws Exception {
        clock.set("2026-01-01T12:00:00Z"); // 台灣 1/1 20:00
        User owner = createUser(true);
        WordBook book = createBook(owner);
        IntStream.range(0, 25).forEach(i -> createWord(book, "字" + i));
        WordBook other = createBook(owner);
        createWord(other, "別本");

        List<Integer> first = reviewWordIds(owner, book);
        assertThat(first).hasSize(10).isSorted(); // 依加入順序出題
        first.subList(0, 4).forEach(id -> review(owner, id, true));

        // 中途離開再回來，只補今天剩下的 6 個
        assertThat(reviewWordIds(owner, book)).containsExactlyElementsOf(first.subList(4, 10));
        first.subList(4, 10).forEach(id -> review(owner, id, false));

        assertThat(reviewWordIds(owner, book)).isEmpty();
        // 做完的那本不再出現在統計裡，另一本不受影響
        mvc.perform(get("/api/review/stats").with(user(owner.getEmail())))
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].bookId").value(other.getId()))
                .andExpect(jsonPath("$[0].newCount").value(1));

        clock.set("2026-01-01T16:30:00Z"); // 台灣 1/2 00:30，UTC 仍是 1/1
        List<Integer> nextDay = reviewWordIds(owner, book);
        assertThat(nextDay).hasSize(20).containsAll(first); // 昨天的 10 個到期 + 新的 10 個
    }

    @Test
    @DisplayName("達成今日目標後仍可繼續背，直到整本學完")
    void canKeepGoingAfterGoal() throws Exception {
        User owner = createUser(true);
        WordBook book = createBook(owner);
        IntStream.range(0, 25).forEach(i -> createWord(book, "字" + i));

        // 還沒達標時，繼續背拿到的是今日目標內的單字
        List<Integer> goal = reviewWordIds(owner, book, true);
        assertThat(goal).hasSize(10).isEqualTo(reviewWordIds(owner, book));
        goal.forEach(id -> review(owner, id, true));

        assertThat(reviewWordIds(owner, book)).isEmpty();
        List<Integer> extra = reviewWordIds(owner, book, true);
        assertThat(extra).hasSize(10).doesNotContainAnyElementsOf(goal);
        extra.forEach(id -> review(owner, id, true));

        // 多背的不會讓複習數變成負的或重新出現
        mvc.perform(get("/api/review/stats").with(user(owner.getEmail()))).andExpect(jsonPath("$", hasSize(0)));
        List<Integer> last = reviewWordIds(owner, book, true);
        assertThat(last).hasSize(5);
        last.forEach(id -> review(owner, id, true));
        assertThat(reviewWordIds(owner, book, true)).isEmpty();
    }

    @Test
    @DisplayName("每日目標可以自己設定，限 1 到 1000")
    void goalIsConfigurable() throws Exception {
        User owner = createUser(true);
        WordBook book = createBook(owner);
        IntStream.range(0, 25).forEach(i -> createWord(book, "字" + i));
        mvc.perform(get("/api/profile").with(user(owner.getEmail()))).andExpect(jsonPath("$.dailyNewGoal").value(10));

        setGoal(owner, "3").andExpect(status().isOk()).andExpect(jsonPath("$.dailyNewGoal").value(3));
        assertThat(reviewWordIds(owner, book)).hasSize(3);

        for (String invalid : List.of("0", "1001", "null")) {
            setGoal(owner, invalid).andExpect(status().isBadRequest());
        }
        // 舊版 App 改名稱時不會送目標，不能因此被清掉
        mvc.perform(put("/api/profile").with(user(owner.getEmail())).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"displayName\":\"新名字\"}"))
                .andExpect(jsonPath("$.dailyNewGoal").value(3));

        // 目標比一輪的 20 個多時，分幾輪做完
        setGoal(owner, "24").andExpect(status().isOk());
        assertThat(reviewWordIds(owner, book)).hasSize(20);
        mvc.perform(get("/api/review/stats").with(user(owner.getEmail())))
                .andExpect(jsonPath("$[0].newCount").value(24));
    }

    @Test
    @DisplayName("今天背了幾個單字：同一個字重複作答只算一個，閃卡也算，昨天的不算")
    void countsWordsLearnedToday() throws Exception {
        User owner = createUser(true);
        WordBook book = createBook(owner);
        int first = createWord(book, "一").getId().intValue();
        int second = createWord(book, "二").getId().intValue();
        int third = createWord(book, "三").getId().intValue();

        review(owner, first, true);
        review(owner, second, false);
        for (int id : new int[]{second, third, third}) {
            mvc.perform(post("/api/study/result").with(user(owner.getEmail()))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"wordId\":%d,\"correct\":true}".formatted(id)))
                    .andExpect(status().isOk());
        }

        expectToday(owner, 5, 3, 2);
        // 複習也算進學習次數和正確率：5 次裡只有一次答錯
        for (String path : List.of("/api/stats", "/api/stats/book/" + book.getId())) {
            mvc.perform(get(path).with(user(owner.getEmail())))
                    .andExpect(jsonPath("$.totalStudied").value(5))
                    .andExpect(jsonPath("$.totalCorrect").value(4))
                    .andExpect(jsonPath("$.accuracy").value(80.0));
        }
        clock.plusDays(1);
        expectToday(owner, 0, 0, 0);
    }

    @Test
    @DisplayName("今天背了幾個單字以台灣時間 0 點起算")
    void todayStartsAtTaipeiMidnight() throws Exception {
        User owner = createUser(true);
        WordBook book = createBook(owner);
        // 台灣 1/2 00:00 前後各答一題；作答時間以伺服器時區存放
        for (String time : List.of("2026-01-01T15:59:59Z", "2026-01-01T16:00:00Z")) {
            jdbcTemplate.update("INSERT INTO study_logs (user_id, word_id, is_correct, studied_at) VALUES (?, ?, true, ?)",
                    owner.getId(), createWord(book, time).getId(),
                    Timestamp.valueOf(LocalDateTime.ofInstant(Instant.parse(time), ZoneId.systemDefault())));
        }

        clock.set("2026-01-01T16:30:00Z"); // 台灣 1/2 00:30
        expectToday(owner, 0, 1, 0);
    }

    @Test
    @DisplayName("舊版 App 沒有送 keepGoing，達成目標後也不能卡住")
    void oldAppIsNotStuckAfterGoal() throws Exception {
        User owner = createUser(true);
        WordBook book = createBook(owner);
        IntStream.range(0, 12).forEach(i -> createWord(book, "字" + i));
        reviewWordIds(owner, book).forEach(id -> review(owner, id, true));

        mvc.perform(get("/api/review/" + book.getId()).with(user(owner.getEmail())))
                .andExpect(jsonPath("$", hasSize(2)));
    }

    private void expectToday(User owner, int answers, int words, int newWords) throws Exception {
        mvc.perform(get("/api/stats/streak").with(user(owner.getEmail())))
                .andExpect(jsonPath("$.todayCount").value(answers))
                .andExpect(jsonPath("$.todayWords").value(words))
                .andExpect(jsonPath("$.todayNewWords").value(newWords));
    }

    private ResultActions setGoal(User owner, String goal) throws Exception {
        return mvc.perform(put("/api/profile/daily-goal").with(user(owner.getEmail()))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"dailyNewGoal\":" + goal + "}"));
    }

    private List<Integer> reviewWordIds(User owner, WordBook book) throws Exception {
        return reviewWordIds(owner, book, false);
    }

    private List<Integer> reviewWordIds(User owner, WordBook book, boolean keepGoing) throws Exception {
        String json = mvc.perform(get("/api/review/" + book.getId()).param("keepGoing", String.valueOf(keepGoing))
                        .with(user(owner.getEmail())))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        return JsonPath.read(json, "$[*].id");
    }

    private void review(User owner, Integer wordId, boolean correct) {
        try {
            mvc.perform(post("/api/review/result").with(user(owner.getEmail()))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"wordId\":%d,\"correct\":%b}".formatted(wordId, correct)))
                    .andExpect(status().isOk());
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}

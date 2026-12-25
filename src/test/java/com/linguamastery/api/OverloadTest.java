package com.linguamastery.api;

import com.linguamastery.api.config.RateLimitFilter;
import com.linguamastery.api.model.User;
import com.linguamastery.api.model.Word;
import com.linguamastery.api.model.WordBook;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.ResultActions;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 一個人不能拖垮整個服務，也不能靠換 IP 一直試 */
class OverloadTest extends IntegrationTest {

    private static final String PASSWORD = "Passw0rd1";

    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PasswordEncoder passwordEncoder;

    @Test
    @Timeout(20)
    @DisplayName("同時送出很多作答：全部成功，不會互相卡住資料庫連線")
    void parallelAnswersDoNotFreeze() {
        User owner = createUser(true);
        WordBook book = createBook(owner);
        List<Word> words = IntStream.range(0, 40).mapToObj(i -> createWord(book, "w" + i)).toList();

        List<Integer> statuses = inParallel(words.stream().map(w -> (Call) () -> answer(owner, w, "/api/review/result")).toList());

        assertThat(statuses).containsOnly(200);
    }

    @Test
    @Timeout(20)
    @DisplayName("同一個單字同時送出很多次：只有一筆排程，次數都有算到")
    void parallelAnswersOfSameWord() {
        User owner = createUser(true);
        Word word = createWord(createBook(owner), "w");

        List<Integer> statuses = inParallel(IntStream.range(0, 20)
                .mapToObj(i -> (Call) () -> answer(owner, word, i % 2 == 0 ? "/api/review/result" : "/api/study/result")).toList());

        assertThat(statuses).containsOnly(200);
        assertThat(jdbc.queryForList("SELECT repetitions FROM word_reviews WHERE word_id = ?", Integer.class, word.getId())).containsExactly(10);
        assertThat(jdbc.queryForList("SELECT correct_streak FROM user_word_status WHERE word_id = ?", Integer.class, word.getId())).containsExactly(20);
    }

    @Test
    @Timeout(20)
    @DisplayName("匯入 CSV：引號沒關的大檔案很快就停下來，前面正常的資料有匯入")
    void unclosedQuoteStopsEarly() throws Exception {
        User owner = createUser(true);
        WordBook book = createBook(owner);
        String csv = "word,reading,translation\n猫,ねこ,貓\n\"犬,いぬ,狗\n" + "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa\n".repeat(100_000);

        importCsv(owner, book, csv).andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(1))
                .andExpect(jsonPath("$.errors[0]").value(containsString("第 3 行：CSV 格式錯誤")));
    }

    @Test
    @DisplayName("匯入 CSV：例句裡正常的換行仍可匯入")
    void multilineExampleIsImported() throws Exception {
        User owner = createUser(true);
        WordBook book = createBook(owner);

        importCsv(owner, book, "word,reading,translation,example\n猫,ねこ,貓,\"" + "猫がいる。\n".repeat(20) + "\"\n犬,いぬ,狗,\n")
                .andExpect(jsonPath("$.success").value(2)).andExpect(jsonPath("$.failed").value(0));
    }

    @Test
    @DisplayName("每本單字本最多 3000 個單字，手動新增和匯入都一樣")
    void wordsPerBookAreLimited() throws Exception {
        User owner = createUser(true);
        WordBook book = createBook(owner);
        jdbc.update("INSERT INTO words (book_id, word, translation, language, created_at) "
                + "SELECT ?, 'w' || i, 't', 'JAPANESE', now() FROM generate_series(1, 2999) i", book.getId());

        importCsv(owner, book, "word,reading,translation\n猫,,貓\n犬,,狗\n")
                .andExpect(jsonPath("$.success").value(1))
                .andExpect(jsonPath("$.errors", hasItem(containsString("單字本放不下了"))));
        mvc.perform(post("/api/books/{id}/words", book.getId()).with(user(owner.getEmail())).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"word\":\"鳥\",\"translation\":\"鳥\",\"language\":\"JAPANESE\"}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value(containsString("單字本放不下了")));
        assertThat(wordRepository.countByBookId(book.getId())).isEqualTo(3000);
    }

    @Test
    @DisplayName("每本單字本的內容總量有上限，新增、修改、匯入都一樣，否則幾個人同時打開就會用光記憶體")
    void textPerBookIsLimited() throws Exception {
        User owner = createUser(true);
        WordBook book = createBook(owner);
        Word word = createWord(book, "a"); // 單字和翻譯各 1 個字
        jdbc.update("INSERT INTO words (book_id, word, translation, example, language, created_at) "
                + "SELECT ?, 'word' || (1000 + i), 't', repeat('例', 1997), 'JAPANESE', now() FROM generate_series(1, 249) i", book.getId());
        // 目前 2 + 249 * 6000 = 1,494,002 bytes，剩 5,998

        editWord(owner, word, "例".repeat(2000)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("單字本放不下了")));
        assertThat(wordRepository.findById(word.getId()).orElseThrow().getExample()).isNull();
        importCsv(owner, book, "word,reading,translation,example\nb,,b,%s\nc,,c,%s\nd,,d,\n".formatted("例".repeat(1000), "例".repeat(1000)))
                .andExpect(jsonPath("$.success").value(1)).andExpect(jsonPath("$.errors[0]").value(containsString("單字本放不下了")));
        editWord(owner, word, "例".repeat(998) + "xx").andExpect(status().isOk()); // 剛好滿
        mvc.perform(post("/api/books/{id}/words", book.getId()).with(user(owner.getEmail())).contentType(MediaType.APPLICATION_JSON)
                .content("{\"word\":\"e\",\"translation\":\"e\",\"language\":\"JAPANESE\"}")).andExpect(status().isBadRequest());
        editWord(owner, word, "").andExpect(status().isOk()); // 滿了還是可以改短
        assertThat(wordRepository.countBytesByBookId(book.getId())).isEqualTo(1_497_004);
    }

    private ResultActions editWord(User owner, Word word, String example) throws Exception {
        return mvc.perform(put("/api/words/{id}", word.getId()).with(user(owner.getEmail())).contentType(MediaType.APPLICATION_JSON)
                .content("{\"word\":\"a\",\"translation\":\"a\",\"example\":\"%s\",\"language\":\"JAPANESE\"}".formatted(example)));
    }

    @Test
    @DisplayName("同一個來源同時進行的請求有上限，做完就恢復，其他人不受影響")
    void activeRequestsPerSourceAreLimited() throws Exception {
        RateLimitFilter filter = new RateLimitFilter();
        CountDownLatch started = new CountDownLatch(20);
        CountDownLatch finish = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(20);
        try {
            List<Future<Integer>> slow = new ArrayList<>();
            for (int i = 0; i < 20; i++) {
                slow.add(pool.submit(() -> filterFrom(filter, "203.0.113.1", () -> {
                    started.countDown();
                    finish.await(10, TimeUnit.SECONDS);
                })));
            }
            assertThat(started.await(10, TimeUnit.SECONDS)).isTrue();

            assertThat(filterFrom(filter, "203.0.113.1", () -> { })).isEqualTo(429);
            assertThat(filterFrom(filter, "203.0.113.2", () -> { })).isEqualTo(200);
            finish.countDown();
            for (Future<Integer> request : slow) {
                assertThat(request.get(10, TimeUnit.SECONDS)).isEqualTo(200);
            }
            assertThat(filterFrom(filter, "203.0.113.1", () -> { })).isEqualTo(200);
        } finally {
            pool.shutdownNow();
        }
    }

    private interface Work {
        void run() throws InterruptedException;
    }

    private static int filterFrom(RateLimitFilter filter, String ip, Work work) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/books");
        request.setRemoteAddr(ip);
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request, response, (req, res) -> {
            try {
                work.run();
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
        });
        return response.getStatus();
    }

    @Test
    @DisplayName("同一個人一次只能匯入一份檔案，否則同時匯入會超過上限")
    void parallelImportsStayWithinLimit() {
        User owner = createUser(true);
        WordBook book = createBook(owner);
        jdbc.update("INSERT INTO words (book_id, word, translation, language, created_at) "
                + "SELECT ?, 'w' || i, 't', 'JAPANESE', now() FROM generate_series(1, 2950) i", book.getId());

        List<Integer> statuses = inParallel(IntStream.range(0, 8).mapToObj(n -> (Call) () -> importCsv(owner, book,
                "word,reading,translation\n" + IntStream.range(0, 100).mapToObj(i -> "n" + n + "-" + i + ",,t\n").collect(Collectors.joining()))
                .andReturn().getResponse().getStatus()).toList());

        assertThat(statuses).contains(200).allMatch(s -> s == 200 || s == 400);
        assertThat(wordRepository.countByBookId(book.getId())).isEqualTo(3000);
    }

    @Test
    @DisplayName("每個帳號最多 100 本單字本")
    void booksAreLimited() throws Exception {
        User owner = createUser(true);
        jdbc.update("INSERT INTO word_books (user_id, name, language, created_at) "
                + "SELECT ?, 'b' || i, 'JAPANESE', now() FROM generate_series(1, 99) i", owner.getId());

        createBookByApi(owner).andExpect(status().isOk());
        createBookByApi(owner).andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value("單字本最多 100 本"));
    }

    @Test
    @DisplayName("一直換 IP 猜同一個帳號的密碼會被擋；別的帳號不受影響，重設密碼後可以馬上登入")
    void passwordGuessingIsLimitedPerAccount() throws Exception {
        User victim = createUserWithPassword();
        for (int i = 0; i < 100; i++) {
            login(i % 2 == 0 ? victim.getEmail() : victim.getEmail().toUpperCase(), "Wrong0000").andExpect(status().isUnauthorized());
        }

        login(victim.getEmail(), PASSWORD).andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.message").value(containsString("登入失敗次數過多")));
        login(createUserWithPassword().getEmail(), PASSWORD).andExpect(status().isOk());

        json("/api/auth/forgot-password", "{\"email\":\"%s\"}".formatted(victim.getEmail())).andExpect(status().isOk());
        ArgumentCaptor<String> token = ArgumentCaptor.forClass(String.class);
        verify(emailService, timeout(5000)).sendPasswordResetEmail(eq(victim.getEmail()), token.capture());
        json("/api/auth/reset-password", "{\"token\":\"%s\",\"password\":\"NewPassw0rd\"}".formatted(token.getValue())).andExpect(status().isOk());
        login(victim.getEmail(), "NewPassw0rd").andExpect(status().isOk());
    }

    @Test
    @DisplayName("成功登入後，失敗次數重新計算")
    void successfulLoginResetsCount() throws Exception {
        String email = createUserWithPassword().getEmail();
        for (int i = 0; i < 99; i++) {
            login(email, "Wrong0000").andExpect(status().isUnauthorized());
        }
        login(email, PASSWORD).andExpect(status().isOk());
        login(email, "Wrong0000").andExpect(status().isUnauthorized());
        login(email, PASSWORD).andExpect(status().isOk());
    }

    @Test
    @DisplayName("一直換 IP 寄信給同一個人會被擋，而且有沒有註冊都一樣")
    void mailsPerAddressAreLimited() throws Exception {
        for (String email : List.of(createUser(true).getEmail(), "not-registered@example.test")) {
            String body = "{\"email\":\"%s\"}".formatted(email);
            for (int i = 0; i < 15; i++) {
                json(i % 2 == 0 ? "/api/auth/forgot-password" : "/api/auth/resend-verification", body).andExpect(status().isOk());
            }
            json("/api/auth/forgot-password", body).andExpect(status().isTooManyRequests());
        }
    }

    @Test
    @DisplayName("註冊也算在寄信上限內，改大小寫不能繞過（多數信箱大小寫都會寄到同一個人）")
    void registerCountsAsMail() throws Exception {
        String name = UUID.randomUUID().toString().replace("-", "") + "abc";
        String register = "{\"email\":\"%s@example.test\",\"password\":\"Passw0rd1\",\"displayName\":\"新人\"}";

        for (int i = 0; i < 14; i++) {
            json("/api/auth/forgot-password", "{\"email\":\"%s@example.test\"}".formatted(name)).andExpect(status().isOk());
        }
        json("/api/auth/register", register.formatted(name)).andExpect(status().isOk());
        json("/api/auth/register", register.formatted(name.toUpperCase())).andExpect(status().isTooManyRequests());
    }

    @Test
    @DisplayName("同一個來源短時間大量請求會被擋，同一段 IPv6 算同一個來源，其他人不受影響")
    void floodFromOneSourceIsLimited() throws Exception {
        int allowed = 0;
        MockHttpServletResponse response;
        do {
            response = mvc.perform(get("/api/books").header("CF-Connecting-IP", "2001:db8:1:2::" + Integer.toHexString(allowed + 1))
                    .header("Origin", "http://localhost:5173")).andReturn().getResponse();
        } while (response.getStatus() != 429 && ++allowed < 2000);

        assertThat(allowed).isBetween(300, 1999);
        // 網頁要拿得到這個標頭，才看得到「請求過於頻繁」，否則只會顯示連線失敗
        assertThat(response.getHeader("Access-Control-Allow-Origin")).isEqualTo("http://localhost:5173");
        assertThat(statusFrom("2001:db8:1:3::1")).isEqualTo(401);
        assertThat(statusFrom("::ffff:203.0.113.5")).isEqualTo(401);
        assertThat(statusFrom("203.0.113.6")).isEqualTo(401);
    }

    @Test
    @DisplayName("刪除單字和開單字本會用到的欄位都有索引")
    void foreignKeysAreIndexed() {
        assertThat(jdbc.queryForList("SELECT indexname FROM pg_indexes", String.class)).contains("idx_words_book",
                "idx_word_books_user", "idx_study_logs_word", "idx_word_reviews_word", "idx_user_word_status_word");
    }

    private interface Call {
        int run() throws Exception;
    }

    private static List<Integer> inParallel(List<Call> calls) {
        ExecutorService pool = Executors.newFixedThreadPool(calls.size());
        try {
            List<CompletableFuture<Integer>> futures = new ArrayList<>();
            calls.forEach(call -> futures.add(CompletableFuture.supplyAsync(() -> {
                try {
                    return call.run();
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            }, pool)));
            return futures.stream().map(CompletableFuture::join).toList();
        } finally {
            pool.shutdownNow();
        }
    }

    private int answer(User owner, Word word, String path) throws Exception {
        return mvc.perform(post(path).with(user(owner.getEmail())).contentType(MediaType.APPLICATION_JSON)
                .content("{\"wordId\":%d,\"correct\":true}".formatted(word.getId()))).andReturn().getResponse().getStatus();
    }

    private ResultActions importCsv(User owner, WordBook book, String csv) throws Exception {
        return mvc.perform(multipart("/api/books/{id}/words/import", book.getId())
                .file(new MockMultipartFile("file", "words.csv", "text/csv", csv.getBytes(StandardCharsets.UTF_8)))
                .with(user(owner.getEmail())));
    }

    private ResultActions createBookByApi(User owner) throws Exception {
        return mvc.perform(post("/api/books").with(user(owner.getEmail())).contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"新的\",\"language\":\"JAPANESE\"}"));
    }

    private User createUserWithPassword() {
        User owner = createUser(true);
        owner.setPassword(passwordEncoder.encode(PASSWORD));
        return userRepository.save(owner);
    }

    private ResultActions login(String email, String password) throws Exception {
        return json("/api/auth/login", "{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, password));
    }

    private ResultActions json(String path, String body) throws Exception {
        return mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private int statusFrom(String ip) throws Exception {
        return mvc.perform(get("/api/books").header("CF-Connecting-IP", ip)).andReturn().getResponse().getStatus();
    }
}

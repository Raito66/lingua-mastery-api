package com.linguamastery.api;

import com.linguamastery.api.model.Language;
import com.linguamastery.api.model.User;
import com.linguamastery.api.model.Word;
import com.linguamastery.api.model.WordBook;
import com.linguamastery.api.service.BuiltinBookService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.ResultActions;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class BuiltinBookTest extends IntegrationTest {

    @MockitoSpyBean
    private BuiltinBookService builtinBookService;

    @Test
    @DisplayName("驗證 Email 後自動拿到日文、英文各一本，且內容正確")
    void newUserGetsOneBookPerLanguage() throws Exception {
        User owner = createUnverifiedUser();

        verifyEmail(owner);

        List<WordBook> books = wordBookRepository.findByUserIdOrderByCreatedAtDesc(owner.getId());
        assertThat(books).extracting(WordBook::getBuiltinKey)
                .containsExactlyInAnyOrder("jlpt-n5", "english-basic");
        Word meet = wordRepository.findByBookIdOrderByCreatedAtDesc(bookIn(books, Language.JAPANESE)).get(1);
        assertThat(meet.getWord()).isEqualTo("会う");
        assertThat(meet.getReading()).isEqualTo("あう");
        assertThat(meet.getTranslation()).isEqualTo("見面；遇見");
    }

    @Test
    @DisplayName("早期加入、還沒有例句的單字會補上內建例句，自己寫的例句和自己的單字本不受影響")
    void fillsMissingExamples() throws Exception {
        User owner = createUser(true);
        add(owner, "jlpt-n5").andExpect(status().isOk());
        WordBook book = wordBookRepository.findByUserIdOrderByCreatedAtDesc(owner.getId()).get(0);
        List<Word> words = wordRepository.findByBookIdOrderByCreatedAtDesc(book.getId()).subList(0, 4);
        String builtin = words.get(0).getExample();
        words.get(0).setExample(null);
        words.get(1).setExample(words.get(1).getExample().split("\n")[0]); // 只有原文，沒有翻譯
        words.get(2).setExample("自己寫的例句");
        words.get(3).setExample(""); // 使用者清空的
        wordRepository.saveAll(words);
        WordBook own = createBook(owner);
        createWord(own, words.get(0).getWord());

        mvc.perform(get("/api/books/" + book.getId() + "/words").with(user(owner.getEmail())))
                .andExpect(jsonPath("$[0].example").value(builtin))
                .andExpect(jsonPath("$[1].example").value(org.hamcrest.Matchers.containsString("\n")))
                .andExpect(jsonPath("$[2].example").value("自己寫的例句"))
                .andExpect(jsonPath("$[3].example").value(""));
        mvc.perform(get("/api/books/" + own.getId() + "/words").with(user(owner.getEmail())))
                .andExpect(jsonPath("$[0].example").doesNotExist());
    }

    @ParameterizedTest
    @CsvSource({"jlpt-n5,JAPANESE,709", "jlpt-n4,JAPANESE,667", "english-basic,ENGLISH,376", "toeic-service-list,ENGLISH,1250"})
    @DisplayName("單字庫每一本的內容都完整，沒有重複")
    void everyBookIsValid(String key, Language language, int size) throws Exception {
        User owner = createUser(true);

        add(owner, key).andExpect(status().isOk()).andExpect(jsonPath("$.wordCount").value(size));

        Long bookId = wordBookRepository.findByUserIdOrderByCreatedAtDesc(owner.getId()).get(0).getId();
        List<Word> words = wordRepository.findByBookIdOrderByCreatedAtDesc(bookId);
        assertThat(words).hasSize(size).allSatisfy(w -> {
            assertThat(w.getWord()).isNotBlank();
            assertThat(w.getTranslation()).isNotBlank();
            assertThat(w.getLanguage()).isEqualTo(language);
            // 例句和中文翻譯各一行
            assertThat(w.getExample()).as(w.getWord()).matches("\\S.*\\S\n\\S.*\\S");
            if (w.getLevel() != null) assertThat(w.getLevel().getLanguage()).isEqualTo(language);
            // 有漢字就要有讀音
            if (language == Language.JAPANESE && w.getWord().codePoints().anyMatch(Character::isIdeographic)) {
                assertThat(w.getReading()).as(w.getWord()).isNotBlank();
            }
        });
        assertThat(words).extracting(Word::getWord).doesNotHaveDuplicates();
        // 翻譯重複時，選擇題會出現兩個一樣的選項
        assertThat(words).extracting(Word::getTranslation).doesNotHaveDuplicates();
    }

    @Test
    @DisplayName("加入前可以先預覽前 20 個單字")
    void previewsWords() throws Exception {
        User owner = createUser(true);

        mvc.perform(get("/api/books/builtin/toeic-service-list/words").with(user(owner.getEmail())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(20)))
                .andExpect(jsonPath("$[1].word").value("vacation"))
                .andExpect(jsonPath("$[1].translation").value("假期；休假"));
        mvc.perform(get("/api/books/builtin/nope/words").with(user(owner.getEmail())))
                .andExpect(status().is4xxClientError());
        assertThat(wordBookRepository.findByUserIdOrderByCreatedAtDesc(owner.getId())).isEmpty();
    }

    @Test
    @DisplayName("內建單字本加入失敗時，Email 仍驗證成功")
    void verificationSurvivesBuiltinFailure() throws Exception {
        User owner = createUnverifiedUser();
        doThrow(new IllegalStateException("boom")).when(builtinBookService).addStarterBooks(anyString());

        verifyEmail(owner);

        assertThat(userRepository.findById(owner.getId()).orElseThrow().isEmailVerified()).isTrue();
    }

    @Test
    @DisplayName("既有使用者可自行加入，不能重複加入，刪除後可再加入")
    void existingUserAddsBook() throws Exception {
        User owner = createUser(true);
        User other = createUser(true);

        add(owner, "jlpt-n5").andExpect(status().isOk());
        add(owner, "jlpt-n5").andExpect(status().is4xxClientError());
        add(owner, "nope").andExpect(status().is4xxClientError());

        mvc.perform(get("/api/books/builtin").with(user(owner.getEmail())))
                .andExpect(jsonPath("$", hasSize(4)))
                .andExpect(jsonPath("$[?(@.added == true)].key").value("jlpt-n5"));
        mvc.perform(get("/api/books/builtin").with(user(other.getEmail())))
                .andExpect(jsonPath("$[0].added").value(false));

        List<WordBook> books = wordBookRepository.findByUserIdOrderByCreatedAtDesc(owner.getId());
        assertThat(books).hasSize(1);
        mvc.perform(delete("/api/books/" + books.get(0).getId()).with(user(owner.getEmail())))
                .andExpect(status().isNoContent());
        add(owner, "jlpt-n5").andExpect(status().isOk());
    }

    @Test
    @DisplayName("同時送出多次加入，只會得到一本")
    void concurrentAddCreatesOneBook() throws Exception {
        User owner = createUser(true);
        ExecutorService pool = Executors.newFixedThreadPool(4);
        try {
            List<Callable<Integer>> calls = Collections.nCopies(4,
                    () -> add(owner, "english-basic").andReturn().getResponse().getStatus());
            List<Integer> statuses = new ArrayList<>();
            for (Future<Integer> result : pool.invokeAll(calls)) {
                statuses.add(result.get());
            }
            assertThat(statuses).containsOnlyOnce(200);
        } finally {
            pool.shutdown();
        }
        assertThat(wordBookRepository.findByUserIdOrderByCreatedAtDesc(owner.getId())).hasSize(1);
    }

    private ResultActions add(User owner, String key) throws Exception {
        return mvc.perform(post("/api/books/builtin/" + key).with(user(owner.getEmail())));
    }

    private void verifyEmail(User owner) throws Exception {
        mvc.perform(get("/api/auth/verify").param("token", owner.getVerificationToken()))
                .andExpect(status().isOk());
    }

    private User createUnverifiedUser() {
        User owner = createUser(false);
        owner.setVerificationToken(UUID.randomUUID().toString());
        owner.setVerificationTokenExpiry(LocalDateTime.now().plusHours(1));
        return userRepository.save(owner);
    }

    private static Long bookIn(List<WordBook> books, Language language) {
        return books.stream().filter(b -> b.getLanguage() == language).findFirst().orElseThrow().getId();
    }
}

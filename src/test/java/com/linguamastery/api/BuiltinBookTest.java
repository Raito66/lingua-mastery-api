package com.linguamastery.api;

import com.linguamastery.api.model.Language;
import com.linguamastery.api.model.User;
import com.linguamastery.api.model.Word;
import com.linguamastery.api.model.WordBook;
import com.linguamastery.api.service.BuiltinBookService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.mock.mockito.SpyBean;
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

    @SpyBean
    private BuiltinBookService builtinBookService;

    @Test
    @DisplayName("驗證 Email 後自動拿到日文、英文各一本，且內容正確")
    void newUserGetsOneBookPerLanguage() throws Exception {
        User owner = createUnverifiedUser();

        verifyEmail(owner);

        List<WordBook> books = wordBookRepository.findByUserIdOrderByCreatedAtDesc(owner.getId());
        assertThat(books).extracting(WordBook::getLanguage)
                .containsExactlyInAnyOrder(Language.JAPANESE, Language.ENGLISH);
        for (WordBook book : books) {
            List<Word> words = wordRepository.findByBookIdOrderByCreatedAtDesc(book.getId());
            assertThat(words).hasSizeGreaterThan(300).allSatisfy(w -> {
                assertThat(w.getTranslation()).isNotBlank();
                assertThat(w.getLanguage()).isEqualTo(book.getLanguage());
                assertThat(w.getLevel().getLanguage()).isEqualTo(book.getLanguage());
            });
            assertThat(words).extracting(Word::getWord).doesNotHaveDuplicates();
            // 翻譯重複時，選擇題會出現兩個一樣的選項
            assertThat(words).extracting(Word::getTranslation).doesNotHaveDuplicates();
        }
        Word meet = wordRepository.findByBookIdOrderByCreatedAtDesc(bookIn(books, Language.JAPANESE)).get(1);
        assertThat(meet.getWord()).isEqualTo("会う");
        assertThat(meet.getReading()).isEqualTo("あう");
        assertThat(meet.getTranslation()).isEqualTo("見面；遇見");
    }

    @Test
    @DisplayName("內建單字本加入失敗時，Email 仍驗證成功")
    void verificationSurvivesBuiltinFailure() throws Exception {
        User owner = createUnverifiedUser();
        doThrow(new IllegalStateException("boom")).when(builtinBookService).addAll(anyString());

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
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[0].added").value(true))
                .andExpect(jsonPath("$[1].added").value(false));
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

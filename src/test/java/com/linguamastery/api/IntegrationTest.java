package com.linguamastery.api;

import com.linguamastery.api.model.Language;
import com.linguamastery.api.model.User;
import com.linguamastery.api.model.Word;
import com.linguamastery.api.model.WordBook;
import com.linguamastery.api.repository.UserRepository;
import com.linguamastery.api.repository.WordBookRepository;
import com.linguamastery.api.repository.WordRepository;
import com.linguamastery.api.service.EmailService;
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.UUID;

@SpringBootTest(properties = {
        "jwt.secret=test-only-secret-0123456789-0123456789",
        "resend.api-key=re_test",
        "app.mail.from=test@example.test"
})
@AutoConfigureMockMvc
@Import(TestClock.Config.class)
abstract class IntegrationTest {

    private static final EmbeddedPostgres POSTGRES = startPostgres();

    private static EmbeddedPostgres startPostgres() {
        try {
            return EmbeddedPostgres.builder().setLocaleConfig("locale", "C").start();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> POSTGRES.getJdbcUrl("postgres", "postgres"));
        registry.add("spring.datasource.username", () -> "postgres");
        registry.add("spring.datasource.password", () -> "");
    }

    @Autowired
    protected MockMvc mvc;
    @Autowired
    protected UserRepository userRepository;
    @Autowired
    protected WordBookRepository wordBookRepository;
    @Autowired
    protected WordRepository wordRepository;
    @Autowired
    protected TestClock clock;
    @MockitoBean
    protected EmailService emailService;

    @BeforeEach
    void resetClock() {
        clock.reset();
    }

    protected User createUser(boolean emailVerified) {
        User user = new User();
        user.setEmail(UUID.randomUUID() + "@example.test");
        user.setPassword("unused");
        user.setEmailVerified(emailVerified);
        return userRepository.save(user);
    }

    protected WordBook createBook(User owner) {
        WordBook book = new WordBook();
        book.setUser(owner);
        book.setName("日文");
        book.setLanguage(Language.JAPANESE);
        return wordBookRepository.save(book);
    }

    protected Word createWord(WordBook book, String text) {
        Word word = new Word();
        word.setBook(book);
        word.setWord(text);
        word.setTranslation(text);
        word.setLanguage(Language.JAPANESE);
        return wordRepository.save(word);
    }
}

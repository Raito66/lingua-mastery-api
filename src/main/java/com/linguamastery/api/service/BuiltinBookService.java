package com.linguamastery.api.service;

import com.linguamastery.api.dto.BuiltinBookResponse;
import com.linguamastery.api.dto.WordBookResponse;
import com.linguamastery.api.model.Language;
import com.linguamastery.api.model.User;
import com.linguamastery.api.model.WordBook;
import com.linguamastery.api.model.WordLevel;
import com.linguamastery.api.repository.UserRepository;
import com.linguamastery.api.repository.WordBookRepository;
import com.opencsv.CSVReader;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** 內建單字本：新使用者驗證 Email 後自動加入，既有使用者可自行加入 */
@Service
public class BuiltinBookService {

    private record Entry(String word, String reading, String translation, String example, WordLevel level) {
    }

    private record BuiltinBook(String key, String name, Language language, String source, List<Entry> entries) {
    }

    private final WordBookRepository wordBookRepository;
    private final UserRepository userRepository;
    private final JdbcTemplate jdbcTemplate;
    private final List<BuiltinBook> books;

    public BuiltinBookService(WordBookRepository wordBookRepository, UserRepository userRepository,
                              JdbcTemplate jdbcTemplate) {
        this.wordBookRepository = wordBookRepository;
        this.userRepository = userRepository;
        this.jdbcTemplate = jdbcTemplate;
        // 啟動時就讀檔，清單有誤會直接啟動失敗，不會等到使用者加入時才發現
        this.books = List.of(
                load("jlpt-n5", "日文 N5 單字", Language.JAPANESE, "整理自 open-anki-jlpt-decks（MIT）"),
                load("english-basic", "英文基礎單字", Language.ENGLISH, "LinguaMastery 自編"));
    }

    @Transactional(readOnly = true)
    public List<BuiltinBookResponse> list(String email) {
        Set<String> owned = wordBookRepository.findBuiltinKeysByUserId(getUser(email).getId());
        return books.stream()
                .map(b -> new BuiltinBookResponse(b.key(), b.name(), b.language(), b.entries().size(), b.source(),
                        owned.contains(b.key())))
                .toList();
    }

    @Transactional
    public WordBookResponse add(String email, String key) {
        BuiltinBook builtin = books.stream().filter(b -> b.key().equals(key)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("內建單字本不存在"));
        User user = lockUser(email);
        if (wordBookRepository.findBuiltinKeysByUserId(user.getId()).contains(key)) {
            throw new IllegalArgumentException("已經加入過「" + builtin.name() + "」");
        }
        return WordBookResponse.from(copyTo(user, builtin), builtin.entries().size());
    }

    /** 加入所有尚未擁有的內建單字本 */
    @Transactional
    public void addAll(String email) {
        User user = lockUser(email);
        Set<String> owned = wordBookRepository.findBuiltinKeysByUserId(user.getId());
        books.stream().filter(b -> !owned.contains(b.key())).forEach(b -> copyTo(user, b));
    }

    private WordBook copyTo(User user, BuiltinBook builtin) {
        WordBook book = new WordBook();
        book.setUser(user);
        book.setName(builtin.name());
        book.setLanguage(builtin.language());
        book.setBuiltinKey(builtin.key());
        wordBookRepository.saveAndFlush(book);

        // 主鍵是 IDENTITY，JPA 只能逐筆新增，改用 JDBC 批次一次送出
        LocalDateTime now = LocalDateTime.now().truncatedTo(ChronoUnit.MILLIS);
        List<Entry> entries = builtin.entries();
        List<Object[]> rows = new ArrayList<>(entries.size());
        for (int i = 0; i < entries.size(); i++) {
            Entry e = entries.get(i);
            // 單字列表依建立時間由新到舊排，逐筆減 1 毫秒才會照清單順序顯示
            rows.add(new Object[]{book.getId(), e.word(), e.reading(), e.translation(), e.example(), e.level().name(),
                    builtin.language().name(), Timestamp.valueOf(now.minus(i, ChronoUnit.MILLIS))});
        }
        jdbcTemplate.batchUpdate("INSERT INTO words (book_id, word, reading, translation, example, level, language, created_at)"
                + " VALUES (?, ?, ?, ?, ?, ?, ?, ?)", rows);
        return book;
    }

    private static BuiltinBook load(String key, String name, Language language, String source) {
        try (var reader = new CSVReader(new InputStreamReader(
                new ClassPathResource("builtin/" + key + ".csv").getInputStream(), StandardCharsets.UTF_8))) {
            List<Entry> entries = reader.readAll().stream().skip(1)
                    .map(r -> new Entry(r[0], blankToNull(r[1]), r[2], blankToNull(r[3]), WordLevel.valueOf(r[4])))
                    .toList();
            return new BuiltinBook(key, name, language, source, entries);
        } catch (Exception e) {
            throw new IllegalStateException("內建單字本讀取失敗：" + key, e);
        }
    }

    private static String blankToNull(String value) {
        return value.isBlank() ? null : value;
    }

    /** 鎖住使用者再檢查是否已擁有，避免同時送出兩次而重複加入 */
    private User lockUser(String email) {
        return userRepository.findWithLockByEmail(email)
                .orElseThrow(() -> new UsernameNotFoundException("使用者不存在"));
    }

    private User getUser(String email) {
        return userRepository.findByEmail(email)
                .orElseThrow(() -> new UsernameNotFoundException("使用者不存在"));
    }
}

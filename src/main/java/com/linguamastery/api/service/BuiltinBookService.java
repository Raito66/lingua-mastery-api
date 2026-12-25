package com.linguamastery.api.service;

import com.linguamastery.api.dto.BuiltinBookResponse;
import com.linguamastery.api.dto.BuiltinWordResponse;
import com.linguamastery.api.dto.SourceLink;
import com.linguamastery.api.dto.WordBookResponse;
import com.linguamastery.api.model.Language;
import com.linguamastery.api.model.User;
import com.linguamastery.api.model.Word;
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
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/** 單字庫：新使用者驗證 Email 後自動拿到入門的兩本，其他由使用者自己從單字庫加入 */
@Service
public class BuiltinBookService {

    private record Entry(String word, String reading, String translation, String example, WordLevel level) {
    }

    /** starter 表示新使用者會自動拿到 */
    private record BuiltinBook(String key, String name, Language language, String description, String source,
                               List<SourceLink> links, boolean starter, List<Entry> entries) {
    }

    private static final String JLPT_SOURCE = "單字整理自 Jonathan Waller 的 tanos.co.uk（CC BY）與 open-anki-jlpt-decks（MIT），"
            + "由 LinguaMastery 校正並加上中文翻譯和例句";
    private static final List<SourceLink> JLPT_LINKS = List.of(
            // tanos.co.uk 目前連不上，連到網頁庫存檔；第二個是作者自己的授權說明
            new SourceLink("tanos.co.uk", "https://web.archive.org/web/20260904233016/http://www.tanos.co.uk/jlpt/"),
            new SourceLink("CC BY 授權", "https://web.archive.org/web/20260809155544/https://www.tanos.co.uk/jlpt/sharing/"),
            new SourceLink("open-anki-jlpt-decks", "https://github.com/jamsinclair/open-anki-jlpt-decks"),
            new SourceLink("MIT 授權", "https://github.com/jamsinclair/open-anki-jlpt-decks/blob/main/LICENSE"));

    private static final int PREVIEW_WORDS = 20;

    private final WordBookRepository wordBookRepository;
    private final UserRepository userRepository;
    private final JdbcTemplate jdbcTemplate;
    private final List<BuiltinBook> books;
    private final Map<String, String> examples;

    public BuiltinBookService(WordBookRepository wordBookRepository, UserRepository userRepository,
                              JdbcTemplate jdbcTemplate) {
        this.wordBookRepository = wordBookRepository;
        this.userRepository = userRepository;
        this.jdbcTemplate = jdbcTemplate;
        // 啟動時就讀檔，清單有誤會直接啟動失敗，不會等到使用者加入時才發現
        this.books = List.of(
                load("jlpt-n5", "日文 N5 單字", Language.JAPANESE, "日檢最基礎的單字，學完五十音就能開始",
                        JLPT_SOURCE, JLPT_LINKS, true),
                load("jlpt-n4", "日文 N4 單字", Language.JAPANESE, "接在 N5 之後的基礎單字",
                        JLPT_SOURCE, JLPT_LINKS, false),
                load("english-basic", "英文基礎單字", Language.ENGLISH, "生活與職場常用字",
                        "LinguaMastery 自編", List.of(), true),
                load("toeic-service-list", "多益核心單字", Language.ENGLISH, "多益教材最常出現的單字，從最常見的開始排",
                        "改作自 Browne, C., Culligan, B. (2013) 的 TOEIC Service List 1.2，由 LinguaMastery 加上中文翻譯和例句。"
                                + "這本單字本同樣以 CC BY-SA 4.0 授權",
                        List.of(new SourceLink("TOEIC Service List", "https://www.newgeneralservicelist.com/toeic-service-list"),
                                new SourceLink("CC BY-SA 4.0 授權", "https://creativecommons.org/licenses/by-sa/4.0/deed.zh-hant")),
                        false));
        this.examples = books.stream().flatMap(b -> b.entries().stream()
                        .map(e -> Map.entry(exampleKey(b.key(), e.word()), e.example())))
                .collect(Collectors.toUnmodifiableMap(Map.Entry::getKey, Map.Entry::getValue));
    }

    @Transactional(readOnly = true)
    public List<BuiltinBookResponse> list(String email) {
        Set<String> owned = wordBookRepository.findBuiltinKeysByUserId(getUser(email).getId());
        return books.stream()
                .map(b -> new BuiltinBookResponse(b.key(), b.name(), b.language(), b.entries().size(), b.description(),
                        b.source(), b.links(), owned.contains(b.key())))
                .toList();
    }

    /** 加入前先看內容：清單的前幾個單字 */
    public List<BuiltinWordResponse> preview(String key) {
        return find(key).entries().stream().limit(PREVIEW_WORDS)
                .map(e -> new BuiltinWordResponse(e.word(), e.reading(), e.translation(), e.example()))
                .toList();
    }

    /** 早期加入的單字本沒有例句或例句翻譯，顯示時補上；使用者自己寫的例句、清空的例句（空字串）不動 */
    public String exampleFor(Word word) {
        String own = word.getExample();
        String key = word.getBook().getBuiltinKey();
        String builtin = key == null ? null : examples.get(exampleKey(key, word.getWord()));
        if (builtin == null) return own;
        return own == null || builtin.startsWith(own + "\n") ? builtin : own;
    }

    private static String exampleKey(String bookKey, String word) {
        return bookKey + "\n" + word;
    }

    @Transactional
    public WordBookResponse add(String email, String key) {
        BuiltinBook builtin = find(key);
        User user = lockUser(email);
        if (wordBookRepository.findBuiltinKeysByUserId(user.getId()).contains(key)) {
            throw new IllegalArgumentException("已經加入過「" + builtin.name() + "」");
        }
        return WordBookResponse.from(copyTo(user, builtin), builtin.entries().size());
    }

    /** 加入新使用者預設就有、且尚未擁有的單字本 */
    @Transactional
    public void addStarterBooks(String email) {
        User user = lockUser(email);
        Set<String> owned = wordBookRepository.findBuiltinKeysByUserId(user.getId());
        books.stream().filter(b -> b.starter() && !owned.contains(b.key())).forEach(b -> copyTo(user, b));
    }

    private BuiltinBook find(String key) {
        return books.stream().filter(b -> b.key().equals(key)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("內建單字本不存在"));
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
            rows.add(new Object[]{book.getId(), e.word(), e.reading(), e.translation(), e.example(),
                    e.level() == null ? null : e.level().name(), builtin.language().name(), Timestamp.valueOf(now.minus(i, ChronoUnit.MILLIS))});
        }
        jdbcTemplate.batchUpdate("INSERT INTO words (book_id, word, reading, translation, example, level, language, created_at)"
                + " VALUES (?, ?, ?, ?, ?, ?, ?, ?)", rows);
        return book;
    }

    private static BuiltinBook load(String key, String name, Language language, String description, String source,
                                    List<SourceLink> links, boolean starter) {
        try (var reader = new CSVReader(new InputStreamReader(
                new ClassPathResource("builtin/" + key + ".csv").getInputStream(), StandardCharsets.UTF_8))) {
            List<Entry> entries = reader.readAll().stream().skip(1)
                    .map(r -> new Entry(r[0], blankToNull(r[1]), r[2], r[3] + "\n" + r[5], // 例句換行後接中文翻譯
                           
                            r[4].isBlank() ? null : WordLevel.valueOf(r[4])))
                    .toList();
            return new BuiltinBook(key, name, language, description, source, links, starter, entries);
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

package com.linguamastery.api.service;

import com.linguamastery.api.dto.ImportResultResponse;
import com.linguamastery.api.dto.WordRequest;
import com.linguamastery.api.dto.WordResponse;
import com.linguamastery.api.model.User;
import com.linguamastery.api.model.Word;
import com.linguamastery.api.model.WordBook;
import com.linguamastery.api.model.WordLevel;
import com.linguamastery.api.repository.StudyLogRepository;
import com.linguamastery.api.repository.UserRepository;
import com.linguamastery.api.repository.UserWordStatusRepository;
import com.linguamastery.api.repository.WordBookRepository;
import com.linguamastery.api.repository.WordRepository;
import com.linguamastery.api.repository.WordReviewRepository;
import com.opencsv.CSVReaderBuilder;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.ByteBuffer;
import java.nio.charset.Charset;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;

@Service
@RequiredArgsConstructor
public class WordService {

    private static final Logger log = LoggerFactory.getLogger(WordService.class);

    private final WordRepository wordRepository;
    private final WordBookRepository wordBookRepository;
    private final UserRepository userRepository;
    private final UserWordStatusRepository statusRepository;
    private final StudyLogRepository studyLogRepository;
    private final WordReviewRepository wordReviewRepository;
    private final WordResponseMapper wordResponseMapper;

    @Transactional(readOnly = true)
    public List<WordResponse> getWords(String email, Long bookId) {
        User user = getUser(email);
        WordBook book = wordBookRepository.findById(bookId)
                .orElseThrow(() -> new IllegalArgumentException("單字本不存在"));
        if (!book.getUser().getId().equals(user.getId())) {
            throw new SecurityException("無權限操作此資源");
        }

        return wordResponseMapper.toResponses(user.getId(), bookId, wordRepository.findByBookIdOrderByCreatedAtDesc(bookId));
    }

    @Transactional
    public WordResponse addWord(String email, Long bookId, WordRequest request) {
        WordBook book = getBookForUser(email, bookId);
        if (wordRepository.existsByBookIdAndWord(bookId, request.getWord().trim())) {
            throw new IllegalArgumentException("「" + request.getWord().trim() + "」已存在於此單字本");
        }

        Word word = new Word();
        word.setBook(book);
        applyRequest(word, request);
        if (roomLeft(book) == 0 || bytesLeft(book) < bytes(word)) {
            throw new IllegalArgumentException(FULL);
        }

        return WordResponse.from(wordRepository.save(word), 0, false);
    }

    @Transactional
    public WordResponse updateWord(String email, Long wordId, WordRequest request) {
        Word word = wordRepository.findById(wordId)
                .orElseThrow(() -> new IllegalArgumentException("單字不存在"));

        validateOwnership(email, word);
        int before = bytes(word);
        long bytesLeft = bytesLeft(word.getBook());
        applyRequest(word, request);
        int added = bytes(word) - before;
        if (added > 0 && added > bytesLeft) {
            throw new IllegalArgumentException(FULL);
        }

        return wordResponseMapper.toResponse(getUser(email).getId(), wordRepository.save(word));
    }

    private static final int MAX_IMPORT_ROWS = 500;
    /** 一筆資料最多跨幾行。引號沒關時解析器會把後面全部當成同一筆，每多一行就重抄一次，大檔案會耗盡 CPU */
    private static final int MAX_LINES_PER_ROW = 50;
    /** 列表和選擇題會一次載入整本，太多會用光記憶體 */
    static final int MAX_WORDS_PER_BOOK = 3_000;
    static final int MAX_WORDS_PER_USER = 20_000;
    static final int MAX_BYTES_PER_BOOK = 1_500_000; // UTF-8，約 50 萬個中文字
    private static final String FULL = "單字本放不下了（每本最多 " + MAX_WORDS_PER_BOOK + " 個單字、約 50 萬字，每個帳號最多 " + MAX_WORDS_PER_USER + " 個單字）";
    /** 正在匯入的使用者。同時匯入多份時，每份都以為還有空間，加起來會超過上限 */
    private final Set<Long> importing = ConcurrentHashMap.newKeySet();

    /**
     * 偵測 CSV 編碼並計算 BOM offset，回傳 [charset, bomByteCount]。
     * 優先檢查 UTF-8 BOM（EF BB BF），再嘗試嚴格 UTF-8 解碼，失敗則 fallback 至 Windows-31J（Shift-JIS）。
     */
    private static Object[] detectCharsetAndBom(byte[] bytes) {
        if (bytes.length >= 3
                && bytes[0] == (byte) 0xEF
                && bytes[1] == (byte) 0xBB
                && bytes[2] == (byte) 0xBF) {
            return new Object[]{ StandardCharsets.UTF_8, 3 };
        }
        try {
            CharsetDecoder decoder = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT);
            decoder.decode(ByteBuffer.wrap(bytes));
            return new Object[]{ StandardCharsets.UTF_8, 0 };
        } catch (Exception e) {
            return new Object[]{ Charset.forName("Windows-31J"), 0 }; // Shift-JIS（日文 Windows Excel 預設）
        }
    }

    // 不標 @Transactional：每行呼叫 wordRepository.save() 各自帶獨立 transaction，
    // 確保部分失敗不會 rollback 已成功的行。
    public ImportResultResponse importWords(String email, Long bookId, MultipartFile file) throws IOException {
        WordBook book = getBookForUser(email, bookId);
        Long userId = book.getUser().getId();
        if (!importing.add(userId)) {
            throw new IllegalArgumentException("上一份檔案還在匯入，請稍後再試");
        }
        try {
            return importInto(book, file);
        } finally {
            importing.remove(userId);
        }
    }

    private ImportResultResponse importInto(WordBook book, MultipartFile file) throws IOException {
        long room = roomLeft(book);
        long bytesLeft = bytesLeft(book);
        int success = 0;
        int failed = 0;
        List<String> errors = new ArrayList<>();

        byte[] bytes = file.getBytes();
        Object[] charsetAndBom = detectCharsetAndBom(bytes);
        Charset charset = (Charset) charsetAndBom[0];
        int offset = ((Number) charsetAndBom[1]).intValue();

        try (var reader = new CSVReaderBuilder(
                new InputStreamReader(
                        new ByteArrayInputStream(bytes, offset, bytes.length - offset), charset))
                .withSkipLines(1)   // 跳過表頭
                .withMultilineLimit(MAX_LINES_PER_ROW)
                .build()) {

            int lineNum = 1;       // 第 1 行為表頭（已跳過），從第 2 行開始計
            int rowsRead = 0;
            while (true) {
                lineNum++;
                String[] row;
                try {
                    row = reader.readNext();
                    if (row == null) break;
                } catch (Exception e) {
                    failed++;
                    errors.add("第 " + lineNum + " 行：CSV 格式錯誤（可能是引號沒有成對），後面的資料沒有匯入");
                    break;
                }
                rowsRead++;
                if (rowsRead > MAX_IMPORT_ROWS) {
                    errors.add("已達最大匯入上限（" + MAX_IMPORT_ROWS + " 筆），後續資料已略過");
                    break;
                }
                if (success >= room) {
                    errors.add(FULL + "，後續資料已略過");
                    break;
                }
                try {
                    if (row.length < 3) {
                        throw new IllegalArgumentException("欄位不足（需要 word, reading, translation）");
                    }
                    String wordStr    = row[0].trim();
                    String reading    = row[1].trim();
                    String translation = row[2].trim();
                    String example    = row.length > 3 ? row[3].trim() : "";
                    String levelStr   = row.length > 4 ? row[4].trim() : "";

                    if (wordStr.isEmpty())    throw new IllegalArgumentException("word 不能為空");
                    if (translation.isEmpty()) throw new IllegalArgumentException("translation 不能為空");
                    if (wordStr.length() > WordRequest.MAX_TEXT || reading.length() > WordRequest.MAX_TEXT
                            || translation.length() > WordRequest.MAX_TEXT) {
                        throw new IllegalArgumentException("單字、讀音、翻譯最多 " + WordRequest.MAX_TEXT + " 個字");
                    }
                    if (example.length() > WordRequest.MAX_EXAMPLE) {
                        throw new IllegalArgumentException("例句最多 " + WordRequest.MAX_EXAMPLE + " 個字");
                    }
                    if (wordRepository.existsByBookIdAndWord(book.getId(), wordStr)) {
                        throw new IllegalArgumentException("單字已存在：" + wordStr);
                    }

                    WordLevel level = null;
                    if (!levelStr.isEmpty()) {
                        try {
                            level = WordLevel.valueOf(levelStr.toUpperCase());
                        } catch (IllegalArgumentException e) {
                            throw new IllegalArgumentException("不合法的 level 值：" + levelStr);
                        }
                        if (level.getLanguage() != book.getLanguage()) {
                            throw new IllegalArgumentException("等級 " + level + " 與單字本語言不符");
                        }
                    }

                    Word word = new Word();
                    word.setBook(book);
                    word.setWord(wordStr);
                    word.setReading(reading.isEmpty() ? null : reading);
                    word.setTranslation(translation);
                    word.setExample(example.isEmpty() ? null : example);
                    word.setLevel(level);
                    word.setLanguage(book.getLanguage());
                    if (bytes(word) > bytesLeft) {
                        errors.add(FULL + "，後續資料已略過");
                        break;
                    }
                    wordRepository.save(word);
                    bytesLeft -= bytes(word);
                    success++;

                } catch (IllegalArgumentException e) {
                    failed++;
                    errors.add("第 " + lineNum + " 行：" + e.getMessage());
                } catch (RuntimeException e) {
                    log.warn("匯入單字失敗", e); // 資料庫錯誤含 SQL 內容，不回傳給使用者
                    failed++;
                    errors.add("第 " + lineNum + " 行：儲存失敗");
                }
            }
        }

        return new ImportResultResponse(success + failed, success, failed, errors);
    }

    @Transactional
    public void deleteWord(String email, Long wordId) {
        Word word = wordRepository.findById(wordId)
                .orElseThrow(() -> new IllegalArgumentException("單字不存在"));

        validateOwnership(email, word);
        deleteHistory(List.of(wordId));
        wordRepository.delete(word);
    }

    @Transactional
    public void deleteWords(String email, List<Long> wordIds) {
        if (wordIds == null || wordIds.isEmpty()) {
            throw new IllegalArgumentException("請至少選擇一個單字");
        }
        if (wordIds.size() > 100) {
            throw new IllegalArgumentException("每次最多刪除 100 個單字");
        }
        User user = getUser(email);
        List<Word> words = wordRepository.findAllById(wordIds);
        words.forEach(word -> {
            if (!word.getBook().getUser().getId().equals(user.getId())) {
                throw new SecurityException("無權限操作此資源");
            }
        });
        deleteHistory(words.stream().map(Word::getId).toList());
        wordRepository.deleteAll(words);
    }

    /** 練習紀錄、複習排程、熟練度都有外鍵指向 words，必須先刪 */
    private void deleteHistory(List<Long> wordIds) {
        studyLogRepository.deleteByWordIds(wordIds);
        wordReviewRepository.deleteByWordIds(wordIds);
        statusRepository.deleteByWordIds(wordIds);
    }

    /** 這本單字本還能加幾個單字 */
    private long roomLeft(WordBook book) {
        return Math.max(0, Math.min(MAX_WORDS_PER_BOOK - wordRepository.countByBookId(book.getId()),
                MAX_WORDS_PER_USER - wordRepository.countByBookUserId(book.getUser().getId())));
    }

    /** 這本單字本還能加多少內容 */
    private long bytesLeft(WordBook book) {
        return MAX_BYTES_PER_BOOK - wordRepository.countBytesByBookId(book.getId());
    }

    private static int bytes(Word word) {
        return Stream.of(word.getWord(), word.getReading(), word.getTranslation(), word.getExample())
                .filter(Objects::nonNull).mapToInt(text -> text.getBytes(StandardCharsets.UTF_8).length).sum();
    }

    private void applyRequest(Word word, WordRequest request) {
        word.setWord(request.getWord().trim());
        word.setReading(request.getReading() != null ? request.getReading().trim() : null);
        word.setTranslation(request.getTranslation().trim());
        word.setExample(request.getExample() != null ? request.getExample().trim() : null);
        word.setLevel(request.getLevel());
        word.setLanguage(request.getLanguage());
    }

    private WordBook getBookForUser(String email, Long bookId) {
        User user = getUser(email);
        WordBook book = wordBookRepository.findById(bookId)
                .orElseThrow(() -> new IllegalArgumentException("單字本不存在"));

        if (!book.getUser().getId().equals(user.getId())) {
            throw new SecurityException("無權限操作此資源");
        }
        return book;
    }

    private void validateOwnership(String email, Word word) {
        User user = getUser(email);
        if (!word.getBook().getUser().getId().equals(user.getId())) {
            throw new SecurityException("無權限操作此資源");
        }
    }

    private User getUser(String email) {
        return userRepository.findByEmail(email)
                .orElseThrow(() -> new UsernameNotFoundException("使用者不存在"));
    }
}

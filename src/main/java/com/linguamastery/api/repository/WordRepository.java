package com.linguamastery.api.repository;

import com.linguamastery.api.model.Word;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface WordRepository extends JpaRepository<Word, Long> {
    List<Word> findByBookIdOrderByCreatedAtDesc(Long bookId);
    long countByBookId(Long bookId);

    /** 整本的 [單字 id, 翻譯]，選擇題找錯誤選項用，不必載入例句等其他內容 */
    @Query("SELECT w.id, w.translation FROM Word w WHERE w.book.id = :bookId")
    List<Object[]> findTranslationsByBookId(@Param("bookId") Long bookId);

    long countByBookUserId(Long userId);

    @Query("SELECT COALESCE(SUM(OCTET_LENGTH(w.word) + OCTET_LENGTH(w.translation) + COALESCE(OCTET_LENGTH(w.reading), 0) + COALESCE(OCTET_LENGTH(w.example), 0)), 0) FROM Word w WHERE w.book.id = :bookId")
    long countBytesByBookId(@Param("bookId") Long bookId);
    boolean existsByBookIdAndWord(Long bookId, String word);

    @Query(value = "SELECT * FROM words WHERE book_id = :bookId ORDER BY RANDOM() LIMIT :limit", nativeQuery = true)
    List<Word> findRandomWordsByBookId(@Param("bookId") Long bookId, @Param("limit") int limit);

    /** 取得尚未加入 SRS 的新單字（使用者從未複習過），依加入單字本的順序 */
    @Query("SELECT w FROM Word w WHERE w.book.id = :bookId AND w.id NOT IN (SELECT wr.word.id FROM WordReview wr WHERE wr.user.id = :userId) ORDER BY w.id")
    List<Word> findNewWordsForReview(@Param("bookId") Long bookId, @Param("userId") Long userId, Pageable pageable);

    /** 計算尚未加入 SRS 的新單字數量（單一書本，僅在單本統計時使用） */
    @Query("SELECT COUNT(w) FROM Word w WHERE w.book.id = :bookId AND w.id NOT IN (SELECT wr.word.id FROM WordReview wr WHERE wr.user.id = :userId)")
    long countNewWordsForReview(@Param("bookId") Long bookId, @Param("userId") Long userId);

    /** 批次統計多本書的新單字數量，避免 N×Query（回傳 [bookId, count] 陣列） */
    @Query("SELECT w.book.id, COUNT(w) FROM Word w WHERE w.book.id IN :bookIds AND w.id NOT IN (SELECT wr.word.id FROM WordReview wr WHERE wr.user.id = :userId) GROUP BY w.book.id")
    List<Object[]> countNewWordsByBookIdsForUser(@Param("bookIds") List<Long> bookIds, @Param("userId") Long userId);

    /** 從使用者的其他書隨機取單字，用於選擇題補足錯誤選項 */
    @Query(value = "SELECT w.* FROM words w JOIN word_books wb ON w.book_id = wb.id WHERE wb.user_id = :userId AND w.book_id != :bookId ORDER BY RANDOM() LIMIT :limit", nativeQuery = true)
    List<Word> findRandomWordsFromOtherBooks(@Param("userId") Long userId, @Param("bookId") Long bookId, @Param("limit") int limit);

    @Modifying
    @Query("DELETE FROM Word w WHERE w.book.id = :bookId")
    void deleteByBookId(@Param("bookId") Long bookId);
}

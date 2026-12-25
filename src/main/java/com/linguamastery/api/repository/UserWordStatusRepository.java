package com.linguamastery.api.repository;

import com.linguamastery.api.model.UserWordStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface UserWordStatusRepository extends JpaRepository<UserWordStatus, Long> {

    Optional<UserWordStatus> findByUserIdAndWordId(Long userId, Long wordId);

    /** 批次取得某書所有單字的熟練度，避免 N+1 查詢，回傳 [單字 id, 等級] */
    @Query("SELECT s.word.id, s.level FROM UserWordStatus s WHERE s.user.id = :userId AND s.word.book.id = :bookId")
    List<Object[]> findLevelsByUserIdAndBookId(@Param("userId") Long userId, @Param("bookId") Long bookId);

    /** 回傳 [level, count] 陣列，用於計算每本書的熟練度分布 */
    @Query("SELECT s.level, COUNT(s) FROM UserWordStatus s WHERE s.user.id = :userId AND s.word.book.id = :bookId GROUP BY s.level")
    List<Object[]> countByLevelForUserAndBook(@Param("userId") Long userId, @Param("bookId") Long bookId);

    @Modifying
    @Query("DELETE FROM UserWordStatus s WHERE s.word.book.id = :bookId")
    void deleteByBookId(@Param("bookId") Long bookId);

    @Modifying
    @Query("DELETE FROM UserWordStatus s WHERE s.word.id IN :wordIds")
    void deleteByWordIds(@Param("wordIds") List<Long> wordIds);
}

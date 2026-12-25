package com.linguamastery.api.repository;

import com.linguamastery.api.model.WordBook;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Set;

public interface WordBookRepository extends JpaRepository<WordBook, Long> {
    List<WordBook> findByUserIdOrderByCreatedAtDesc(Long userId);
    long countByUserId(Long userId);

    /** 使用者已加入的內建單字本代號 */
    @Query("SELECT b.builtinKey FROM WordBook b WHERE b.user.id = :userId AND b.builtinKey IS NOT NULL")
    Set<String> findBuiltinKeysByUserId(@Param("userId") Long userId);
}

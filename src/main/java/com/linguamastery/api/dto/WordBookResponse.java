package com.linguamastery.api.dto;

import com.linguamastery.api.model.Language;
import com.linguamastery.api.model.WordBook;
import lombok.Data;

import java.time.LocalDateTime;

@Data
public class WordBookResponse {
    private Long id;
    private String name;
    private Language language;
    private long wordCount;
    private LocalDateTime createdAt;

    public static WordBookResponse from(WordBook book, long wordCount) {
        WordBookResponse response = new WordBookResponse();
        response.setId(book.getId());
        response.setName(book.getName());
        response.setLanguage(book.getLanguage());
        response.setWordCount(wordCount);
        response.setCreatedAt(book.getCreatedAt());
        return response;
    }
}

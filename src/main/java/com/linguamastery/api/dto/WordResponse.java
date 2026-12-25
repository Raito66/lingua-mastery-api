package com.linguamastery.api.dto;

import com.linguamastery.api.model.Language;
import com.linguamastery.api.model.Word;
import com.linguamastery.api.model.WordLevel;
import lombok.Data;

import java.time.LocalDateTime;

@Data
public class WordResponse {
    private Long id;
    private String word;
    private String reading;
    private String translation;
    private String example;
    private WordLevel level;
    private Language language;
    private LocalDateTime createdAt;
    private int proficiencyLevel; // 0=未學習 1=學習中 2=已熟悉 3=已精通
    private Creature creature;

    public static WordResponse from(Word word, int proficiencyLevel, boolean hungry) {
        WordResponse response = new WordResponse();
        response.setId(word.getId());
        response.setWord(word.getWord());
        response.setReading(word.getReading());
        response.setTranslation(word.getTranslation());
        response.setExample(word.getExample());
        response.setLevel(word.getLevel());
        response.setLanguage(word.getLanguage());
        response.setCreatedAt(word.getCreatedAt());
        response.setProficiencyLevel(proficiencyLevel);
        response.setCreature(Creature.of(word.getId(), proficiencyLevel, hungry));
        return response;
    }
}

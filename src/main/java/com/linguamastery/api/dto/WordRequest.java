package com.linguamastery.api.dto;

import com.linguamastery.api.model.Language;
import com.linguamastery.api.model.WordLevel;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class WordRequest {

    public static final int MAX_TEXT = 255;
    public static final int MAX_EXAMPLE = 2000;

    @NotBlank
    @Size(max = MAX_TEXT, message = "單字最多 255 個字")
    private String word;

    @Size(max = MAX_TEXT, message = "讀音最多 255 個字")
    private String reading;

    @NotBlank
    @Size(max = MAX_TEXT, message = "翻譯最多 255 個字")
    private String translation;

    @Size(max = MAX_EXAMPLE, message = "例句最多 2000 個字")
    private String example;

    private WordLevel level;

    @NotNull
    private Language language;
}

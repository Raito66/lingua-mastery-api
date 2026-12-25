package com.linguamastery.api.model;

public enum WordLevel {
    // 日文 JLPT 等級（N5 最基礎 → N1 最高級）
    JLPT_N5, JLPT_N4, JLPT_N3, JLPT_N2, JLPT_N1,
    // 英文 TOEIC 等級
    TOEIC_300, TOEIC_300_500, TOEIC_500_700, TOEIC_700_900, TOEIC_900PLUS;

    public Language getLanguage() {
        return name().startsWith("JLPT") ? Language.JAPANESE : Language.ENGLISH;
    }
}

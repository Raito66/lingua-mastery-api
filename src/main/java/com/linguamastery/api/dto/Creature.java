package com.linguamastery.api.dto;

/**
 * 單字養成的生物。種類由單字 id 決定，階段就是熟練度等級，因此不需另外存資料。
 *
 * @param stage  0=蛋 1=幼體 2=成體 3=傳說
 * @param hungry 已到複習日，等著被餵
 */
public record Creature(String emoji, int stage, boolean hungry) {

    private static final String EGG = "🥚";

    /** 每種生物的幼體、成體、傳說。調整順序或數量會讓使用者養的生物變成別種，只能修改既有項目的圖案 */
    private static final String[][] SPECIES = {
            {"🐣", "🐔", "🦚"},
            {"🐛", "🦋", "🧚"},
            {"🦎", "🐊", "🐉"},
            {"🐟", "🐬", "🐳"},
            {"🐱", "🐈", "🦁"},
            {"🐶", "🐕", "🐺"},
            {"🐴", "🐎", "🦄"},
            {"🐥", "🦆", "🦢"},
            {"🐸", "🐢", "🦕"},
            {"🦐", "🦀", "🐙"},
    };

    public static Creature of(long wordId, int stage, boolean hungry) {
        String emoji = stage == 0 ? EGG : SPECIES[(int) (wordId % SPECIES.length)][stage - 1];
        return new Creature(emoji, stage, hungry);
    }
}

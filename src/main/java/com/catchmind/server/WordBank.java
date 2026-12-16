package com.catchmind.server;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Random;

public class WordBank {

    public enum Theme {
        FOOD,
        ANIMAL,
        OBJECT,
        VEHICLE,
        SPACE,
        NATURE,
        SPORTS,
        INSTRUMENT,
        JOB,
        CHARACTER;

        public static Optional<Theme> fromCode(String code) {
            if (code == null || code.isBlank()) {
                return Optional.empty();
            }
            try {
                return Optional.of(Theme.valueOf(code.trim().toUpperCase(Locale.ROOT)));
            } catch (IllegalArgumentException e) {
                return Optional.empty();
            }
        }
    }

    private static final char[] CHOSUNG = {
        'ㄱ', 'ㄲ', 'ㄴ', 'ㄷ', 'ㄸ', 'ㄹ', 'ㅁ', 'ㅂ', 'ㅃ',
        'ㅅ', 'ㅆ', 'ㅇ', 'ㅈ', 'ㅉ', 'ㅊ', 'ㅋ', 'ㅌ', 'ㅍ', 'ㅎ'
    };

    private static final Map<Theme, List<String>> WORDS_BY_THEME = new EnumMap<>(Theme.class);
    private static final List<String> ALL_WORDS;

    static {
        WORDS_BY_THEME.put(Theme.FOOD, List.of(
            // 기존 32개
            "사과", "바나나", "수박", "딸기", "포도", "파인애플", "고구마", "옥수수",
            "김치찌개", "떡볶이", "비빔밥", "붕어빵", "아이스크림", "햄버거", "피자", "라면",
            "김밥", "초밥", "만두", "삼겹살", "계란말이", "빙수", "솜사탕", "팝콘",
            "샌드위치", "도넛", "케이크", "타코야끼", "복숭아", "오렌지", "당근", "브로콜리",
            // 추가 8개 (총 40개)
            "치킨", "짜장면", "핫도그", "크루아상", "마카롱", "와플", "소시지", "당근케이크"
        ));

        WORDS_BY_THEME.put(Theme.ANIMAL, List.of(
            // 기존 24개
            "강아지", "고양이", "코끼리", "기린", "펭귄", "호랑이", "다람쥐", "돌고래",
            "거북이", "토끼", "사자", "판다", "부엉이", "독수리", "문어", "오징어",
            "해파리", "병아리", "카멜레온", "공룡", "개구리", "나비", "고래", "원숭이",
            // 추가 6개 (총 30개)
            "여우", "늑대", "낙타", "캥거루", "플라밍고", "박쥐"
        ));

        WORDS_BY_THEME.put(Theme.OBJECT, List.of(
            // 기존 28개
            "컴퓨터", "스마트폰", "냉장고", "선풍기", "우산", "안경", "가위", "시계",
            "노트북", "키보드", "마우스", "이어폰", "세탁기", "청소기", "칫솔", "거울",
            "연필", "지우개", "책상", "의자", "침대", "손전등", "현미경", "보물상자",
            "카메라", "망원경", "마이크", "눈사람",
            // 추가 6개 (총 34개)
            "열쇠", "자물쇠", "우체통", "모래시계", "달력", "전구"
        ));

        WORDS_BY_THEME.put(Theme.VEHICLE, List.of(
            // 기존 12개
            "자동차", "비행기", "자전거", "소방차", "헬리콥터", "잠수함", "기차",
            "지하철", "경찰차", "구급차", "열기구", "해적선",
            // 추가 4개 (총 16개)
            "트럭", "버스", "요트", "킥보드"
        ));

        WORDS_BY_THEME.put(Theme.SPACE, List.of(
            // 기존 6개
            "우주선", "로켓", "태양", "초승달", "별똥별", "우주비행사",
            // 추가 8개 (총 14개)
            "행성", "은하", "혜성", "운석", "블랙홀", "인공위성", "달", "토성"
        ));

        WORDS_BY_THEME.put(Theme.NATURE, List.of(
            // 기존 6개
            "무지개", "해바라기", "선인장", "화산", "폭포", "번개",
            // 추가 8개 (총 14개)
            "산", "바다", "섬", "사막", "빙하", "구름", "소용돌이", "단풍"
        ));

        WORDS_BY_THEME.put(Theme.SPORTS, List.of(
            // 기존 8개
            "축구공", "농구공", "야구", "수영", "스키", "태권도", "양궁", "볼링",
            // 추가 6개 (총 14개)
            "배구", "배드민턴", "테니스", "골프", "탁구", "스케이트"
        ));

        WORDS_BY_THEME.put(Theme.INSTRUMENT, List.of(
            // 기존 4개
            "기타", "피아노", "바이올린", "드럼",
            // 추가 10개 (총 14개)
            "플루트", "색소폰", "하프", "첼로", "트럼펫", "트롬본", "실로폰", "리코더", "탬버린", "아코디언"
        ));

        WORDS_BY_THEME.put(Theme.JOB, List.of(
            // 기존 4개
            "소방관", "경찰관", "의사", "요리사",
            // 추가 10개 (총 14개)
            "화가", "선생님", "과학자", "탐정", "농부", "사진작가", "판사", "건축가", "제빵사", "조종사"
        ));

        WORDS_BY_THEME.put(Theme.CHARACTER, List.of(
            // 기존 4개
            "마법사", "해적", "유령", "로봇",
            // 추가 10개 (총 14개)
            "천사", "악마", "드래곤", "인어", "외계인", "유니콘", "왕", "공주", "좀비", "요정"
        ));

        List<String> combined = new ArrayList<>();
        for (Theme theme : Theme.values()) {
            combined.addAll(WORDS_BY_THEME.getOrDefault(theme, List.of()));
        }
        ALL_WORDS = List.copyOf(combined);
    }

    private final Map<Theme, Deque<String>> themeDecks = new EnumMap<>(Theme.class);
    private final Map<Theme, String> lastThemeWord = new EnumMap<>(Theme.class);

    private final Deque<String> allWordsDeck = new ArrayDeque<>();
    private String lastAllWord;

    private final Random random = new Random();

    public WordBank() {
        resetAllDecks();
    }

    public synchronized void resetAllDecks() {
        for (Theme theme : Theme.values()) {
            refillThemeDeck(theme);
        }
        refillAllWordsDeck();
    }

    public synchronized void resetThemeDeck(Theme theme) {
        if (theme != null) {
            refillThemeDeck(theme);
        }
    }

    /**
     * 전체 제시어 풀에서 한 단어 추첨 (NORMAL / SPEED)
     */
    public synchronized String drawWord() {
        if (ALL_WORDS.isEmpty()) {
            throw new IllegalStateException("WordBank is empty.");
        }
        if (allWordsDeck.isEmpty()) {
            refillAllWordsDeck();
        }

        String word = allWordsDeck.pollFirst();
        if (word != null && word.equals(lastAllWord) && !allWordsDeck.isEmpty()) {
            allWordsDeck.addLast(word);
            word = allWordsDeck.pollFirst();
        }

        lastAllWord = word;
        return word;
    }

    /**
     * 선택된 테마 풀에서 한 단어 추첨 (THEME 및 테마전 재출제)
     */
    public synchronized String drawWord(Theme theme) {
        if (theme == null) {
            return drawWord();
        }
        List<String> pool = WORDS_BY_THEME.getOrDefault(theme, List.of());
        if (pool.isEmpty()) {
            throw new IllegalArgumentException("No words registered for theme: " + theme);
        }

        Deque<String> deck = themeDecks.computeIfAbsent(theme, k -> new ArrayDeque<>());
        if (deck.isEmpty()) {
            refillThemeDeck(theme);
            deck = themeDecks.get(theme);
        }

        String word = deck.pollFirst();
        String prev = lastThemeWord.get(theme);

        if (word != null && word.equals(prev) && !deck.isEmpty()) {
            deck.addLast(word);
            word = deck.pollFirst();
        }

        lastThemeWord.put(theme, word);
        return word;
    }

    /**
     * 테마 코드 문자열("FOOD", "NONE", null 등) 기준 추첨 헬퍼
     */
    public synchronized String drawWordByThemeCode(String themeCode) {
        if (themeCode == null || themeCode.isBlank() || "NONE".equalsIgnoreCase(themeCode.trim())) {
            return drawWord();
        }
        Theme theme = Theme.fromCode(themeCode)
                .orElseThrow(() -> new IllegalArgumentException("Invalid theme code: " + themeCode));
        return drawWord(theme);
    }

    // 기존 호출 호환용: 전체 제시어에서 중복 없이 count개 반환
    public static List<String> pickWords(int count) {
        List<String> pool = new ArrayList<>(ALL_WORDS);
        Collections.shuffle(pool);
        return new ArrayList<>(pool.subList(0, Math.min(Math.max(0, count), pool.size())));
    }

    // 특정 테마 제시어에서 중복 없이 count개 반환
    public static List<String> pickWords(Theme theme, int count) {
        if (theme == null) {
            return pickWords(count);
        }
        List<String> pool = new ArrayList<>(WORDS_BY_THEME.getOrDefault(theme, List.of()));
        Collections.shuffle(pool);
        return new ArrayList<>(pool.subList(0, Math.min(Math.max(0, count), pool.size())));
    }

    // 순수 한글 제시어에서 초성 문자열 추출 (예: "사과" -> "ㅅㄱ")
    public static String extractInitials(String word) {
        if (word == null || word.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < word.length(); i++) {
            char ch = word.charAt(i);
            if (ch >= 0xAC00 && ch <= 0xD7A3) {
                int index = (ch - 0xAC00) / (21 * 28);
                sb.append(CHOSUNG[index]);
            } else if (!Character.isWhitespace(ch)) {
                sb.append(ch);
            }
        }
        return sb.toString();
    }

    private void refillThemeDeck(Theme theme) {
        List<String> copy = new ArrayList<>(WORDS_BY_THEME.getOrDefault(theme, List.of()));
        Collections.shuffle(copy, random);
        themeDecks.put(theme, new ArrayDeque<>(copy));
    }

    private void refillAllWordsDeck() {
        List<String> copy = new ArrayList<>(ALL_WORDS);
        Collections.shuffle(copy, random);
        allWordsDeck.clear();
        allWordsDeck.addAll(copy);
    }
}
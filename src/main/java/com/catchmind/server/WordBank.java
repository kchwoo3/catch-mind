package com.catchmind.server;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class WordBank {
    private static final char[] CHOSUNG = {
        'ㄱ', 'ㄲ', 'ㄴ', 'ㄷ', 'ㄸ', 'ㄹ', 'ㅁ', 'ㅂ', 'ㅃ',
        'ㅅ', 'ㅆ', 'ㅇ', 'ㅈ', 'ㅉ', 'ㅊ', 'ㅋ', 'ㅌ', 'ㅍ', 'ㅎ'
    };

    private static final List<String> WORDS = List.of(
        // 과일·채소·음식
        "사과", "바나나", "수박", "딸기", "포도", "파인애플", "고구마", "옥수수",
        "김치찌개", "떡볶이", "비빔밥", "붕어빵", "아이스크림", "햄버거", "피자", "라면",
        "김밥", "초밥", "만두", "삼겹살", "계란말이", "빙수", "솜사탕", "팝콘",
        "샌드위치", "도넛", "케이크", "타코야끼", "복숭아", "오렌지", "당근", "브로콜리",

        // 동물
        "강아지", "고양이", "코끼리", "기린", "펭귄", "호랑이", "다람쥐", "돌고래",
        "거북이", "토끼", "사자", "판다", "부엉이", "독수리", "문어", "오징어",
        "해파리", "병아리", "카멜레온", "공룡", "개구리", "나비", "고래", "원숭이",

        // 탈것·우주·자연
        "자동차", "비행기", "자전거", "소방차", "헬리콥터", "우주선", "잠수함", "기차",
        "지하철", "경찰차", "구급차", "로켓", "열기구", "해적선", "무지개", "눈사람",
        "해바라기", "선인장", "화산", "폭포", "번개", "태양", "초승달", "별똥별",

        // 사물·전자기기
        "컴퓨터", "스마트폰", "냉장고", "선풍기", "우산", "안경", "가위", "시계",
        "노트북", "키보드", "마우스", "이어폰", "세탁기", "청소기", "칫솔", "거울",
        "연필", "지우개", "책상", "의자", "침대", "손전등", "현미경", "보물상자",

        // 스포츠·악기·직업·기타
        "축구공", "농구공", "기타", "피아노", "카메라", "망원경", "야구", "수영",
        "스키", "태권도", "양궁", "볼링", "바이올린", "드럼", "마이크", "소방관",
        "경찰관", "의사", "요리사", "우주비행사", "마법사", "해적", "유령", "로봇"
    );

    // 한 게임(12라운드)에서 중복 없이 사용할 셔플된 제시어 목록 반환
    public static List<String> pickWords(int count) {
        List<String> pool = new ArrayList<>(WORDS);
        Collections.shuffle(pool);
        return new ArrayList<>(pool.subList(0, Math.min(count, pool.size())));
    }

    // 순수 한글 제시어에서 초성 문자열 추출 (예: "사과" -> "ㅅㄱ")
    public static String extractInitials(String word) {
        if (word == null || word.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder(word.length());
        for (int i = 0; i < word.length(); i++) {
            char ch = word.charAt(i);
            if (ch >= 0xAC00 && ch <= 0xD7A3) {
                int unicodeIndex = ch - 0xAC00;
                int chosungIndex = unicodeIndex / (21 * 28);
                sb.append(CHOSUNG[chosungIndex]);
            }
        }
        return sb.toString();
    }
}
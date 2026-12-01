package com.popcon.assistant.dto;

import java.util.List;

/**
 * [S] AI 어시스턴트 질문. history는 화면에 보이는 앞선 대화 (오래된 것부터, 서버가 최근 몇 마디만 쓴다).
 * size는 행사 찾기 결과 수 (PageRequest가 범위를 고친다)
 */
public record AssistantChatRequest(String question, List<Turn> history, Integer size) {

    /** fromUser가 false면 어시스턴트가 한 답 */
    public record Turn(boolean fromUser, String text) {
    }
}

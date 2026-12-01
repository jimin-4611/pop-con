import { apiFetch } from './http';
import { AiSearchFilters, EventSummaryDto, PAGE_SIZE, PageDto, toCultureEvent } from './events';
import { CultureEvent } from '../types';

/**
 * [S] AI 어시스턴트: 행사 찾기(SEARCH)와 팝콘 이용 안내(HELP)를 한 대화창에서 한다. 비회원도 쓴다.
 * OFF_TOPIC은 팝콘과 무관한 질문이라 아무것도 하지 않았다는 뜻이다.
 */
export type AssistantKind = 'SEARCH' | 'HELP' | 'OFF_TOPIC';

/** 답과 함께 보여 줄 이동 버튼. key로 갈 곳을 정한다 (components/assistant/assistantLinks.ts) */
export interface AssistantLink {
  key: string;
  label: string;
}

/** 서버에 함께 보내는 앞선 대화 한 마디. fromUser가 false면 어시스턴트의 답 */
export interface AssistantTurn {
  fromUser: boolean;
  text: string;
}

export interface AssistantResult {
  kind: AssistantKind;
  /** HELP일 때의 답 (평문) */
  answer: string | null;
  links: AssistantLink[];
  /** SEARCH일 때만: false면 AI 없이 질문 전체를 키워드로 찾은 결과 */
  aiApplied: boolean;
  summary: string | null;
  /** 조건을 그대로 적용하지 못했을 때의 안내 */
  notice: string | null;
  filters: AiSearchFilters | null;
  totalCount: number;
  events: CultureEvent[];
}

export const ASSISTANT_MAX_QUESTION_LENGTH = 200; // 서버 Policy.ASSISTANT_MAX_QUESTION_LENGTH

export async function askAssistant(question: string, history: AssistantTurn[], signal?: AbortSignal): Promise<AssistantResult> {
  const res = await apiFetch<{
    kind: AssistantKind;
    answer: string | null;
    links: AssistantLink[];
    aiApplied: boolean;
    summary: string | null;
    notice: string | null;
    filters: AiSearchFilters | null;
    result: PageDto<EventSummaryDto> | null;
  }>('/api/assistant/chat', {
    method: 'POST',
    body: JSON.stringify({ question, history, size: PAGE_SIZE }),
    signal,
  });
  return {
    kind: res.kind,
    answer: res.answer,
    links: res.links ?? [],
    aiApplied: res.aiApplied,
    summary: res.summary,
    notice: res.notice,
    filters: res.filters,
    totalCount: res.result?.totalCount ?? 0,
    events: res.result?.content.map((dto) => toCultureEvent(dto)) ?? [],
  };
}

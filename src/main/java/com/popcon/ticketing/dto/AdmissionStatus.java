package com.popcon.ticketing.dto;

import com.popcon.ticketing.domain.ServerLoad;

import java.util.List;

/**
 * [T-18] 관리자용 대기실 입장 속도 현황.
 *
 * @param rate         전체 입장 속도 (명/초)
 * @param batchPerRoom   배치 한 번에 회차 하나가 들여보내는 인원
 * @param intervalMillis 회차 하나의 배치 간격 (입장 대상 회차가 속도보다 많으면 1초보다 길다)
 * @param verdict        마지막 판정 (OVERLOADED / BUSY / HEALTHY / NO_REPORT / FIXED)
 * @param rooms          입장 대상 회차 수 (판매 중이고 줄 선 사람이 있는 회차)
 * @param servers      최근 부하를 보고한 서버들
 */
public record AdmissionStatus(int rate, int batchPerRoom, long intervalMillis, String verdict, String reason, int rooms,
                              long updatedAt, List<ServerLoad> servers) {}

package com.popcon.ticketing.dto;

import com.popcon.ticketing.domain.ServerLoad;

import java.util.List;

/**
 * [T-18] 관리자용 대기실 입장 속도 현황.
 *
 * @param rate         전체 입장 속도 (명/초)
 * @param batchPerRoom 배치 한 번에 회차 하나가 들여보내는 인원
 * @param verdict      마지막 판정 (OVERLOADED / BUSY / HEALTHY / NO_REPORT)
 * @param rooms        줄 선 사람이 있는 회차 수
 * @param servers      최근 부하를 보고한 서버들
 */
public record AdmissionStatus(int rate, int batchPerRoom, String verdict, String reason, int rooms,
                              long updatedAt, List<ServerLoad> servers) {}

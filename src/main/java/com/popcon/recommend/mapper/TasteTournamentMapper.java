package com.popcon.recommend.mapper;

import com.popcon.recommend.domain.RecommendCandidate;
import com.popcon.recommend.domain.TournamentBracket.Pick;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;

/** [R-08] 취향 월드컵 (taste_tournament, taste_tournament_entry, taste_tournament_pick) */
@Mapper
public interface TasteTournamentMapper {

    record TournamentRow(long tournamentId, long memberId, int roundSize, String status, Long winnerEventId) {}

    class NewTournament {
        public Long tournamentId;
        public final long memberId;
        public final int roundSize;

        public NewTournament(long memberId, int roundSize) {
            this.memberId = memberId;
            this.roundSize = roundSize;
        }
    }

    /** 회원 행 잠금 (FOR UPDATE). 같은 회원의 시작·선택을 줄 세운다. 다른 잠금보다 먼저 잡는다. 없는 회원이면 null */
    Long lockMember(@Param("memberId") long memberId);

    /** 진행 중인 판을 그만둔 것으로 (새 판을 시작할 때) */
    int abandonInProgress(@Param("memberId") long memberId);

    int insertTournament(NewTournament tournament);

    int insertEntries(@Param("tournamentId") long tournamentId, @Param("eventIds") List<Long> eventIds);

    /** 회원의 진행 중인 가장 최근 판. 없으면 null */
    TournamentRow findInProgress(@Param("memberId") long memberId);

    /** 선택을 저장하기 전에 판을 잠근다 (같은 판 동시 선택 직렬화) */
    TournamentRow lockById(@Param("tournamentId") long tournamentId);

    TournamentRow findById(@Param("tournamentId") long tournamentId);

    /** 첫 강 후보 행사 ID (seed 순서) */
    List<Long> findEntries(@Param("tournamentId") long tournamentId);

    List<Pick> findPicks(@Param("tournamentId") long tournamentId);

    int insertPick(@Param("tournamentId") long tournamentId, @Param("roundSize") int roundSize,
                   @Param("matchNo") int matchNo, @Param("leftEventId") long leftEventId,
                   @Param("rightEventId") long rightEventId, @Param("pickedEventId") long pickedEventId);

    /** @return 바뀐 행 수. 이미 끝났으면 0 */
    int complete(@Param("tournamentId") long tournamentId, @Param("winnerEventId") long winnerEventId,
                 @Param("now") LocalDateTime now);

    /** 후보 묶음: 보이는 진행 중·예정 행사 중 포스터 있는 것 먼저, 인기순 */
    List<RecommendCandidate> findPool(@Param("today") LocalDate today, @Param("limit") int limit);

    /** 화면 카드용 (보이는 행사 + 종료 행사만. 숨김·정지된 행사는 빠진다) */
    List<RecommendCandidate> findCards(@Param("eventIds") Collection<Long> eventIds);
}

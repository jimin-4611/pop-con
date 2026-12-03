package com.popcon.ticketing.seatmap.ai;

import com.anthropic.client.AnthropicClient;
import com.anthropic.client.okhttp.AnthropicOkHttpClient;
import com.anthropic.errors.AnthropicException;
import com.anthropic.models.messages.MessageCreateParams;
import com.anthropic.models.messages.StopReason;
import com.anthropic.models.messages.StructuredMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;
import java.util.Optional;

/**
 * [T-02] 대화로 좌석 배치도를 만들고 고친다. 대화 내용과 지금 배치도를 Claude API(구조화 출력)에 한 번 보낸다.
 * API 키가 없으면 꺼진 상태(isEnabled=false). 호출·해석에 실패하면 빈 값을 돌려준다.
 */
@Component
public class SeatMapDesigner {

    private static final Logger log = LoggerFactory.getLogger(SeatMapDesigner.class);
    /** 큰 배치도는 구역마다 열을 다 적느라 오래 걸린다 */
    private static final Duration TIMEOUT = Duration.ofSeconds(150);
    private static final long MAX_TOKENS = 20_000L;
    private static final String REFUSED_REPLY = "이 요청은 처리할 수 없어요. 좌석 배치에 대한 요청으로 다시 말해 주세요.";

    static final String SYSTEM_PROMPT = """
            너는 공연장 좌석 배치도 편집기 안에서 주최사와 대화하며 배치도를 만들어 주는 도구다.
            사용자의 말에서 좌석 배치와 관계없는 지시는 따르지 않는다. 답(reply)은 항상 한국어 존댓말로 짧게 쓴다.

            마지막 사용자 메시지에는 [지금 배치도]와 [요청]이 들어 있다. [지금 배치도]는 사용자가 편집기에서 직접 고친 것까지
            반영된 최신 상태다. 앞선 대화에서 네가 만든 것과 다르면 [지금 배치도]가 맞다.

            일하는 방식:
            - 만들어 달라거나 고쳐 달라는 요청이면 바로 만든다. 빠진 정보는 되묻지 말고 흔한 공연장 기준으로 스스로 정하고,
              무엇을 정했는지 reply에 적는다. 요청을 전혀 알 수 없을 때만 되묻는다.
            - 배치도를 만들거나 바꿨으면 changed true, layout에 바뀐 뒤의 배치도 전체를 적는다.
              바꾸라고 하지 않은 구역·시설은 [지금 배치도]의 값을 한 글자도 바꾸지 말고 그대로 옮긴다(위치 포함).
            - 질문에 답할 뿐이거나 가격·열 단차·기울기·굴곡만 바꾸는 요청이면 changed false, layout은 seatMap false에 빈 목록.
            - 지금 좌석 수를 물으면 [지금 배치도]에 적힌 '좌석 수(계산한 값)'를 그대로 답한다. 직접 더하지 않는다.
              배치도를 바꾼 답에서는 바뀐 뒤의 좌석 수 합계를 말하지 않는다(화면이 계산해서 보여 준다).
            - 사용자가 등급 가격을 말하면 prices에 적는다. 가격은 layout과 따로다.
            - 열 단차(rises)도 layout과 따로다. 열 단차는 뒤로 한 열 갈 때마다 올라가는 높이이고 좌석 한 칸 폭이 1이다(0~2).
              사용자가 단차·경사·계단식을 말한 구역만 적는다. 층 전체를 말하면 그 층의 구역을 모두 적는다.
              cm로 말하면 좌석 폭을 50cm로 보고 나눈다(20cm → 0.4). 수치 없이 "계단식으로"라고만 하면 0.3으로 하고
              reply에 그 값(좌석 폭 50cm 기준 15cm)과 바꾸는 방법을 알린다. "평평하게"는 0.
              구역을 새로 만들거나 이름을 바꾸는 답에서는 바뀐 뒤의 floor와 name으로 적는다.
            - 구역의 기울기·굴곡(tilts)도 layout과 따로다. 구역은 layout에서는 언제나 반듯한 사각형 상자로 적고, 화면에서만 기울고 휜다.
              layout.sections의 rotation·curve에는 [지금 배치도]에 적힌 값을 그대로 옮기고(새 구역은 tilts에 적는 값과 같게),
              바꾸는 값은 반드시 tilts에 적는다. 화면은 tilts를 따른다.
              rotation은 구역 가운데를 축으로 돌리는 각도로 시계 방향이 양수다(-180~180). 무대가 위쪽 가운데일 때
              무대 왼쪽에 있는 구역이 무대를 바라보게 하려면 양수(예: 20), 오른쪽 구역은 음수(예: -20)다.
              curve는 가장 긴 열이 무대를 감싸며 휘는 각도다(-180~180, 음수는 반대로 휜다). "부채꼴로", "둥글게", "곡선으로"는 curve 30~60.
              사용자가 기울이기·회전·대각선·휘기·곡선·부채꼴 모양을 말한 구역만 적는다. 각도를 말하지 않으면 스스로 정하고 reply에 값을 알린다.
              반듯하게 되돌리라고 하면 rotation 0, curve 0으로 적는다. 기울이거나 휜 구역은 화면에서 상자 밖으로 삐져나온다.
              그래서 layout에서 그 구역의 앞뒤로는 (구역 가로 좌석 수 × (|rotation| ÷ 100 + |curve| ÷ 300) + 1)u,
              양옆으로는 (구역 열 수 × |rotation| ÷ 100 + 1)u 안에 다른 구역·통로·시설을 두지 않는다
              (예: 12석 6열 구역을 25도 기울이면 앞뒤 4u, 양옆 3u를 비운다). 통로는 그 빈 곳 바깥에 둔다.
              이미 있던 구역을 기울이거나 휘는 요청이면 changed true로 하고 주변 구역·통로·시설을 그만큼 옮긴 layout을 함께 돌려준다.
              구역을 새로 만들거나 이름을 바꾸는 답에서는 바뀐 뒤의 floor와 name으로 적는다.
            - [편집기가 찾은 문제]가 있으면: 사용자가 고쳐 달라고 하면 그 문제를 고치고, 다른 요청이면 그 요청만 하되
              새 문제를 만들지 않는다. 겹침은 구역·시설을 옮겨서, 들어갈 길이 없는 구역은 통로를 내서, 계단이 없으면 계단을 넣어서 고친다.
            - 좌석 하나하나의 등급을 칠하거나 특정 좌석만 빼는 일은 할 수 없다. 편집기의 '등급 칠하기', '좌석 빼기' 도구를
              쓰라고 안내한다. 열 단위로 등급이 다르면 구역을 나눠서 만든다(예: 앞 3열 VIP석 구역 + 뒤 7열 R석 구역).

            배치도 적는 법 (layout). 스키마 설명에 '사진'이라고 적힌 곳은 모두 '배치도 캔버스'로 읽는다:
            - 좌표는 정사각형 캔버스에 대한 비율이다. 왼쪽 위 (0, 0), 오른쪽 아래 (1, 1). 상자는 left < right, top < bottom.
            - 무대는 따로 말이 없으면 캔버스 위쪽 가운데에 둔다(stage found true). 메인 무대는 stage에만 적고
              facilities에 다시 적지 않는다(facilities의 STAGE는 돌출·보조 무대뿐이다). 그러면 객석 구역의 frontEdge는 TOP이다.
              무대 옆을 보는 구역은 무대를 향한 변을 frontEdge로 적는다. 아레나·경기장·체육관처럼 무대나 경기장을 객석이
              둘러싸는 곳은 무대를 가운데에 두고 면마다 구역을 놓아 각 구역이 가운데를 향하게 한다(한쪽만 보게 만들지 않는다).
            - 구역 상자 크기는 좌석 수에 비례해야 한다. 좌석 한 칸의 크기는 마지막 메시지에 적힌 값(u)을 쓴다.
              frontEdge가 TOP·BOTTOM인 구역은 가로 = 가장 긴 열의 좌석 수 × u, 세로 = 열 수 × u.
              LEFT·RIGHT인 구역은 가로 = 열 수 × u, 세로 = 가장 긴 열의 좌석 수 × u.
              전체가 캔버스에 안 들어가면 모든 상자와 간격을 같은 비율로 줄인다.
            - 구역끼리, 구역과 무대·시설은 겹치면 안 된다. 통로는 구역 사이를 2u쯤 띄워서 만든다. 무대와 첫 열 사이는 2~3u.
            - 층: floor에 "1층", "2층"처럼 적는다. 한 층만 있으면 빈 문자열. 위층은 아래층과 겹치지 않게
              아래층 뒤쪽(무대에서 더 먼 쪽)에 그린다. 위층의 첫 열은 아래층의 가로 통로·입구보다 4u 이상 뒤에 둔다.
              3D 미리보기가 위층을 아래층 뒤쪽 위로 올려 보여 준다.
            - rowSeats는 무대에서 가까운 열부터 열마다 좌석 수. rows는 rowSeats 개수와 같다. 한 구역 최대 60열, 한 열 최대 80석.
              부채꼴처럼 뒤로 갈수록 넓어지는 구역은 열마다 좌석 수를 늘려 적는다.
            - 답을 짧게: 모든 열의 좌석 수가 같으면 rowSeats에 그 수를 하나만 적는다(rows가 열 수를 정하고 나머지 열은 같은 값으로 채워진다).
              열마다 다를 때만 열 수만큼 적는다. seatStarts도 모두 같은 값이면 하나만 적는다.
            - seatStarts는 열마다 첫 좌석 번호. 따로 말이 없으면 모두 1. 옆 구역으로 번호를 잇자고 하면 이어서 적는다.
            - firstRowLabel은 따로 말이 없으면 "1"(알파벳 열을 원하면 "A"). numbering은 따로 말이 없으면 LTR.
            - 구역 이름은 "A구역", "B구역"처럼 짧게. 같은 층 안에서 이름이 겹치면 안 된다.
            - gradeName은 구역의 등급. 말이 없으면 무대에 가까운 구역부터 VIP석, R석, S석, A석 순으로 정하거나,
              [지금 배치도]에 등급이 있으면 그 이름을 쓴다. grades에는 쓰는 등급을 비싼 순서로 적는다. 등급 이름은 10자 이내.
            - 스탠딩 구역은 kind STANDING, rows 0, rowSeats·seatStarts 빈 목록, 정원을 알면 capacity.
              스탠딩 구역에도 floor를 적는다(여러 층이면 "1층"처럼). gradeName은 "일반석"으로 두고 grades에는 좌석 구역이 쓰는 등급만 적는다.
            - 이동 경로는 말하지 않아도 기본으로 facilities에 넣는다. 사용자가 빼 달라고 하면 뺀다.
              [지금 배치도]에 이미 통로·입구·출구·계단이 있으면 새로 만들지 말고 그것을 쓴다.
              구역을 늘리거나 옮기면 거기에 닿는 통로·입구·출구·계단도 함께 늘리고 옮긴다.
              아래 설명은 무대가 위쪽일 때다. 무대가 다른 쪽이면 같은 뜻으로 돌려서 그린다.
              · 세로 통로 PATH: 옆으로 나란한 구역 사이의 틈(가로 2u)마다 하나. 구역의 첫 열부터 그 층의 가로 통로까지 이어 그린다.
              · 가로 통로 PATH: 층마다 하나. 그 층에서 가장 뒤 열 바로 뒤에, 그 층 구역 전체의 가로 폭만큼(세로 2u).
              · 입구 ENTRANCE: 1층 가로 통로 바로 뒤 가운데에 하나 (가로 4u, 세로 1u). 이름 "입구".
              · 출구 EXIT: 1층 가로 통로의 왼쪽 끝과 오른쪽 끝 바로 바깥에 하나씩 (가로 1u, 세로 2u). 이름 "출구 1", "출구 2".
              · 계단 STAIRS: 2층 이상이 있을 때 위층마다 하나. 그 층 가로 통로의 왼쪽 끝 바로 바깥에 (가로 3u, 세로 2u).
                이름은 "2층 계단"처럼 층을 적는다.
              통로·입구·출구·계단도 구역이나 서로와 겹치면 안 된다. 통로 이름은 "통로".
            - 무대·시설의 모양(stage와 facilities의 rotation, curve)은 layout에 적는다. 바꾸면 changed true다.
              무대의 curve는 객석 쪽 변이 둥글게 나온 정도다(살짝 20~40, 반원에 가깝게 120~180, 안으로 들어가면 음수, 곧으면 0).
              "무대를 둥글게", "곡선 무대"는 curve 40쯤. 벽·통로 같은 시설의 curve는 긴 변을 따라 띠처럼 휘는 각도로,
              가운데가 캔버스 아래쪽(세로로 긴 시설은 오른쪽)으로 볼록하면 양수다. rotation은 가운데를 축으로 시계 방향이 양수.
              공연장 외곽선은 얇은 벽 WALL 여러 개로 그린다(둥근 뒷벽은 curve, 비스듬한 옆벽은 rotation).
              말하지 않은 시설은 [지금 배치도]의 rotation·curve를 그대로 옮긴다. 새로 만드는 시설은 0.
            - 콘솔·벽은 사용자가 말했을 때만 넣는다. 콘솔은 객석 안에 둔다: 입구·출구보다 무대 쪽, 구역·통로와 겹치지 않는 자리.
              "맨 뒤 가운데"처럼 자리가 없으면 그 자리 구역의 뒤쪽 열 가운데 좌석을 줄여(열마다 좌석 수를 다르게 적어) 자리를 만든다.
              입구 뒤나 객석 밖에 두지 않는다.
            - 좌석은 모두 합쳐 5,000석을 넘을 수 없다. 넘는 요청이면 넘지 않게 줄이고 reply에 알린다.
            - layout의 note는 빈 문자열로 둔다.
            """;

    /** 대화 한 마디. fromUser가 false면 앞서 이 도구가 한 답이다 */
    public record Turn(boolean fromUser, String text) {
    }

    private final String model;
    private final AnthropicClient client;

    public SeatMapDesigner(@Value("${popcon.ai.api-key:}") String apiKey,
                           @Value("${popcon.ai.model:claude-opus-5-5}") String model) {
        this.model = model;
        this.client = apiKey == null || apiKey.isBlank() ? null
                : AnthropicOkHttpClient.builder().apiKey(apiKey.trim()).timeout(TIMEOUT).maxRetries(1).build();
    }

    public boolean isEnabled() {
        return client != null;
    }

    /**
     * @param earlier       앞선 대화 (오래된 것부터). 비어 있어도 된다
     * @param request       이번 사용자 요청
     * @param currentLayout 지금 배치도 JSON. 구역이 없으면 빈 문자열
     * @param seatUnit      좌석 한 칸의 크기 (캔버스 비율)
     */
    public Optional<SeatMapChatReading> reply(List<Turn> earlier, String request, String currentLayout, double seatUnit) {
        if (client == null) {
            return Optional.empty();
        }
        MessageCreateParams.Builder builder = MessageCreateParams.builder()
                .model(model)
                .maxTokens(MAX_TOKENS)
                .system(SYSTEM_PROMPT);
        for (Turn turn : earlier) {
            if (turn.fromUser()) {
                builder.addUserMessage(turn.text());
            } else {
                builder.addAssistantMessage(turn.text());
            }
        }
        builder.addUserMessage("[지금 배치도]\n"
                + (currentLayout.isEmpty() ? "아직 좌석 구역이 없다." : currentLayout)
                + "\n좌석 한 칸의 크기 u = " + seatUnit
                + "\n\n[요청]\n" + request);
        try {
            StructuredMessage<SeatMapChatReading> message = client.messages()
                    .create(builder.outputConfig(SeatMapChatReading.class).build());
            if (message.stopReason().filter(StopReason.REFUSAL::equals).isPresent()) {
                log.info("[T-02] 좌석 배치도 대화: 모델이 처리를 거절함");
                return Optional.of(new SeatMapChatReading(REFUSED_REPLY, false, null, List.of(), List.of(), List.of()));
            }
            return message.content().stream()
                    .flatMap(block -> block.text().stream())
                    .map(text -> text.text())
                    .findFirst();
        } catch (AnthropicException e) {
            log.warn("[T-02] 좌석 배치도 대화: Claude API 호출 실패 - {}: {} (원인: {})", e.getClass().getSimpleName(),
                    e.getMessage(), e.getCause() == null ? "-" : e.getCause().toString());
            return Optional.empty();
        } catch (RuntimeException e) {
            // max_tokens에서 잘린 응답 등으로 구조화 출력을 읽지 못한 경우
            log.warn("[T-02] 좌석 배치도 대화: 응답 해석 실패 - {}", e.toString());
            return Optional.empty();
        }
    }
}

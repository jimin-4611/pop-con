package com.popcon.search.repository;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.json.jackson.JacksonJsonpMapper;
import co.elastic.clients.transport.rest_client.RestClientTransport;
import com.popcon.search.domain.EventSearchDocument;
import org.apache.http.HttpHost;
import org.elasticsearch.client.RestClient;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * [S] 실제 Elasticsearch(nori)에 임시 색인을 만들어 색인 설정·검색 쿼리를 확인한다. 끝나면 색인을 지운다.
 * 실행: docker compose up -d elasticsearch 후
 *   POPCON_ES_INTEGRATION=true POPCON_ES_URI=http://127.0.0.1:9200 ./gradlew test --tests '*ElasticsearchEventSearchEngine*'
 */
@EnabledIfEnvironmentVariable(named = "POPCON_ES_INTEGRATION", matches = "true")
class ElasticsearchEventSearchEngineIntegrationTest {

    private static final String INDEX = "popcon-events-test-" + System.nanoTime();
    private static final LocalDate TODAY = LocalDate.of(2026, 11, 29);

    private RestClient restClient;
    private ElasticsearchClient client;
    private ElasticsearchEventSearchEngine engine;

    @BeforeEach
    void setUp() {
        String uri = System.getenv().getOrDefault("POPCON_ES_URI", "http://127.0.0.1:9200");
        restClient = RestClient.builder(HttpHost.create(uri)).build();
        client = new ElasticsearchClient(new RestClientTransport(restClient, new JacksonJsonpMapper()));
        engine = new ElasticsearchEventSearchEngine(client, INDEX);
    }

    @AfterEach
    void tearDown() throws Exception {
        client.indices().delete(d -> d.index(INDEX).ignoreUnavailable(true));
        restClient.close();
    }

    @Test
    void nori_색인을_만들고_한국어_검색어로_찾는다() throws Exception {
        assertThat(engine.ensureIndex()).isTrue();
        assertThat(engine.ensureIndex()).isFalse();

        engine.upsert(List.of(
                doc(1, "뮤지컬 지킬앤하이드", "샤롯데씨어터", "서울특별시 송파구 올림픽로 240", "PERFORMANCE", "공연",
                        TODAY.plusDays(10), 100),
                doc(2, "잔망루피 겨울 팝업스토어", "더현대 서울", "서울특별시 영등포구 여의대로 108", "POPUP", "팝업스토어",
                        TODAY.plusDays(5), 100),
                doc(3, "끝난 팝업스토어", "성수 에스팩토리", "서울특별시 성동구 연무장길", "POPUP", "팝업스토어",
                        TODAY.minusDays(1), 100),
                doc(4, "성수 브랜드 팝업", "에스팩토리", "서울특별시 성동구 성수이로", "POPUP", "팝업스토어",
                        TODAY.plusDays(3), 50)));
        client.indices().refresh(r -> r.index(INDEX));

        var prefix = engine.search(new EventSearchEngine.Query("지킬", null, TODAY, 0, 10));
        assertThat(prefix.hits()).extracting(EventSearchEngine.Hit::eventId).containsExactly(1L);
        assertThat(prefix.hits().get(0).titleHighlight()).contains(EventSearchEngine.HIGHLIGHT_START);

        var cross = engine.search(new EventSearchEngine.Query("성수 팝업", null, TODAY, 0, 10));
        // 끝난 행사(3)는 빠진다
        assertThat(cross.hits()).extracting(EventSearchEngine.Hit::eventId).containsExactly(4L);

        var category = engine.search(new EventSearchEngine.Query("서울", "PERFORMANCE", TODAY, 0, 10));
        assertThat(category.hits()).extracting(EventSearchEngine.Hit::eventId).containsExactly(1L);

        // syncedAt이 100보다 작은 문서(4) 정리
        assertThat(engine.deleteNotSyncedSince(100)).isEqualTo(1);
        engine.delete(2L);
        engine.delete(2L); // 없는 문서 삭제는 조용히 넘어간다
        client.indices().refresh(r -> r.index(INDEX));
        assertThat(engine.search(new EventSearchEngine.Query("팝업", null, TODAY, 0, 10)).total()).isZero();
    }

    @Test
    void 전체_색인_완료_표시는_색인과_함께_생기고_사라진다() throws Exception {
        assertThat(engine.isFullSynced()).isFalse();
        engine.ensureIndex();
        assertThat(engine.isFullSynced()).isFalse();

        engine.markFullSynced(100);
        assertThat(engine.isFullSynced()).isTrue();

        // 색인을 다시 만들면 다음 전체 색인 전까지는 표시가 없다
        client.indices().delete(d -> d.index(INDEX));
        engine.ensureIndex();
        assertThat(engine.isFullSynced()).isFalse();
    }

    private static EventSearchDocument doc(long id, String title, String venue, String address, String category,
                                           String label, LocalDate end, long syncedAt) {
        return new EventSearchDocument(id, title, venue, address, null, List.of(), category, label, null,
                "SEAT", TODAY.minusDays(30), end, syncedAt);
    }
}

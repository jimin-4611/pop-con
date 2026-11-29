package com.popcon.search.service;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import com.popcon.common.dto.PageRequest;
import com.popcon.event.dto.EventCard;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * [S] MySQL → Elasticsearch 전체 색인 → 통합 검색 끝까지 (실제 DB + 실제 ES). 임시 색인을 쓰고 끝나면 지운다.
 * team-dev 데모 행사('팝콘 지정석 티켓팅 데모')가 있는 빈 로컬 DB에서만.
 * 실행: POPCON_DB_INTEGRATION=true POPCON_ES_INTEGRATION=true MYSQL_*=... SPRING_ELASTICSEARCH_URIS=http://...:9200
 *       ./gradlew test --tests '*SearchEndToEndIntegrationTest'
 */
@SpringBootTest(properties = {
        "spring.rabbitmq.listener.simple.auto-startup=false",
        "spring.rabbitmq.listener.direct.auto-startup=false",
        "popcon.search.index-name=popcon-events-e2e-test",
        // 테스트가 직접 색인한다 (주기 작업이 먼저 돌지 않게 아주 늦게)
        "popcon.search.sync-initial-delay-ms=3600000",
})
@ActiveProfiles("local")
@EnabledIfEnvironmentVariable(named = "POPCON_DB_INTEGRATION", matches = "true")
@EnabledIfEnvironmentVariable(named = "POPCON_ES_INTEGRATION", matches = "true")
class SearchEndToEndIntegrationTest {

    @Autowired EventIndexService indexService;
    @Autowired EventSearchService searchService;
    @Autowired ElasticsearchClient client;

    @AfterEach
    void dropIndex() throws Exception {
        client.indices().delete(d -> d.index("popcon-events-e2e-test").ignoreUnavailable(true));
    }

    @Test
    void 전체_색인_후_nori로_찾고_카드는_DB에서_읽는다() throws Exception {
        assertThat(indexService.isReady()).isFalse();
        assertThat(searchService.search("지정석", null, new PageRequest(1, 12)).engine())
                .isEqualTo(EventSearchService.Engine.MYSQL);

        assertThat(indexService.fullSync()).isPositive();
        client.indices().refresh(r -> r.index("popcon-events-e2e-test"));

        EventSearchService.Result result = searchService.search("티켓팅 데모", null, new PageRequest(1, 12));
        assertThat(result.engine()).isEqualTo(EventSearchService.Engine.ELASTICSEARCH);
        assertThat(result.page().getContent()).extracting(EventCard::getTitle).contains("팝콘 지정석 티켓팅 데모");
        assertThat(result.page().getContent().get(0).getPriceLabel()).isNotBlank();

        // 앞글자만 (edge_ngram)
        assertThat(searchService.search("팝콘", null, new PageRequest(1, 12)).page().getContent()).isNotEmpty();
        // 변경분 색인은 전체 색인 뒤에만, 오류 없이 돈다
        assertThat(indexService.deltaSync()).isGreaterThanOrEqualTo(0);
    }
}

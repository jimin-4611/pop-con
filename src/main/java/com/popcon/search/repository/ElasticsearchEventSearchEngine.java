package com.popcon.search.repository;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.elasticsearch._types.Conflicts;
import co.elastic.clients.elasticsearch._types.ElasticsearchException;
import co.elastic.clients.elasticsearch._types.SortOrder;
import co.elastic.clients.elasticsearch._types.query_dsl.Operator;
import co.elastic.clients.elasticsearch._types.query_dsl.TextQueryType;
import co.elastic.clients.elasticsearch.core.BulkRequest;
import co.elastic.clients.elasticsearch.core.BulkResponse;
import co.elastic.clients.elasticsearch.core.DeleteByQueryResponse;
import co.elastic.clients.elasticsearch.core.SearchResponse;
import co.elastic.clients.elasticsearch.core.bulk.BulkResponseItem;
import co.elastic.clients.elasticsearch.indices.GetMappingResponse;
import co.elastic.clients.elasticsearch.indices.get_mapping.IndexMappingRecord;
import co.elastic.clients.json.JsonData;
import com.popcon.search.domain.EventSearchDocument;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Repository;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * [S] Elasticsearch 8 + nori 구현. 색인 설정은 resources/elasticsearch/events-index.json.
 * 검색은 행사 ID만 돌려주고, 화면 값(가격·포스터 등)은 MySQL에서 다시 읽는다 (공통 규칙 8: 기준 데이터는 DB).
 */
@Repository
public class ElasticsearchEventSearchEngine implements EventSearchEngine {

    private static final String INDEX_SETTINGS = "elasticsearch/events-index.json";
    /** 전체 색인 완료 표시를 넣는 색인 매핑 _meta 키. 색인 설정에는 임의 키를 넣을 수 없어 _meta에 둔다 */
    private static final String META_FULL_SYNCED_AT = "fullSyncedAt";

    /** 같은 분석기(nori) 묶음 안에서 검색어 단어가 모두 어딘가에 있어야 맞는다 (예: "성수 팝업" = 주소 + 카테고리) */
    private static final List<String> NORI_FIELDS = List.of(
            "title^4", "venueName^2", "organizerName^2", "tags^2", "address", "categoryLabel", "genreName");
    /** 앞부분만 입력한 검색어 (예: "지킬" → 지킬앤하이드) */
    private static final List<String> PREFIX_FIELDS = List.of("title.edge^2", "venueName.edge", "organizerName.edge");

    private final ElasticsearchClient client;
    private final String index;

    public ElasticsearchEventSearchEngine(ElasticsearchClient client,
                                          @Value("${popcon.search.index-name:popcon-events}") String index) {
        this.client = client;
        this.index = index;
    }

    @Override
    public boolean ensureIndex() {
        try {
            if (client.indices().exists(e -> e.index(index)).value()) {
                return false;
            }
            try (InputStream json = new ClassPathResource(INDEX_SETTINGS).getInputStream()) {
                client.indices().create(c -> c.index(index).withJson(json));
            }
            return true;
        } catch (ElasticsearchException e) {
            // 서버 여러 대가 동시에 만들면 한쪽은 이미 있다는 오류를 받는다
            if ("resource_already_exists_exception".equals(e.error().type())) {
                return false;
            }
            throw new SearchEngineException("색인 생성 실패: " + e.getMessage(), e);
        } catch (IOException | RuntimeException e) {
            throw new SearchEngineException("색인 생성 실패: " + e.getMessage(), e);
        }
    }

    @Override
    public void upsert(List<EventSearchDocument> documents) {
        if (documents.isEmpty()) {
            return;
        }
        BulkRequest.Builder bulk = new BulkRequest.Builder();
        for (EventSearchDocument doc : documents) {
            Map<String, Object> source = toSource(doc);
            bulk.operations(op -> op.index(i -> i.index(index).id(String.valueOf(doc.eventId())).document(source)));
        }
        BulkResponse response;
        try {
            response = client.bulk(bulk.build());
        } catch (IOException | RuntimeException e) {
            throw new SearchEngineException("색인 저장 실패: " + e.getMessage(), e);
        }
        if (response.errors()) {
            String reason = response.items().stream()
                    .filter(item -> item.error() != null)
                    .findFirst()
                    .map(ElasticsearchEventSearchEngine::describe)
                    .orElse("알 수 없는 오류");
            throw new SearchEngineException("색인 저장 일부 실패: " + reason, null);
        }
    }

    @Override
    public void delete(long eventId) {
        try {
            client.delete(d -> d.index(index).id(String.valueOf(eventId)));
        } catch (ElasticsearchException e) {
            if (e.status() == 404) {
                return; // 이미 없음
            }
            throw new SearchEngineException("색인 삭제 실패: " + e.getMessage(), e);
        } catch (IOException | RuntimeException e) {
            throw new SearchEngineException("색인 삭제 실패: " + e.getMessage(), e);
        }
    }

    @Override
    public long deleteNotSyncedSince(long syncedAt) {
        try {
            DeleteByQueryResponse response = client.deleteByQuery(d -> d
                    .index(index)
                    .conflicts(Conflicts.Proceed)
                    .refresh(true)
                    .query(q -> q.range(r -> r.number(n -> n.field("syncedAt").lt((double) syncedAt)))));
            return response.deleted() == null ? 0 : response.deleted();
        } catch (IOException | RuntimeException e) {
            throw new SearchEngineException("오래된 색인 정리 실패: " + e.getMessage(), e);
        }
    }

    @Override
    public void markFullSynced(long syncedAt) {
        try {
            client.indices().putMapping(p -> p.index(index).meta(META_FULL_SYNCED_AT, JsonData.of(syncedAt)));
        } catch (IOException | RuntimeException e) {
            throw new SearchEngineException("전체 색인 완료 표시 실패: " + e.getMessage(), e);
        }
    }

    @Override
    public boolean isFullSynced() {
        try {
            GetMappingResponse response = client.indices().getMapping(g -> g.index(index));
            return response.result().values().stream()
                    .map(IndexMappingRecord::mappings)
                    .anyMatch(mapping -> mapping != null && mapping.meta().containsKey(META_FULL_SYNCED_AT));
        } catch (ElasticsearchException e) {
            if (e.status() == 404) {
                return false; // 아직 색인이 없음
            }
            throw new SearchEngineException("전체 색인 완료 표시 조회 실패: " + e.getMessage(), e);
        } catch (IOException | RuntimeException e) {
            throw new SearchEngineException("전체 색인 완료 표시 조회 실패: " + e.getMessage(), e);
        }
    }

    @Override
    public Hits search(Query query) {
        SearchResponse<Object> response;
        try {
            response = client.search(s -> s
                    .index(index)
                    .from(query.offset())
                    .size(query.size())
                    .trackTotalHits(t -> t.enabled(true))
                    .source(src -> src.fetch(false))
                    .query(q -> q.bool(b -> {
                        b.should(sh -> sh.multiMatch(m -> m.query(query.keyword()).fields(NORI_FIELDS)
                                .type(TextQueryType.CrossFields).operator(Operator.And)));
                        b.should(sh -> sh.multiMatch(m -> m.query(query.keyword()).fields(PREFIX_FIELDS)
                                .type(TextQueryType.CrossFields).operator(Operator.And)));
                        b.minimumShouldMatch("1");
                        b.filter(f -> f.range(r -> r.date(d -> d.field("endDate").gte(query.today().toString()))));
                        if (query.category() != null) {
                            b.filter(f -> f.term(t -> t.field("category").value(query.category())));
                        }
                        return b;
                    }))
                    .sort(so -> so.score(sc -> sc.order(SortOrder.Desc)))
                    .sort(so -> so.field(f -> f.field("startDate").order(SortOrder.Asc)))
                    .highlight(h -> h
                            .preTags(HIGHLIGHT_START)
                            .postTags(HIGHLIGHT_END)
                            .fields("title", f -> f.numberOfFragments(0))
                            .fields("title.edge", f -> f.numberOfFragments(0))), Object.class);
        } catch (ElasticsearchException e) {
            if (e.status() == 400) {
                throw new SearchQueryRejectedException("검색 요청 거부: " + e.getMessage(), e);
            }
            throw new SearchEngineException("검색 실패: " + e.getMessage(), e);
        } catch (IOException | RuntimeException e) {
            throw new SearchEngineException("검색 실패: " + e.getMessage(), e);
        }
        long total = response.hits().total() == null ? response.hits().hits().size() : response.hits().total().value();
        List<co.elastic.clients.elasticsearch.core.search.Hit<Object>> raw = response.hits().hits();
        List<Hit> hits = new ArrayList<>(raw.size());
        for (co.elastic.clients.elasticsearch.core.search.Hit<Object> hit : raw) {
            if (hit.id() == null) continue;
            try {
                hits.add(new Hit(Long.parseLong(hit.id()), highlight(hit.highlight())));
            } catch (NumberFormatException ignored) {
                // 이 서비스가 넣지 않은 문서
            }
        }
        return new Hits(total, hits);
    }

    private static String highlight(Map<String, List<String>> highlight) {
        if (highlight == null) return null;
        for (String field : List.of("title", "title.edge")) {
            List<String> fragments = highlight.get(field);
            if (fragments != null && !fragments.isEmpty()) {
                return fragments.get(0);
            }
        }
        return null;
    }

    private static Map<String, Object> toSource(EventSearchDocument doc) {
        Map<String, Object> source = new HashMap<>();
        source.put("eventId", doc.eventId());
        source.put("title", doc.title());
        source.put("venueName", doc.venueName());
        source.put("address", doc.address());
        source.put("organizerName", doc.organizerName());
        source.put("tags", doc.tags());
        source.put("category", doc.category());
        source.put("categoryLabel", doc.categoryLabel());
        source.put("genreName", doc.genreName());
        source.put("saleType", doc.saleType());
        source.put("startDate", doc.startDate() == null ? null : doc.startDate().toString());
        source.put("endDate", doc.endDate() == null ? null : doc.endDate().toString());
        source.put("syncedAt", doc.syncedAt());
        return source;
    }

    private static String describe(BulkResponseItem item) {
        return item.id() + ": " + item.error().type() + " " + item.error().reason();
    }
}

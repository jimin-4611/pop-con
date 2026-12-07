package com.popcon.seller.service;

import com.popcon.common.constant.Policy;
import com.popcon.seller.domain.ProductLink;
import com.popcon.seller.domain.Seller;
import com.popcon.seller.dto.SellerDtos.DailyClick;
import com.popcon.seller.dto.SellerDtos.EventOption;
import com.popcon.seller.dto.SellerDtos.ProductEventRow;
import com.popcon.seller.dto.SellerDtos.ProductRequest;
import com.popcon.seller.dto.SellerDtos.ProductResponse;
import com.popcon.seller.dto.SellerDtos.SellerRequest;
import com.popcon.seller.dto.SellerDtos.SellerResponse;
import com.popcon.seller.mapper.SellerMapper;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * [E-01] 판매처 정보, [E-02] 상품 링크 등록·행사 연결, [E-03] 클릭 통계 (관계자 유형 SELLER).
 * 소유자 검증: 모든 상품 조회·수정은 로그인 회원의 seller_id로 범위를 좁힌다.
 * TODO(확인 필요): 기능 ID(E-01~E-04)와 판매처·상품 심사 여부는 설계서에 맞출 것. 지금은 심사 없이 바로 공개.
 */
@Service
public class SellerService {

    static final String PARTNER_TYPE = "SELLER";
    static final int NAME_MAX = 100;
    static final int DESCRIPTION_MAX = 500;
    static final int TITLE_MAX = 150;
    static final int EVENT_SEARCH_LIMIT = 20;

    private final SellerMapper mapper;

    public SellerService(SellerMapper mapper) {
        this.mapper = mapper;
    }

    /** 판매처를 아직 만들지 않았으면 null */
    @Transactional(readOnly = true)
    public SellerResponse mySeller(long memberId) {
        requireSellerPartner(memberId);
        Seller seller = mapper.findByMemberId(memberId);
        return seller == null ? null : SellerResponse.from(seller);
    }

    /** [E-01] 처음이면 만들고, 있으면 고친다 (관계자 1명당 1곳) */
    @Transactional
    public SellerResponse saveSeller(long memberId, SellerRequest request) {
        requireSellerPartner(memberId);
        Seller seller = mapper.findByMemberId(memberId);
        boolean created = seller == null;
        if (created) {
            seller = new Seller();
            seller.setMemberId(memberId);
        }
        seller.setName(LinkRules.requiredText(request.name(), NAME_MAX, "판매처 이름"));
        seller.setDescription(LinkRules.optionalText(request.description(), DESCRIPTION_MAX, "소개"));
        seller.setLogoUrl(LinkRules.optionalImageUrl(request.logoUrl(), "로고 이미지 주소"));
        seller.setHomepageUrl(LinkRules.optionalUrl(request.homepageUrl(), "홈페이지 주소"));
        if (created) {
            mapper.insert(seller);
        } else {
            mapper.update(seller);
        }
        return SellerResponse.from(mapper.findByMemberId(memberId));
    }

    @Transactional(readOnly = true)
    public List<ProductResponse> myProducts(long memberId) {
        Seller seller = requireSeller(memberId);
        List<ProductLink> links = mapper.findProducts(seller.getSellerId(), statFrom());
        if (links.isEmpty()) return List.of();
        Map<Long, List<EventOption>> events = mapper.findProductEvents(links.stream().map(ProductLink::getLinkId).toList())
                .stream()
                .collect(Collectors.groupingBy(ProductEventRow::linkId,
                        Collectors.mapping(ProductEventRow::toOption, Collectors.toList())));
        return links.stream()
                .map(link -> ProductResponse.from(link, events.getOrDefault(link.getLinkId(), List.of())))
                .toList();
    }

    @Transactional
    public ProductResponse createProduct(long memberId, ProductRequest request) {
        Seller seller = requireSeller(memberId);
        if (mapper.countProducts(seller.getSellerId()) >= Policy.SELLER_PRODUCT_MAX) {
            throw new SellerException(HttpStatus.CONFLICT,
                    "상품 링크는 " + Policy.SELLER_PRODUCT_MAX + "개까지 등록할 수 있어요.");
        }
        ProductLink link = new ProductLink();
        link.setSellerId(seller.getSellerId());
        apply(link, request);
        List<Long> eventIds = validEventIds(request.eventIds(), Set.of());
        mapper.insertProduct(link);
        if (!eventIds.isEmpty()) mapper.insertProductEvents(link.getLinkId(), eventIds);
        return reload(seller.getSellerId(), link.getLinkId());
    }

    @Transactional
    public ProductResponse updateProduct(long memberId, long linkId, ProductRequest request) {
        Seller seller = requireSeller(memberId);
        ProductLink link = requireProduct(seller, linkId);
        apply(link, request);
        // 이미 연결된 행사가 나중에 숨김·반려되어도 그 연결 때문에 상품 수정(숨기기 포함)이 막히지 않게 새로 넣는 행사만 검사한다.
        // 남겨 둔 연결은 행사 화면이 공개되지 않는 동안 보이지 않고(ProductService.eventProducts), 행사가 다시 공개되면 그대로 살아난다
        Set<Long> linked = mapper.findProductEvents(List.of(linkId)).stream()
                .map(ProductEventRow::eventId).collect(Collectors.toSet());
        List<Long> eventIds = validEventIds(request.eventIds(), linked);
        mapper.updateProduct(link);
        mapper.deleteProductEvents(linkId);
        if (!eventIds.isEmpty()) mapper.insertProductEvents(linkId, eventIds);
        return reload(seller.getSellerId(), linkId);
    }

    /** [E-03] 최근 {@link Policy#SELLER_CLICK_STAT_DAYS}일 일별 클릭 수 (클릭이 없는 날은 빠진다) */
    @Transactional(readOnly = true)
    public List<DailyClick> dailyClicks(long memberId, long linkId) {
        Seller seller = requireSeller(memberId);
        requireProduct(seller, linkId);
        return mapper.findDailyClicks(linkId, statFrom());
    }

    /** 상품에 연결할 행사 찾기 */
    @Transactional(readOnly = true)
    public List<EventOption> searchEvents(long memberId, String keyword) {
        requireSellerPartner(memberId);
        String text = keyword == null ? "" : keyword.trim();
        if (text.isEmpty()) return List.of();
        if (text.length() > 50) text = text.substring(0, 50);
        return mapper.searchEvents(text, LocalDate.now(Policy.ZONE), EVENT_SEARCH_LIMIT);
    }

    private void apply(ProductLink link, ProductRequest request) {
        link.setTitle(LinkRules.requiredText(request.title(), TITLE_MAX, "상품 이름"));
        link.setImageUrl(LinkRules.optionalImageUrl(request.imageUrl(), "상품 이미지 주소"));
        if (request.price() != null && request.price() < 0) {
            throw new SellerException(HttpStatus.BAD_REQUEST, "가격은 0원 이상이어야 해요.");
        }
        link.setPrice(request.price());
        link.setExternalUrl(LinkRules.requiredUrl(request.externalUrl(), "구매 페이지 주소"));
        link.setStatus(Boolean.FALSE.equals(request.visible()) ? ProductLink.HIDDEN : ProductLink.VISIBLE);
    }

    /** alreadyLinked: 이 상품에 이미 연결된 행사. 공개 여부는 새로 연결하는 행사만 검사한다 */
    private List<Long> validEventIds(List<Long> requested, Set<Long> alreadyLinked) {
        if (requested == null || requested.isEmpty()) return List.of();
        if (requested.stream().anyMatch(id -> id == null || id <= 0)) {
            throw new SellerException(HttpStatus.BAD_REQUEST, "연결할 수 없는 행사가 있어요. 다시 골라 주세요.");
        }
        List<Long> ids = requested.stream().distinct().sorted().toList();
        if (ids.size() > Policy.SELLER_PRODUCT_MAX_EVENTS) {
            throw new SellerException(HttpStatus.BAD_REQUEST,
                    "행사는 " + Policy.SELLER_PRODUCT_MAX_EVENTS + "개까지 연결할 수 있어요.");
        }
        List<Long> added = ids.stream().filter(id -> !alreadyLinked.contains(id)).toList();
        if (!added.isEmpty() && mapper.countLinkableEvents(added) != added.size()) {
            throw new SellerException(HttpStatus.BAD_REQUEST, "연결할 수 없는 행사가 있어요. 다시 골라 주세요.");
        }
        return ids;
    }

    private ProductResponse reload(long sellerId, long linkId) {
        return mapper.findProducts(sellerId, statFrom()).stream()
                .filter(link -> link.getLinkId() == linkId)
                .findFirst()
                .map(link -> ProductResponse.from(link, mapper.findProductEvents(List.of(linkId)).stream()
                        .map(ProductEventRow::toOption).toList()))
                .orElseThrow(() -> new SellerException(HttpStatus.NOT_FOUND, "상품을 찾을 수 없어요."));
    }

    private ProductLink requireProduct(Seller seller, long linkId) {
        ProductLink link = mapper.findProduct(seller.getSellerId(), linkId);
        if (link == null) throw new SellerException(HttpStatus.NOT_FOUND, "상품을 찾을 수 없어요.");
        return link;
    }

    private Seller requireSeller(long memberId) {
        requireSellerPartner(memberId);
        Seller seller = mapper.findByMemberId(memberId);
        if (seller == null) throw new SellerException(HttpStatus.CONFLICT, "판매처 정보를 먼저 등록해 주세요.");
        return seller;
    }

    private void requireSellerPartner(long memberId) {
        if (mapper.countActivePartner(memberId, PARTNER_TYPE) != 1) {
            throw new SellerException(HttpStatus.FORBIDDEN, "'판매처' 유형을 승인받은 관계자만 쓸 수 있어요.");
        }
    }

    private static LocalDate statFrom() {
        return LocalDate.now(Policy.ZONE).minusDays(Policy.SELLER_CLICK_STAT_DAYS - 1L);
    }
}

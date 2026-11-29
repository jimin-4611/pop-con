package com.popcon.seller.dto;

import com.popcon.seller.domain.ProductLink;
import com.popcon.seller.domain.Seller;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/** [E-01~E-04] 판매처·상품 링크 요청/응답 */
public final class SellerDtos {

    private SellerDtos() {
    }

    /** [E-01] 판매처 정보 저장 */
    public record SellerRequest(String name, String description, String logoUrl, String homepageUrl) {}

    public record SellerResponse(long sellerId, String name, String description, String logoUrl,
                                 String homepageUrl, String status, LocalDateTime createdAt) {
        public static SellerResponse from(Seller seller) {
            return new SellerResponse(seller.getSellerId(), seller.getName(), seller.getDescription(),
                    seller.getLogoUrl(), seller.getHomepageUrl(), seller.getStatus(), seller.getCreatedAt());
        }
    }

    /** [E-02] 상품 링크 저장. visible이 null이면 보이게 둔다 */
    public record ProductRequest(String title, String imageUrl, Integer price, String externalUrl,
                                 Boolean visible, List<Long> eventIds) {}

    /** 상품에 연결된 행사, 행사 고르기 검색 결과 */
    public record EventOption(long eventId, String title, LocalDate startDate, LocalDate endDate) {}

    /** [E-02] 판매처 화면의 상품 한 줄 */
    public record ProductResponse(long linkId, String title, String imageUrl, Integer price, String externalUrl,
                                  String status, long clickCount, long recentClickCount, int wishCount,
                                  List<EventOption> events, LocalDateTime createdAt) {
        public static ProductResponse from(ProductLink link, List<EventOption> events) {
            return new ProductResponse(link.getLinkId(), link.getTitle(), link.getImageUrl(), link.getPrice(),
                    link.getExternalUrl(), link.getStatus(), link.getClickCount(), link.getRecentClickCount(),
                    link.getWishCount(), events, link.getCreatedAt());
        }
    }

    /** product_link_event 조회 한 줄 */
    public record ProductEventRow(long linkId, long eventId, String title, LocalDate startDate, LocalDate endDate) {
        public EventOption toOption() {
            return new EventOption(eventId, title, startDate, endDate);
        }
    }

    /** [E-03] 일별 클릭 수 */
    public record DailyClick(LocalDate statDate, int clickCount) {}

    /**
     * [E-03] 행사 상세·찜 목록에 보이는 상품. 외부 주소는 내려주지 않고 클릭 집계 주소(/api/products/{id}/go)로 보낸다.
     * wished는 로그인하지 않았으면 false.
     */
    public record PublicProduct(long linkId, String title, String imageUrl, Integer price, String sellerName,
                                int wishCount, boolean wished) {}
}

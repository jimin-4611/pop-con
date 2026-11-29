package com.popcon.seller.mapper;

import com.popcon.seller.domain.ProductLink;
import com.popcon.seller.domain.Seller;
import com.popcon.seller.dto.SellerDtos.DailyClick;
import com.popcon.seller.dto.SellerDtos.EventOption;
import com.popcon.seller.dto.SellerDtos.ProductEventRow;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDate;
import java.util.List;

/** [E-01][E-02] 판매처 관계자 화면용. 모든 상품 쿼리는 seller_id로 범위를 좁힌다 (소유자 검증은 서비스) */
@Mapper
public interface SellerMapper {

    /** 회원이 승인받은 관계자 유형을 가진 활성 관계자인지 (세션 권한은 로그인 시점 값이라 DB로 다시 본다) */
    int countActivePartner(@Param("memberId") long memberId, @Param("partnerType") String partnerType);

    Seller findByMemberId(@Param("memberId") long memberId);

    int insert(Seller seller);

    int update(Seller seller);

    List<ProductLink> findProducts(@Param("sellerId") long sellerId, @Param("statFrom") LocalDate statFrom);

    int countProducts(@Param("sellerId") long sellerId);

    /** 판매처 소유 상품만 */
    ProductLink findProduct(@Param("sellerId") long sellerId, @Param("linkId") long linkId);

    int insertProduct(ProductLink link);

    int updateProduct(ProductLink link);

    List<ProductEventRow> findProductEvents(@Param("linkIds") List<Long> linkIds);

    int deleteProductEvents(@Param("linkId") long linkId);

    int insertProductEvents(@Param("linkId") long linkId, @Param("eventIds") List<Long> eventIds);

    /** 연결 가능한(공개 중이거나 끝난) 행사 수. 요청한 ID가 모두 있는지 확인용 */
    int countLinkableEvents(@Param("eventIds") List<Long> eventIds);

    /** 연결할 행사 찾기 (제목 일부) */
    List<EventOption> searchEvents(@Param("keyword") String keyword, @Param("today") LocalDate today,
                                   @Param("limit") int limit);

    List<DailyClick> findDailyClicks(@Param("linkId") long linkId, @Param("from") LocalDate from);
}

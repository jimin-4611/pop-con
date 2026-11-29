package com.popcon.seller.mapper;

import com.popcon.common.dto.PageRequest;
import com.popcon.seller.dto.SellerDtos.PublicProduct;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDate;
import java.util.List;

/** [E-03][E-04] 공개 상품 조회, 클릭 집계, 상품 찜 */
@Mapper
public interface ProductMapper {

    /** 행사에 연결된 보이는 상품. memberId가 null이면 wished는 모두 false */
    List<PublicProduct> findByEvent(@Param("eventId") long eventId, @Param("memberId") Long memberId,
                                    @Param("limit") int limit);

    /** 보이는 상품(상품 VISIBLE, 판매처 ACTIVE)의 외부 주소. 없으면 null */
    String findVisibleExternalUrl(@Param("linkId") long linkId);

    int increaseClickCount(@Param("linkId") long linkId);

    /** 일별 클릭 수: INSERT ... ON DUPLICATE KEY UPDATE 한 번 */
    int upsertDailyClick(@Param("linkId") long linkId, @Param("statDate") LocalDate statDate);

    /** 새로 찜하면 1, 이미 찜했으면 0 */
    int insertWish(@Param("memberId") long memberId, @Param("linkId") long linkId);

    int deleteWish(@Param("memberId") long memberId, @Param("linkId") long linkId);

    int increaseWishCount(@Param("linkId") long linkId);

    int decreaseWishCount(@Param("linkId") long linkId);

    List<PublicProduct> findWishes(@Param("memberId") long memberId, @Param("page") PageRequest page);

    long countWishes(@Param("memberId") long memberId);
}

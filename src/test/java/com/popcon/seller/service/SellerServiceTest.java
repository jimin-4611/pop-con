package com.popcon.seller.service;

import com.popcon.seller.domain.ProductLink;
import com.popcon.seller.domain.Seller;
import com.popcon.seller.dto.SellerDtos.ProductEventRow;
import com.popcon.seller.dto.SellerDtos.ProductRequest;
import com.popcon.seller.dto.SellerDtos.SellerRequest;
import com.popcon.seller.mapper.SellerMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** [E-01][E-02] 판매처·상품 링크 등록 규칙 */
class SellerServiceTest {

    private static final long MEMBER = 5L;
    private static final long SELLER = 9L;

    private SellerMapper mapper;
    private SellerService service;

    @BeforeEach
    void setUp() {
        mapper = mock(SellerMapper.class);
        service = new SellerService(mapper);
    }

    private void sellerPartner() {
        when(mapper.countActivePartner(MEMBER, "SELLER")).thenReturn(1);
    }

    private Seller seller() {
        Seller seller = new Seller();
        seller.setSellerId(SELLER);
        seller.setMemberId(MEMBER);
        seller.setName("팝콘 굿즈샵");
        seller.setStatus("ACTIVE");
        return seller;
    }

    @Test
    void SELLER_유형이_없으면_판매처를_만들_수_없다() {
        when(mapper.countActivePartner(MEMBER, "SELLER")).thenReturn(0);

        assertThatThrownBy(() -> service.saveSeller(MEMBER, new SellerRequest("가게", null, null, null)))
                .isInstanceOfSatisfying(SellerException.class, e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.FORBIDDEN));
        verify(mapper, never()).insert(any());
    }

    @Test
    void 판매처가_없으면_새로_만들고_있으면_고친다() {
        sellerPartner();
        when(mapper.findByMemberId(MEMBER)).thenReturn(null, seller());

        service.saveSeller(MEMBER, new SellerRequest("  팝콘 굿즈샵 ", "", null, "https://shop.example.com"));

        verify(mapper).insert(any(Seller.class));
        verify(mapper, never()).update(any());
    }

    @Test
    void 외부_주소는_http_https만_받는다() {
        sellerPartner();
        when(mapper.findByMemberId(MEMBER)).thenReturn(seller());

        for (String url : List.of("javascript:alert(1)", "ftp://example.com/a", "//example.com", "https://")) {
            assertThatThrownBy(() -> service.createProduct(MEMBER, product(url, List.of())))
                    .as(url)
                    .isInstanceOfSatisfying(SellerException.class, e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST));
        }
        verify(mapper, never()).insertProduct(any());
    }

    @Test
    void 상품_이미지는_직접_올린_경로도_받지만_구매_페이지는_외부_주소만_받는다() {
        sellerPartner();
        when(mapper.findByMemberId(MEMBER)).thenReturn(seller());
        String uploaded = "/uploads/images/2026/11/3f2a9c4e-5b1d-4e8f-9a7b-1c2d3e4f5a6b.png";
        doAnswer(invocation -> {
            invocation.<ProductLink>getArgument(0).setLinkId(40L);
            return 1;
        }).when(mapper).insertProduct(any());
        ProductLink saved = new ProductLink();
        saved.setLinkId(40L);
        saved.setTitle("응원봉");
        saved.setImageUrl(uploaded);
        saved.setStatus(ProductLink.VISIBLE);
        when(mapper.findProducts(eq(SELLER), any())).thenReturn(List.of(saved));

        service.createProduct(MEMBER, new ProductRequest("응원봉", uploaded, 35000, "https://shop.example.com/1", true, List.of()));
        assertThatThrownBy(() -> service.createProduct(MEMBER, product(uploaded, List.of())))
                .isInstanceOfSatisfying(SellerException.class, e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST));

        verify(mapper).insertProduct(any());
    }

    @Test
    void 판매처_정보를_먼저_등록해야_상품을_올릴_수_있다() {
        sellerPartner();
        when(mapper.findByMemberId(MEMBER)).thenReturn(null);

        assertThatThrownBy(() -> service.createProduct(MEMBER, product("https://shop.example.com/1", List.of())))
                .isInstanceOfSatisfying(SellerException.class, e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.CONFLICT));
    }

    @Test
    void 상품을_만들면_행사_연결을_중복없이_정렬해_넣는다() {
        sellerPartner();
        when(mapper.findByMemberId(MEMBER)).thenReturn(seller());
        when(mapper.countLinkableEvents(List.of(3L, 7L))).thenReturn(2);
        doAnswer(invocation -> {
            invocation.<ProductLink>getArgument(0).setLinkId(40L);
            return 1;
        }).when(mapper).insertProduct(any());
        ProductLink saved = new ProductLink();
        saved.setLinkId(40L);
        saved.setTitle("응원봉");
        saved.setStatus(ProductLink.VISIBLE);
        when(mapper.findProducts(eq(SELLER), any())).thenReturn(List.of(saved));

        var response = service.createProduct(MEMBER, product("https://shop.example.com/1", Arrays.asList(7L, 3L, 7L)));

        assertThat(response.linkId()).isEqualTo(40L);
        verify(mapper).insertProductEvents(40L, List.of(3L, 7L));
    }

    @Test
    void 공개되지_않은_행사에는_연결할_수_없다() {
        sellerPartner();
        when(mapper.findByMemberId(MEMBER)).thenReturn(seller());
        when(mapper.countLinkableEvents(anyList())).thenReturn(0);

        assertThatThrownBy(() -> service.createProduct(MEMBER, product("https://shop.example.com/1", List.of(99L))))
                .isInstanceOfSatisfying(SellerException.class, e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST));
        verify(mapper, never()).insertProduct(any());
    }

    @Test
    void 남의_상품은_고칠_수_없다() {
        sellerPartner();
        when(mapper.findByMemberId(MEMBER)).thenReturn(seller());
        when(mapper.findProduct(SELLER, 77L)).thenReturn(null);

        assertThatThrownBy(() -> service.updateProduct(MEMBER, 77L, product("https://shop.example.com/1", List.of())))
                .isInstanceOfSatisfying(SellerException.class, e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.NOT_FOUND));
        verify(mapper, never()).updateProduct(any());
        verify(mapper, never()).deleteProductEvents(anyLong());
    }

    @Test
    void 이미_연결된_행사가_숨겨져도_상품을_고칠_수_있고_새로_넣는_행사만_검사한다() {
        sellerPartner();
        when(mapper.findByMemberId(MEMBER)).thenReturn(seller());
        ProductLink existing = new ProductLink();
        existing.setLinkId(40L);
        existing.setSellerId(SELLER);
        when(mapper.findProduct(SELLER, 40L)).thenReturn(existing);
        // 3번 행사는 연결한 뒤 숨김 처리됐다
        when(mapper.findProductEvents(List.of(40L))).thenReturn(List.of(
                new ProductEventRow(40L, 3L, "숨긴 행사", null, null)));
        when(mapper.countLinkableEvents(List.of(7L))).thenReturn(1);
        when(mapper.findProducts(eq(SELLER), any())).thenReturn(List.of(existing));

        service.updateProduct(MEMBER, 40L, new ProductRequest("응원봉", null, 35000, "https://shop.example.com/1",
                false, List.of(3L, 7L)));

        verify(mapper).countLinkableEvents(List.of(7L));
        verify(mapper).updateProduct(existing);
        verify(mapper).insertProductEvents(40L, List.of(3L, 7L));
    }

    @Test
    void 이미_연결된_행사만_있으면_공개_여부를_묻지_않고_새_행사가_공개되지_않았으면_막는다() {
        sellerPartner();
        when(mapper.findByMemberId(MEMBER)).thenReturn(seller());
        ProductLink existing = new ProductLink();
        existing.setLinkId(40L);
        existing.setSellerId(SELLER);
        when(mapper.findProduct(SELLER, 40L)).thenReturn(existing);
        when(mapper.findProductEvents(List.of(40L))).thenReturn(List.of(
                new ProductEventRow(40L, 3L, "숨긴 행사", null, null)));
        when(mapper.findProducts(eq(SELLER), any())).thenReturn(List.of(existing));

        service.updateProduct(MEMBER, 40L, product("https://shop.example.com/1", List.of(3L)));
        verify(mapper, never()).countLinkableEvents(anyList());

        when(mapper.countLinkableEvents(List.of(99L))).thenReturn(0);
        assertThatThrownBy(() -> service.updateProduct(MEMBER, 40L, product("https://shop.example.com/1", List.of(3L, 99L))))
                .isInstanceOfSatisfying(SellerException.class, e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST));
    }

    private static ProductRequest product(String url, List<Long> eventIds) {
        return new ProductRequest("응원봉", null, 35000, url, true, eventIds);
    }
}

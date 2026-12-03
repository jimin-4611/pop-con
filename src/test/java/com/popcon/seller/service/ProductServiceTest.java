package com.popcon.seller.service;

import com.popcon.common.constant.Policy;
import com.popcon.seller.mapper.ProductMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** [E-03] 클릭 집계, [E-04] 상품 찜 */
class ProductServiceTest {

    private ProductMapper mapper;
    private ProductClickThrottle clickThrottle;
    private ProductService service;

    private static final String IP = "203.0.113.7";

    @BeforeEach
    void setUp() {
        mapper = mock(ProductMapper.class);
        clickThrottle = mock(ProductClickThrottle.class);
        when(clickThrottle.shouldCount(anyLong(), any())).thenReturn(true);
        service = new ProductService(mapper, clickThrottle);
    }

    @Test
    void 클릭하면_누적과_오늘_일별_수를_올리고_외부_주소를_돌려준다() {
        when(mapper.findVisibleExternalUrl(3L)).thenReturn("https://shop.example.com/item/3");

        String url = service.click(3L, IP);

        assertThat(url).isEqualTo("https://shop.example.com/item/3");
        verify(mapper).increaseClickCount(3L);
        verify(mapper).upsertDailyClick(3L, LocalDate.now(Policy.ZONE));
    }

    @Test
    void 같은_IP가_금방_다시_누르면_이동은_하되_클릭_수는_올리지_않는다() {
        when(mapper.findVisibleExternalUrl(3L)).thenReturn("https://shop.example.com/item/3");
        when(clickThrottle.shouldCount(3L, IP)).thenReturn(true, false);

        assertThat(service.click(3L, IP)).isEqualTo("https://shop.example.com/item/3");
        assertThat(service.click(3L, IP)).isEqualTo("https://shop.example.com/item/3");

        verify(mapper, org.mockito.Mockito.times(1)).increaseClickCount(3L);
        verify(mapper, org.mockito.Mockito.times(1)).upsertDailyClick(3L, LocalDate.now(Policy.ZONE));
    }

    @Test
    void 숨긴_상품이나_잘못된_주소는_이동하지_않고_세지_않는다() {
        when(mapper.findVisibleExternalUrl(3L)).thenReturn(null);
        when(mapper.findVisibleExternalUrl(4L)).thenReturn("javascript:alert(1)");

        for (long id : new long[]{3L, 4L}) {
            assertThatThrownBy(() -> service.click(id, IP))
                    .isInstanceOfSatisfying(SellerException.class, e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.NOT_FOUND));
        }
        verify(mapper, never()).increaseClickCount(anyLong());
        verify(mapper, never()).upsertDailyClick(anyLong(), any());
    }

    @Test
    void 새로_찜했을_때만_찜_수를_올린다() {
        when(mapper.findVisibleExternalUrl(3L)).thenReturn("https://shop.example.com/item/3");
        when(mapper.insertWish(1L, 3L)).thenReturn(1, 0).thenThrow(new DuplicateKeyException("dup"));

        service.wish(1L, 3L);
        service.wish(1L, 3L);
        service.wish(1L, 3L);

        verify(mapper, org.mockito.Mockito.times(1)).increaseWishCount(3L);
    }

    @Test
    void 찜을_지웠을_때만_찜_수를_내린다() {
        when(mapper.deleteWish(1L, 3L)).thenReturn(1, 0);

        service.unwish(1L, 3L);
        service.unwish(1L, 3L);

        verify(mapper, org.mockito.Mockito.times(1)).decreaseWishCount(3L);
    }

    @Test
    void 보이지_않는_상품은_찜할_수_없다() {
        when(mapper.findVisibleExternalUrl(3L)).thenReturn(null);

        assertThatThrownBy(() -> service.wish(1L, 3L)).isInstanceOf(SellerException.class);
        verify(mapper, never()).insertWish(anyLong(), anyLong());
    }
}

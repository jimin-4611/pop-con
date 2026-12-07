package com.popcon.event.service;

import com.popcon.event.mapper.EventExtrasMapper;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;

/** [P][C-10] 태그 검증: event_tag PK 정렬 규칙(utf8mb4_0900_ai_ci)이 같다고 보는 값은 한 번만 넣는다 */
class EventExtrasWriterTest {

    @Test
    void 대소문자_악센트_전각_반각이_달라도_같은_태그로_보고_먼저_나온_표기를_남긴다() {
        List<String> tags = EventExtrasWriter.validTags(List.of(
                "cafe", "Café", "CAFE\u0301", "#ＣＡＦＥ", "팝업", "팝업 ", "ＰＯＰＵＰ", "popup"));

        assertThat(tags).containsExactly("cafe", "팝업", "ＰＯＰＵＰ");
    }

    @Test
    void 한글은_자모로_풀어도_다른_글자를_같게_보지_않는다() {
        assertThat(EventExtrasWriter.validTags(List.of("가", "각", "간"))).containsExactly("가", "각", "간");
        assertThat(EventExtrasWriter.tagKey("Crème Brûlée")).isEqualTo(EventExtrasWriter.tagKey("creme brulee"));
    }

    @Test
    void 정규화로도_못_거른_중복은_DB_오류_대신_400_입력_오류로_바꾼다() {
        EventExtrasMapper mapper = mock(EventExtrasMapper.class);
        doThrow(new DuplicateKeyException("Duplicate entry")).when(mapper).insertTags(anyLong(), anyList());
        EventExtrasWriter writer = new EventExtrasWriter(mapper);

        assertThatThrownBy(() -> writer.saveEventExtras(1L, null, List.of("Strasse", "Straße")))
                .isInstanceOf(IllegalArgumentException.class)
                .isInstanceOf(EventExtrasWriter.DuplicateTagException.class);
        // IllegalArgumentException 처리기가 없는 컨트롤러(입장권 등록)에서도 400이 되게 한다
        assertThat(EventExtrasWriter.DuplicateTagException.class.getAnnotation(ResponseStatus.class).value())
                .isEqualTo(HttpStatus.BAD_REQUEST);
    }
}

package com.popcon.lab.waitingroom.controller;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;

/** [T-18] 실습 대기실 컨트롤러는 상태 조회와 줄 넣기만 연다 */
class WaitingRoomPracticeControllerTest {

    @Test
    void exposesOnlyStatusAndJoin() {
        var paths = Arrays.stream(WaitingRoomPracticeController.class.getDeclaredMethods())
                .flatMap(method -> Stream.concat(
                        method.isAnnotationPresent(GetMapping.class)
                                ? Arrays.stream(method.getAnnotation(GetMapping.class).value()) : Stream.empty(),
                        method.isAnnotationPresent(PostMapping.class)
                                ? Arrays.stream(method.getAnnotation(PostMapping.class).value()) : Stream.empty()))
                .toList();

        assertThat(paths).containsExactlyInAnyOrder(
                "/study/waiting-room/{roomId}/status",
                "/study/waiting-room/{roomId}/members/{memberId}",
                "/study/waiting-room/{roomId}/join");
    }
}

package com.popcon.lab.waitingroom.service;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;

import com.popcon.lab.waitingroom.repository.WaitingRoomLessonRepository;
import org.junit.jupiter.api.Test;

/** [T-18] 실습: 줄 넣기는 입장 허용 확인과 한 번에 (Lua) */
class WaitingRoomLessonServiceTest {

    @Test
    void joinChecksAdmissionAndEnqueuesInOneRedisCall() {
        var repository = mock(WaitingRoomLessonRepository.class);
        var service = new WaitingRoomLessonService(repository);

        service.join("load-test-1", 42L);

        verify(repository).joinUnlessAdmitted(42L, "load-test-1");
        verifyNoMoreInteractions(repository);
    }
}

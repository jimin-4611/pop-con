package com.popcon.payment.config;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** [T-07] 내부 API 토큰: 인코딩·경로 매개변수로 주소를 바꿔도 토큰 없이는 컨트롤러에 닿지 않는다 */
class InternalTokenFilterTest {
    private static final String TOKEN = "test-internal-token";

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        InternalTokenFilter filter = new InternalTokenFilter(new MockEnvironment().withProperty("popcon.internal-token", TOKEN));
        mvc = MockMvcBuilders.standaloneSetup(new Probe()).addFilters(filter).build();
    }

    @ParameterizedTest
    @ValueSource(strings = {"/internal/payments", "/%69nternal/payments", "/internal;x=1/payments", "/internal/payments;x=1"})
    void 토큰이_없으면_어떤_주소로_와도_401(String path) throws Exception {
        mvc.perform(post(URI.create(path))).andExpect(status().isUnauthorized());
    }

    @ParameterizedTest
    @ValueSource(strings = {"/internal/payments", "/internal/payments/skip"})
    void 토큰이_맞으면_통과한다(String path) throws Exception {
        mvc.perform(post(URI.create(path)).header(InternalTokenFilter.HEADER, TOKEN))
                .andExpect(status().isOk())
                .andExpect(content().string("REACHED"));
    }

    @RestController
    static class Probe {
        @PostMapping({"/internal/payments", "/internal/payments/skip"})
        String reached() {
            return "REACHED";
        }
    }
}

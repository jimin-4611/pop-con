package com.popcon.popspot.config;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.junit.jupiter.web.SpringJUnitWebConfig;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** [공통] React 빌드 파일 캐시: 해시가 붙은 assets/는 오래 캐시하고, 해시 없는 화면 파일은 오래 캐시하지 않는다 */
@SpringJUnitWebConfig(PopspotPageConfigTest.TestConfig.class)
class PopspotPageConfigTest {

    @Autowired
    WebApplicationContext context;

    MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).build();
    }

    @Test
    void 해시_파일은_1년_immutable로_캐시한다() throws Exception {
        mvc.perform(get("/popspot/assets/test-asset-abc123.js"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", containsString("max-age=31536000")))
                .andExpect(header().string("Cache-Control", containsString("immutable")));
    }

    @Test
    void 해시_없는_화면_파일은_오래_캐시하지_않는다() throws Exception {
        mvc.perform(get("/popspot/test-page.html"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", not(containsString("immutable"))));
    }

    @Configuration
    @EnableWebMvc
    @Import(PopspotPageConfig.class)
    static class TestConfig {
    }
}

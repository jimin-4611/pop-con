package com.popcon.common.config;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.YamlPropertiesFactoryBean;
import org.springframework.core.io.ClassPathResource;

import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;

/** [공통] 모든 프로필에 적용되는 application.yaml 기본값 */
class ApplicationYamlTest {

    private static Properties load() {
        YamlPropertiesFactoryBean yaml = new YamlPropertiesFactoryBean();
        yaml.setResources(new ClassPathResource("application.yaml"));
        return yaml.getObject();
    }

    /** 스레드 1개면 메일 재시도·추첨 같은 느린 작업이 선점 만료·대기실 입장 스케줄러를 멈춘다 */
    @Test
    void 스케줄러_스레드는_여러_개다() {
        assertThat(Integer.parseInt(load().getProperty("spring.task.scheduling.pool.size", "1")))
                .isGreaterThan(1);
    }

    /** team-dev처럼 cluster가 아닌 프로필도 JS·CSS를 압축해서 보낸다 */
    @Test
    void 응답_압축은_모든_프로필에서_켜진다() {
        Properties properties = load();
        assertThat(properties.getProperty("server.compression.enabled")).isEqualTo("true");
        assertThat(properties.getProperty("server.compression.mime-types")).contains("application/javascript", "text/css");
    }
}

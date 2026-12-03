package com.popcon.common.config;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.YamlPropertiesFactoryBean;
import org.springframework.core.io.ClassPathResource;

import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;

/** [공통] cluster 프로필(application-cluster.yaml)의 DB 커넥션 풀·Tomcat 대기열 설정 */
class ClusterYamlTest {

    private static Properties load() {
        YamlPropertiesFactoryBean yaml = new YamlPropertiesFactoryBean();
        yaml.setResources(new ClassPathResource("application-cluster.yaml"));
        return yaml.getObject();
    }

    /** 공용 원격 개발 DB를 아끼려고 기본값은 10, 부하 테스트는 환경변수(POPCON_DB_POOL_SIZE)로 키운다 */
    @Test
    void 커넥션_풀_크기는_환경변수로_바꾸고_기본값은_10이다() {
        Properties properties = load();
        assertThat(properties.getProperty("spring.datasource.hikari.maximum-pool-size"))
                .isEqualTo("${POPCON_DB_POOL_SIZE:10}");
        assertThat(properties.getProperty("spring.datasource.hikari.minimum-idle"))
                .isEqualTo("${POPCON_DB_POOL_SIZE:10}");
    }

    /** 풀이 다 찼을 때 기본 30초를 기다리면 요청 스레드가 모두 묶인다 */
    @Test
    void 커넥션을_못_얻으면_3초_안에_실패한다() {
        assertThat(load().getProperty("spring.datasource.hikari.connection-timeout"))
                .isEqualTo("${POPCON_DB_POOL_TIMEOUT_MS:3000}");
    }

    /** 예매 오픈 순간 몰리는 연결을 거부하지 않고 잠깐 줄 세운다 */
    @Test
    void 톰캣_연결_대기열을_늘린다() {
        Properties properties = load();
        assertThat(Integer.parseInt(properties.getProperty("server.tomcat.accept-count"))).isGreaterThanOrEqualTo(1000);
        assertThat(Integer.parseInt(properties.getProperty("server.tomcat.max-connections"))).isGreaterThanOrEqualTo(8192);
    }
}

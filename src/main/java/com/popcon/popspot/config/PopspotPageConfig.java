package com.popcon.popspot.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.http.CacheControl;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.ViewControllerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.util.concurrent.TimeUnit;

@Configuration
public class PopspotPageConfig implements WebMvcConfigurer {

    @Override
    public void addViewControllers(ViewControllerRegistry registry) {
        // ?event=, ?tab= 같은 화면 주소를 그대로 넘긴다 (빼면 공유·직접 입력한 링크가 첫 화면으로 간다)
        registry.addRedirectViewController("/", "/popspot/index.html").setKeepQueryParams(true);
        registry.addRedirectViewController("/popspot", "/popspot/index.html").setKeepQueryParams(true);
        registry.addRedirectViewController("/popspot/", "/popspot/index.html").setKeepQueryParams(true);
    }

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        // Vite 빌드 파일(assets/)은 이름에 내용 해시가 붙어 바뀌면 이름도 바뀐다 → 1년 캐시.
        // Cache-Control을 여기서 주면 Spring Security의 no-store 기본 헤더는 붙지 않는다.
        // index.html 등 해시 없는 파일은 아래 핸들러로 가서 배포 직후에도 새 번들을 받는다
        registry.addResourceHandler("/popspot/assets/**")
                .addResourceLocations("classpath:/frontend/popspot/assets/")
                .setCacheControl(CacheControl.maxAge(365, TimeUnit.DAYS).cachePublic().immutable());
        registry.addResourceHandler("/popspot/**")
                .addResourceLocations("classpath:/frontend/popspot/");
    }
}

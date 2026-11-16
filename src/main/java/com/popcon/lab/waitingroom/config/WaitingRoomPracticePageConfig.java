package com.popcon.lab.waitingroom.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.ViewControllerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
@Profile("waiting-room-practice")
public class WaitingRoomPracticePageConfig implements WebMvcConfigurer {

    @Override
    public void addViewControllers(ViewControllerRegistry registry) {
        String page = "/study/waiting-room/ui/index.html";
        registry.addRedirectViewController("/", page);
        registry.addRedirectViewController("/study/waiting-room", page);
        registry.addRedirectViewController("/study/waiting-room/", page);
        registry.addRedirectViewController("/study/waiting-room/ui", page);
        registry.addRedirectViewController("/study/waiting-room/ui/", page);
    }

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        registry.addResourceHandler("/study/waiting-room/ui/**")
                .addResourceLocations("classpath:/waiting-room-practice/");
    }
}

package com.popcon.member.config;

import com.popcon.member.security.SuspendedMemberInterceptor;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** [A-02] 정지 계정 제한을 모든 컨트롤러 요청에 건다 */
@Configuration
public class MemberWebConfig implements WebMvcConfigurer {

    private final SuspendedMemberInterceptor suspendedMemberInterceptor;

    public MemberWebConfig(SuspendedMemberInterceptor suspendedMemberInterceptor) {
        this.suspendedMemberInterceptor = suspendedMemberInterceptor;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(suspendedMemberInterceptor);
    }
}

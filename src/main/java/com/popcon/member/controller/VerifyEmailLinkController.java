package com.popcon.member.controller;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * [M-10] 인증 메일 속 링크(/verify-email?token=...)를 React 화면으로 넘긴다.
 * 여기서는 토큰을 쓰지 않는다. 메일 보안 검사기·미리보기가 링크를 먼저 열어도 인증이 소모되지 않게,
 * 화면이 POST /api/auth/verify-email 로 직접 인증한다.
 */
@Controller
public class VerifyEmailLinkController {

    private final String frontendPath;

    public VerifyEmailLinkController(@Value("${popcon.frontend-path:/popspot/index.html}") String frontendPath) {
        this.frontendPath = frontendPath;
    }

    @GetMapping("/verify-email")
    public String redirect(@RequestParam(name = "token", required = false) String token) {
        String target = UriComponentsBuilder.fromPath(frontendPath)
                .queryParam("verifyToken", token == null ? "" : token)
                .build()
                .encode()
                .toUriString();
        return "redirect:" + target;
    }
}

package com.popcon.member.security;

import com.popcon.member.domain.Member;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.User;

import java.util.List;

/** 세션에 담기는 로그인 회원. 화면 헤더에서 nickname을 쓴다. */
public class LoginMember extends User {

    private final Long memberId;
    private final String nickname;
    private final String status;
    /** [M-10] 로그인 시점 값. 링크로 인증하면 같은 세션에서 바로 갱신한다. 권한 판정은 DB로 다시 한다. */
    private volatile boolean emailVerified;

    public LoginMember(Member member, boolean accountNonLocked) {
        super(member.getLoginId(),
              member.getPassword(),
              !"WITHDRAWN".equals(member.getStatus()),   // enabled
              true,                                      // accountNonExpired
              true,                                      // credentialsNonExpired
              accountNonLocked,
              List.of(new SimpleGrantedAuthority(member.getRole())));
        this.memberId = member.getMemberId();
        this.nickname = member.getNickname();
        this.status = member.getStatus();
        this.emailVerified = member.isEmailVerified();
    }

    public Long getMemberId() { return memberId; }
    public String getNickname() { return nickname; }
    /** SUSPENDED면 제한 모드 (로그인은 허용) */
    public boolean isSuspended() { return "SUSPENDED".equals(status); }
    public boolean isEmailVerified() { return emailVerified; }
    public void markEmailVerified() { this.emailVerified = true; }
}

package com.popcon.member.security;

import com.popcon.member.domain.Member;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.oauth2.core.user.OAuth2User;

import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * 세션에 담기는 로그인 회원. 화면 헤더에서 nickname을 쓴다.
 * [M-09] 소셜 로그인도 같은 객체를 쓰도록 OAuth2User를 함께 구현한다
 * (@AuthenticationPrincipal LoginMember 를 쓰는 기존 코드가 그대로 동작).
 */
public class LoginMember extends User implements OAuth2User {

    private final Long memberId;
    private final String nickname;
    private final String status;
    /** [M-10] 로그인 시점 값. 링크로 인증하면 같은 세션에서 바로 갱신한다. 권한 판정은 DB로 다시 한다. */
    private volatile boolean emailVerified;
    /** [M-09] 소셜 로그인일 때만 값이 있다 (provider). 세션에 들어가므로 작게 둔다 */
    private final Map<String, Object> attributes;

    public LoginMember(Member member, boolean accountNonLocked) {
        this(member, accountNonLocked, Map.of());
    }

    /** [M-09] 소셜 로그인. 소셜 전용 계정은 비밀번호가 없어 빈 문자열로 둔다 (폼 로그인은 LoginUserDetailsService가 막는다) */
    public LoginMember(Member member, String provider) {
        this(member, true, Map.of("provider", provider));
    }

    private LoginMember(Member member, boolean accountNonLocked, Map<String, Object> attributes) {
        super(member.getLoginId(),
              member.getPassword() == null ? "" : member.getPassword(),
              !"WITHDRAWN".equals(member.getStatus()),   // enabled
              true,                                      // accountNonExpired
              true,                                      // credentialsNonExpired
              accountNonLocked,
              List.of(new SimpleGrantedAuthority(member.getRole())));
        this.memberId = member.getMemberId();
        this.nickname = member.getNickname();
        this.status = member.getStatus();
        this.emailVerified = member.isEmailVerified();
        this.attributes = attributes;
    }

    /** Redis 세션(JSON)에서 다시 만들 때만 쓴다 (SessionJsonModule) */
    LoginMember(String username, String password, boolean enabled, boolean accountNonLocked,
                Collection<? extends GrantedAuthority> authorities, Long memberId, String nickname, String status,
                boolean emailVerified, Map<String, Object> attributes) {
        super(username, password, enabled, true, true, accountNonLocked, authorities);
        this.memberId = memberId;
        this.nickname = nickname;
        this.status = status;
        this.emailVerified = emailVerified;
        this.attributes = attributes;
    }

    @Override
    public Map<String, Object> getAttributes() { return attributes; }

    /** OAuth2User 이름 = 아이디 (폼 로그인의 getUsername()과 같은 값) */
    @Override
    public String getName() { return getUsername(); }

    public Long getMemberId() { return memberId; }
    public String getNickname() { return nickname; }
    /** SUSPENDED면 제한 모드 (로그인은 허용) */
    public boolean isSuspended() { return "SUSPENDED".equals(status); }
    public boolean isEmailVerified() { return emailVerified; }
    public void markEmailVerified() { this.emailVerified = true; }
}

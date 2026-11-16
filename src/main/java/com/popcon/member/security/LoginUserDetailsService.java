package com.popcon.member.security;

import com.popcon.common.constant.Policy;
import com.popcon.member.domain.Member;
import com.popcon.member.mapper.MemberMapper;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;

@Service
public class LoginUserDetailsService implements UserDetailsService {

    private final MemberMapper memberMapper;

    public LoginUserDetailsService(MemberMapper memberMapper) {
        this.memberMapper = memberMapper;
    }

    @Override
    public UserDetails loadUserByUsername(String loginId) throws UsernameNotFoundException {
        Member member = memberMapper.findByLoginId(loginId);
        // 소셜 전용 계정(password NULL)은 폼 로그인 불가
        if (member == null || member.getPassword() == null) {
            throw new UsernameNotFoundException("회원 없음");
        }
        LocalDateTime now = LocalDateTime.now(Policy.ZONE);
        boolean nonLocked = member.getLockedUntil() == null || !member.getLockedUntil().isAfter(now);
        return new LoginMember(member, nonLocked);
    }
}

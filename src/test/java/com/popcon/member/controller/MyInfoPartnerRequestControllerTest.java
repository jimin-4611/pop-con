package com.popcon.member.controller;

import com.popcon.member.dto.MyInfoDtos.MyPartnerStatus;
import com.popcon.member.mapper.MemberMapper;
import com.popcon.member.mapper.MemberSuspensionMapper;
import com.popcon.member.mapper.PartnerRequestMapper;
import com.popcon.member.security.LoginMember;
import com.popcon.member.security.SessionEpochService;
import com.popcon.member.service.AdminDashboardService;
import com.popcon.member.service.AdminGuard;
import com.popcon.member.service.MemberSuspensionService;
import com.popcon.member.service.MyAccountException;
import com.popcon.member.service.MyInfoService;
import com.popcon.member.service.PartnerRequestService;
import com.popcon.member.service.SocialLoginService;
import com.popcon.notification.service.ActivityNotifier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** [M-08] 내 정보 관계자 신청 입력 검사 (BBE-4), [A-02][A-03] 관리자 목록 필터 400 (BBE-12) */
class MyInfoPartnerRequestControllerTest {

    private static final long MEMBER = 2L;
    private static final String VALID = """
            {"types":["STAY","SELLER"],"organization":"팝콘숙박","managerName":"김담당",
             "contactEmail":"owner@example.com","contact":"010-1234-5678","introduction":"숙소를 운영해요",
             "privacyAgreed":true}
            """;

    private PartnerRequestService partnerRequests;
    private MockMvc my;
    private MockMvc admin;
    private MemberMapper memberMapper;
    private PartnerRequestMapper requestMapper;

    @BeforeEach
    void setUp() {
        partnerRequests = mock(PartnerRequestService.class);
        my = MockMvcBuilders.standaloneSetup(new MyInfoApiController(mock(MyInfoService.class),
                        mock(SocialLoginService.class), mock(SessionEpochService.class), partnerRequests))
                .setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver())
                .build();

        // 관리자 목록은 실제 서비스(검증 포함)에 매퍼만 가짜로
        memberMapper = mock(MemberMapper.class);
        requestMapper = mock(PartnerRequestMapper.class);
        AdminGuard guard = new AdminGuard(memberMapper);
        SessionEpochService epochs = mock(SessionEpochService.class);
        admin = MockMvcBuilders.standaloneSetup(new AdminApiController(
                        new MemberSuspensionService(memberMapper, mock(MemberSuspensionMapper.class), guard, epochs),
                        new PartnerRequestService(requestMapper, memberMapper, guard, mock(ActivityNotifier.class), epochs),
                        mock(AdminDashboardService.class)))
                .setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver())
                .build();

        LoginMember member = mock(LoginMember.class);
        when(member.getMemberId()).thenReturn(MEMBER);
        SecurityContextHolder.getContext()
                .setAuthentication(new UsernamePasswordAuthenticationToken(member, null, List.of()));
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void 필수_칸이_비면_칸별_오류로_400이고_신청하지_않는다() throws Exception {
        my.perform(post("/api/my/partner-request").contentType("application/json")
                        .content("{\"types\":[\"STAY\"],\"contact\":\"12\",\"privacyAgreed\":false}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("입력값을 확인해 주세요."))
                .andExpect(jsonPath("$.fieldErrors.organization").value("회사명을 입력하세요."))
                .andExpect(jsonPath("$.fieldErrors.contact").exists())
                .andExpect(jsonPath("$.fieldErrors.privacyAgreed").value("개인정보처리방침에 동의해 주세요."));
        verify(partnerRequests, never()).apply(anyLong(), anyList(), any());
    }

    @Test
    void 맞는_입력이면_유형과_숫자만_남긴_연락처로_신청한다() throws Exception {
        when(partnerRequests.apply(eq(MEMBER), anyList(), any()))
                .thenReturn(new MyPartnerStatus(List.of(), List.of(), false, "심사 중", null));

        my.perform(post("/api/my/partner-request").contentType("application/json").content(VALID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.canApply").value(false));
        verify(partnerRequests).apply(eq(MEMBER), eq(List.of("STAY", "SELLER")),
                argThat(app -> "01012345678".equals(app.getContact())));
    }

    @Test
    void 심사_중이면_409_메시지를_그대로_보여_준다() throws Exception {
        when(partnerRequests.apply(eq(MEMBER), anyList(), any()))
                .thenThrow(new MyAccountException(HttpStatus.CONFLICT, "이미 심사 중인 관계자 신청이 있어요."));

        my.perform(post("/api/my/partner-request").contentType("application/json").content(VALID))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("이미 심사 중인 관계자 신청이 있어요."));
    }

    @Test
    void 정지_회원은_403() throws Exception {
        when(partnerRequests.apply(eq(MEMBER), anyList(), any()))
                .thenThrow(new MyAccountException(HttpStatus.FORBIDDEN, "이용이 제한된 계정은 관계자 신청을 할 수 없어요."));

        my.perform(post("/api/my/partner-request").contentType("application/json").content(VALID))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("이용이 제한된 계정은 관계자 신청을 할 수 없어요."));
    }

    @Test
    void 현황은_조회만_한다() throws Exception {
        when(partnerRequests.myStatus(MEMBER))
                .thenReturn(new MyPartnerStatus(List.of(), List.of("ORGANIZER", "STAY", "SELLER"), true, null, null));

        my.perform(get("/api/my/partner-request"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.requestableTypes[1]").value("STAY"));
    }

    @Test
    void 관리자_회원_목록의_모르는_필터는_400과_안내문() throws Exception {
        admin.perform(get("/api/admin/members").param("status", "FOO"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(MemberSuspensionService.INVALID_STATUS_MESSAGE));
        admin.perform(get("/api/admin/members").param("role", "FOO"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(MemberSuspensionService.INVALID_ROLE_MESSAGE));
        admin.perform(get("/api/admin/members").param("status", "ACTIVE").param("role", "ROLE_USER"))
                .andExpect(status().isOk());
    }

    @Test
    void 관리자_관계자_신청_목록의_모르는_상태는_400과_안내문() throws Exception {
        admin.perform(get("/api/admin/partner-requests").param("status", "bogus"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(PartnerRequestService.INVALID_STATUS_MESSAGE));
        admin.perform(get("/api/admin/partner-requests").param("status", "PENDING"))
                .andExpect(status().isOk());
        admin.perform(get("/api/admin/partner-requests"))
                .andExpect(status().isOk());
    }
}

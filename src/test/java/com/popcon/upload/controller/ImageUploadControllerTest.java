package com.popcon.upload.controller;

import com.popcon.member.security.LoginMember;
import com.popcon.upload.dto.ImageUploadResponse;
import com.popcon.upload.service.ImageUploadException;
import com.popcon.upload.service.ImageUploadException.Reason;
import com.popcon.upload.service.ImageUploadService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** [공통] 이미지 업로드 API 응답 모양: 성공은 201 {"url"}, 실패는 {"message", "code"}와 상태 코드 */
class ImageUploadControllerTest {
    private static final String URL = "/uploads/images/2026/11/3f2a9c4e-5b1d-4e8f-9a7b-1c2d3e4f5a6b.png";
    private static final MockMultipartFile PNG = new MockMultipartFile("image", "poster.png", "image/png", new byte[]{1});

    private ImageUploadService service;
    private LoginMember member;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        service = mock(ImageUploadService.class);
        mvc = MockMvcBuilders.standaloneSetup(new ImageUploadController(service))
                .setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver())
                .build();
        member = mock(LoginMember.class);
        SecurityContextHolder.getContext()
                .setAuthentication(new UsernamePasswordAuthenticationToken(member, null, List.of()));
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void 올리면_201과_저장된_주소를_준다() throws Exception {
        when(service.upload(same(member), any())).thenReturn(new ImageUploadResponse(URL));

        mvc.perform(multipart("/api/uploads/images").file(PNG))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", URL))
                .andExpect(jsonPath("$.url").value(URL));
    }

    @ParameterizedTest
    @EnumSource(Reason.class)
    void 거절_이유마다_상태_코드와_한국어_메시지와_코드를_준다(Reason reason) throws Exception {
        when(service.upload(same(member), any())).thenThrow(new ImageUploadException(reason));

        mvc.perform(multipart("/api/uploads/images").file(PNG))
                .andExpect(status().is(reason.status().value()))
                .andExpect(jsonPath("$.message").value(reason.message()))
                .andExpect(jsonPath("$.code").value(reason.name()));
    }

    @Test
    void 이미지_파트가_없으면_400() throws Exception {
        mvc.perform(multipart("/api/uploads/images")
                        .file(new MockMultipartFile("file", "poster.png", "image/png", new byte[]{1})))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(Reason.MISSING_IMAGE.name()))
                .andExpect(jsonPath("$.message").value(Reason.MISSING_IMAGE.message()));
    }
}

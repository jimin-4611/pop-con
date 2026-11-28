package com.popcon.member.dto;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Past;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;

/**
 * [M-09] 소셜 가입 회원의 추가 정보. 일반 가입(SignupForm, M-01)과 같은 규칙이고 아이디·비밀번호만 없다.
 * 소셜 서비스가 인증한 이메일이 이미 있으면 email은 무시한다 (SocialLoginService).
 */
public class SocialProfileForm {

    @NotBlank(message = "이름을 입력하세요.")
    @Size(max = 50, message = "이름은 50자 이내입니다.")
    private String name;

    @NotBlank(message = "닉네임을 입력하세요.")
    @Size(max = 30, message = "닉네임은 30자 이내입니다.")
    private String nickname;

    @NotBlank(message = "이메일을 입력하세요.")
    @Email(message = "이메일 형식이 아닙니다.")
    @Size(max = 100, message = "이메일은 100자 이내입니다.")
    private String email;

    /** DB에는 숫자만 저장 ('-'는 setter에서 지움). 본인인증은 범위 밖이라 형식만 검사 */
    @NotBlank(message = "휴대폰 번호를 입력하세요.")
    @Pattern(regexp = "^01[016789][0-9]{7,8}$", message = "휴대폰 번호를 정확히 입력하세요. (예: 010-1234-5678)")
    private String phone;

    /** 만 14세 검사는 AuthApiController */
    @NotNull(message = "생년월일을 입력하세요.")
    @Past(message = "생년월일을 확인하세요.")
    private LocalDate birthDate;

    @NotBlank(message = "성별을 선택하세요.")
    @Pattern(regexp = "^[MF]$", message = "성별을 선택하세요.")
    private String gender;

    @AssertTrue(message = "만 14세 이상 이용에 동의해 주세요.")
    private boolean agreeAge;

    @AssertTrue(message = "서비스 이용약관에 동의해 주세요.")
    private boolean agreeTerms;

    @AssertTrue(message = "개인정보 수집 및 이용에 동의해 주세요.")
    private boolean agreePrivacy;

    @AssertTrue(message = "모바일 티켓 본인확인 서비스에 동의해 주세요.")
    private boolean agreeIdentity;

    private boolean agreeMarketing;

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getNickname() { return nickname; }
    public void setNickname(String nickname) { this.nickname = nickname; }
    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }
    public String getPhone() { return phone; }
    public void setPhone(String phone) { this.phone = phone == null ? null : phone.replaceAll("[^0-9]", ""); }
    public LocalDate getBirthDate() { return birthDate; }
    public void setBirthDate(LocalDate birthDate) { this.birthDate = birthDate; }
    public String getGender() { return gender; }
    public void setGender(String gender) { this.gender = gender; }
    public boolean isAgreeAge() { return agreeAge; }
    public void setAgreeAge(boolean agreeAge) { this.agreeAge = agreeAge; }
    public boolean isAgreeTerms() { return agreeTerms; }
    public void setAgreeTerms(boolean agreeTerms) { this.agreeTerms = agreeTerms; }
    public boolean isAgreePrivacy() { return agreePrivacy; }
    public void setAgreePrivacy(boolean agreePrivacy) { this.agreePrivacy = agreePrivacy; }
    public boolean isAgreeIdentity() { return agreeIdentity; }
    public void setAgreeIdentity(boolean agreeIdentity) { this.agreeIdentity = agreeIdentity; }
    public boolean isAgreeMarketing() { return agreeMarketing; }
    public void setAgreeMarketing(boolean agreeMarketing) { this.agreeMarketing = agreeMarketing; }
}

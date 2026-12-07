package com.popcon.member.dto;

import com.popcon.member.service.MemberFormat;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Past;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;

/**
 * [M-01] 회원가입 요청.
 * 행사 주최사(memberType = ORGANIZER)로 가입하면 organizer 정보로 관계자 신청(M-08)도 함께 만든다.
 * 승인(A-03) 전까지는 일반 회원(ROLE_USER)이다.
 */
public class SignupForm {

    public static final String TYPE_USER = "USER";
    public static final String TYPE_ORGANIZER = "ORGANIZER";

    /** USER(일반 관람객) / ORGANIZER(행사 주최사, 승인 대기) */
    @Pattern(regexp = "^(USER|ORGANIZER)$", message = "회원 유형을 선택하세요.")
    private String memberType = TYPE_USER;

    /** DDL 주석: 영문·숫자 4~20자 */
    @NotBlank(message = MemberFormat.LOGIN_ID_REQUIRED_MESSAGE)
    @Pattern(regexp = MemberFormat.LOGIN_ID_REGEX, message = MemberFormat.LOGIN_ID_MESSAGE)
    private String loginId;

    // 비밀번호 세부 규칙(영문·숫자·특수문자 중 2종)은 AuthApiController에서 검사
    @NotBlank(message = "비밀번호를 입력하세요.")
    @Size(min = 8, max = 64, message = "비밀번호는 8~64자입니다.")
    private String password;

    @NotBlank(message = "비밀번호 확인을 입력하세요.")
    private String passwordConfirm;

    @NotBlank(message = "이름을 입력하세요.")
    @Size(max = 50, message = "이름은 50자 이내입니다.")
    private String name;

    @NotBlank(message = "닉네임을 입력하세요.")
    @Size(max = 30, message = "닉네임은 30자 이내입니다.")
    private String nickname;

    @NotBlank(message = MemberFormat.EMAIL_REQUIRED_MESSAGE)
    @Email(regexp = MemberFormat.EMAIL_REGEX, message = MemberFormat.EMAIL_MESSAGE)
    @Size(max = MemberFormat.EMAIL_MAX, message = MemberFormat.EMAIL_TOO_LONG_MESSAGE)
    private String email;

    /** 휴대폰 번호. DB에는 숫자만 저장 ('-'는 setter에서 지움). 본인인증은 범위 밖이라 형식만 검사 */
    @NotBlank(message = "휴대폰 번호를 입력하세요.")
    @Pattern(regexp = "^01[016789][0-9]{7,8}$", message = "휴대폰 번호를 정확히 입력하세요. (예: 010-1234-5678)")
    private String phone;

    /** 생년월일 (화면의 YYMMDD를 yyyy-MM-dd로 바꿔 보낸다). 하한·만 14세 검사는 AuthApiController (MemberFormat) */
    @NotNull(message = "생년월일을 입력하세요.")
    @Past(message = MemberFormat.BIRTH_DATE_MESSAGE)
    private LocalDate birthDate;

    @NotBlank(message = "성별을 선택하세요.")
    @Pattern(regexp = "^[MF]$", message = "성별을 선택하세요.")
    private String gender;

    // 필수 약관 4종 + 선택 1종 (가입 화면의 기존 약관 양식)
    @AssertTrue(message = "만 14세 이상 이용에 동의해 주세요.")
    private boolean agreeAge;
    @AssertTrue(message = "서비스 이용약관에 동의해 주세요.")
    private boolean agreeTerms;
    @AssertTrue(message = "개인정보 수집 및 이용에 동의해 주세요.")
    private boolean agreePrivacy;
    @AssertTrue(message = "모바일 티켓 본인확인 서비스에 동의해 주세요.")
    private boolean agreeIdentity;
    private boolean agreeMarketing;

    /** 행사 주최사로 가입할 때만 (memberType = ORGANIZER) */
    @Valid
    private OrganizerApplication organizer;

    public boolean isOrganizer() { return TYPE_ORGANIZER.equals(memberType); }

    /** 전화번호는 숫자만 저장한다 ('-', 공백 등 제거). null은 그대로 */
    static String digitsOnly(String value) {
        return value == null ? null : value.replaceAll("[^0-9]", "");
    }

    public String getMemberType() { return memberType; }
    public void setMemberType(String memberType) { this.memberType = memberType == null ? TYPE_USER : memberType; }
    public String getLoginId() { return loginId; }
    public void setLoginId(String loginId) { this.loginId = loginId; }
    public String getPassword() { return password; }
    public void setPassword(String password) { this.password = password; }
    public String getPasswordConfirm() { return passwordConfirm; }
    public void setPasswordConfirm(String passwordConfirm) { this.passwordConfirm = passwordConfirm; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getNickname() { return nickname; }
    public void setNickname(String nickname) { this.nickname = nickname; }
    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }
    public String getPhone() { return phone; }
    public void setPhone(String phone) { this.phone = digitsOnly(phone); }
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
    public OrganizerApplication getOrganizer() { return organizer; }
    public void setOrganizer(OrganizerApplication organizer) { this.organizer = organizer; }

    /** [M-08] 행사 주최사 신청 정보 (partner_request) */
    public static class OrganizerApplication {

        @NotBlank(message = "회사명을 입력하세요.")
        @Size(max = 100, message = "회사명은 100자 이내입니다.")
        private String organization;

        @NotBlank(message = "담당자명을 입력하세요.")
        @Size(max = 50, message = "담당자명은 50자 이내입니다.")
        private String managerName;

        /** 답변을 받을 이메일 (회원 이메일과 별개) */
        @NotBlank(message = "답변을 받을 이메일을 입력하세요.")
        @Email(message = "이메일 형식이 아닙니다.")
        @Size(max = 100, message = "이메일은 100자 이내입니다.")
        private String contactEmail;

        /** 담당자 연락처. DB에는 숫자만 저장 ('-'는 setter에서 지움). 휴대폰·일반전화·대표번호 8~11자리 */
        @NotBlank(message = "연락처를 입력하세요.")
        @Pattern(regexp = "^[0-9]{8,11}$", message = "연락처를 확인하세요. (예: 010-0000-0000, 02-123-4567)")
        private String contact;

        @Size(max = 100, message = "팝업 이름은 100자 이내입니다.")
        private String plannedEventName;

        @jakarta.validation.constraints.Min(value = 1, message = "예상 방문자 수는 1 이상이어야 합니다.")
        @jakarta.validation.constraints.Max(value = 10_000_000, message = "예상 방문자 수를 확인하세요.")
        private Integer expectedDailyVisitors;

        @NotBlank(message = "문의 내용을 입력하세요.")
        @Size(max = 1000, message = "문의 내용은 1000자 이내입니다.")
        private String introduction;

        @AssertTrue(message = "개인정보처리방침에 동의해 주세요.")
        private boolean privacyAgreed;

        public String getOrganization() { return organization; }
        public void setOrganization(String organization) { this.organization = organization; }
        public String getManagerName() { return managerName; }
        public void setManagerName(String managerName) { this.managerName = managerName; }
        public String getContactEmail() { return contactEmail; }
        public void setContactEmail(String contactEmail) { this.contactEmail = contactEmail; }
        public String getContact() { return contact; }
        public void setContact(String contact) { this.contact = digitsOnly(contact); }
        public String getPlannedEventName() { return plannedEventName; }
        public void setPlannedEventName(String plannedEventName) { this.plannedEventName = plannedEventName; }
        public Integer getExpectedDailyVisitors() { return expectedDailyVisitors; }
        public void setExpectedDailyVisitors(Integer expectedDailyVisitors) { this.expectedDailyVisitors = expectedDailyVisitors; }
        public String getIntroduction() { return introduction; }
        public void setIntroduction(String introduction) { this.introduction = introduction; }
        public boolean isPrivacyAgreed() { return privacyAgreed; }
        public void setPrivacyAgreed(boolean privacyAgreed) { this.privacyAgreed = privacyAgreed; }
    }
}

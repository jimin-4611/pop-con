package com.popcon.member.security;

import com.fasterxml.jackson.annotation.JsonAutoDetect;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.JsonDeserializer;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.fasterxml.jackson.databind.module.SimpleModule;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.jackson2.SecurityJackson2Modules;

import java.io.IOException;
import java.util.Map;
import java.util.Set;

/**
 * [M-01][M-09] Redis 세션을 JSON으로 저장할 때 우리 클래스를 읽고 쓰는 법.
 * JDK 직렬화는 Redis에 쓸 수 있는 사람이 임의 객체를 세션에 넣어 역직렬화하게 만들 수 있다.
 * JSON은 Spring Security 허용 목록에 있는 타입과 여기서 등록한 클래스만 다시 만든다.
 * 세션에 새 클래스를 넣으려면 여기에 믹스인을 추가한다 (없으면 세션 저장이 실패한다).
 */
public final class SessionJsonModule extends SimpleModule {

    public SessionJsonModule() {
        super(SessionJsonModule.class.getName());
    }

    /** Spring Security 모듈(로그인 정보, 저장된 요청, 소셜 로그인 요청), 날짜, 우리 클래스를 등록한 ObjectMapper */
    public static ObjectMapper objectMapper(ClassLoader classLoader) {
        ObjectMapper mapper = new ObjectMapper();
        mapper.registerModules(SecurityJackson2Modules.getModules(classLoader));
        mapper.registerModule(new JavaTimeModule());
        mapper.registerModule(new SessionJsonModule());
        return mapper;
    }

    @Override
    public void setupModule(SetupContext context) {
        context.setMixInAnnotations(LoginMember.class, LoginMemberMixin.class);
        context.setMixInAnnotations(SocialLoginSession.Pending.class, TypedMixin.class);
        context.setMixInAnnotations(SocialProfile.class, TypedMixin.class);
    }

    /** final 클래스(record)도 클래스 이름을 남겨 같은 타입으로 다시 읽는다 */
    @JsonTypeInfo(use = JsonTypeInfo.Id.CLASS, include = JsonTypeInfo.As.PROPERTY)
    @JsonIgnoreProperties(ignoreUnknown = true)
    abstract static class TypedMixin {
    }

    /** 필드 기준으로 저장한다 (비밀번호는 로그인 직후 지워져 null로 저장된다) */
    @JsonTypeInfo(use = JsonTypeInfo.Id.CLASS, include = JsonTypeInfo.As.PROPERTY)
    @JsonDeserialize(using = LoginMemberDeserializer.class)
    @JsonAutoDetect(fieldVisibility = JsonAutoDetect.Visibility.ANY,
            getterVisibility = JsonAutoDetect.Visibility.NONE, isGetterVisibility = JsonAutoDetect.Visibility.NONE)
    @JsonIgnoreProperties(ignoreUnknown = true)
    abstract static class LoginMemberMixin {
    }

    static final class LoginMemberDeserializer extends JsonDeserializer<LoginMember> {
        private static final TypeReference<Set<SimpleGrantedAuthority>> AUTHORITIES = new TypeReference<>() {
        };

        @Override
        public LoginMember deserialize(JsonParser parser, DeserializationContext context) throws IOException {
            ObjectMapper mapper = (ObjectMapper) parser.getCodec();
            JsonNode node = mapper.readTree(parser);
            Set<SimpleGrantedAuthority> authorities = mapper.convertValue(node.get("authorities"), AUTHORITIES);
            // 소셜 로그인 attributes에는 provider 하나만 둔다 (LoginMember)
            String provider = node.path("attributes").path("provider").asText(null);
            JsonNode memberId = node.get("memberId");
            return new LoginMember(
                    node.path("username").asText(),
                    node.path("password").asText(""),
                    node.path("enabled").asBoolean(),
                    node.path("accountNonLocked").asBoolean(),
                    authorities,
                    memberId == null || memberId.isNull() ? null : memberId.asLong(),
                    node.path("nickname").asText(null),
                    node.path("status").asText(null),
                    node.path("emailVerified").asBoolean(),
                    provider == null ? Map.of() : Map.of("provider", provider));
        }
    }
}

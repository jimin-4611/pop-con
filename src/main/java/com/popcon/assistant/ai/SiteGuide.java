package com.popcon.assistant.ai;

import com.popcon.common.constant.Policy;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * [S] AI 어시스턴트가 이용 안내 질문에 답할 때 근거로 삼는 사이트 안내서 (resources/assistant/site-guide.md).
 * 정책 숫자는 문서에 직접 쓰지 않고 {{Policy 상수 이름}}으로 적는다. 시작할 때 Policy 값으로 채우고,
 * 없는 이름이 있으면 서버가 뜨지 않게 해서 안내와 실제 동작이 어긋나지 않게 한다.
 */
@Component
public class SiteGuide {

    private static final String RESOURCE = "assistant/site-guide.md";
    private static final Pattern PLACEHOLDER = Pattern.compile("\\{\\{([A-Z0-9_]+)}}");

    private final String text;

    public SiteGuide() {
        this(load());
    }

    SiteGuide(String template) {
        this.text = fill(template);
    }

    public String text() {
        return text;
    }

    static String fill(String template) {
        Matcher matcher = PLACEHOLDER.matcher(template);
        return matcher.replaceAll(match -> Matcher.quoteReplacement(policyValue(match.group(1))));
    }

    private static String policyValue(String name) {
        try {
            Field field = Policy.class.getField(name);
            if (!Modifier.isStatic(field.getModifiers())) {
                throw new IllegalStateException("사이트 안내서의 {{" + name + "}}는 Policy 상수가 아닙니다.");
            }
            return String.valueOf(field.get(null));
        } catch (NoSuchFieldException | IllegalAccessException e) {
            throw new IllegalStateException("사이트 안내서의 {{" + name + "}}에 해당하는 Policy 상수가 없습니다.", e);
        }
    }

    private static String load() {
        try (InputStream in = new ClassPathResource(RESOURCE).getInputStream()) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException("사이트 안내서(" + RESOURCE + ")를 읽지 못했습니다.", e);
        }
    }
}

package com.popcon.mail.service;

import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import org.springframework.web.util.HtmlUtils;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * [N-04] 메일 본문 만들기.
 * 템플릿은 React(frontend/src/mail)로 작성하고 npm run build:mail 로 정적 HTML을 만들어
 * src/main/resources/&lt;이름&gt;.html 에 둔다. 여기서는 {{변수}} 자리를 HTML 이스케이프한 값으로 채운다.
 */
@Component
public class MailTemplateRenderer {

    private static final Pattern SLOT = Pattern.compile("\\{\\{([A-Za-z0-9_]+)}}");

    private final Map<String, String> cache = new ConcurrentHashMap<>();

    /**
     * @param template 템플릿 이름 (예: "mail/signup-verify" → classpath:mail/signup-verify.html)
     * @param vars     자리 이름 → 값. 템플릿에 있는 자리는 빠짐없이 있어야 한다.
     */
    public String render(String template, Map<String, ?> vars) {
        String html = cache.computeIfAbsent(template, MailTemplateRenderer::load);
        Matcher m = SLOT.matcher(html);
        StringBuilder out = new StringBuilder(html.length() + 256);
        while (m.find()) {
            String name = m.group(1);
            if (!vars.containsKey(name) || vars.get(name) == null) {
                throw new IllegalArgumentException("메일 템플릿 " + template + "에 {{" + name + "}} 값이 없습니다.");
            }
            String value = HtmlUtils.htmlEscape(String.valueOf(vars.get(name)), StandardCharsets.UTF_8.name());
            m.appendReplacement(out, Matcher.quoteReplacement(value));
        }
        m.appendTail(out);
        return out.toString();
    }

    private static String load(String template) {
        ClassPathResource resource = new ClassPathResource(template + ".html");
        if (!resource.exists()) {
            throw new IllegalStateException("메일 템플릿이 없습니다: " + template
                    + ".html (frontend에서 npm run build:mail 실행)");
        }
        try (InputStream in = resource.getInputStream()) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException("메일 템플릿을 읽지 못했습니다: " + template, e);
        }
    }
}

package vn.meetmate.notification.service;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.thymeleaf.context.Context;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.templatemode.TemplateMode;
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * MINH-33 (UC-NOTI-02): mọi template email dựng được với SpEL như lúc chạy thật, có link meetmate:// và hướng dẫn
 * cài MeetMate (bước 3). Dữ liệu gồm mọi biến các template dùng, cả nhánh true và false của cờ.
 */
class EmailTemplatesTest {
    private static final String LINK = "meetmate://tasks/cccccccc-cccc-4ccc-8ccc-cccccccccccc";

    @Test
    void everyTemplateRendersWithLinkAndInstallHint() throws IOException {
        SpringTemplateEngine engine = engine();
        List<String> names = templateNames();
        assertThat(names).contains("task-due-soon", "task-overdue", "task-assigned", "notification-notice");
        for (String name : names) {
            for (boolean flag : new boolean[]{true, false}) {
                String html = engine.process("email/" + name, new Context(Locale.forLanguageTag("vi"), data(flag)));
                assertThat(html).as(name).contains(LINK).contains("Chưa cài MeetMate?")
                        .doesNotContain("${");
            }
        }
    }

    @Test
    void overdueWordingDependsOnRecipient() {
        SpringTemplateEngine engine = engine();
        String toAssignee = engine.process("email/task-overdue", new Context(Locale.ROOT, data(true)));
        String toHost = engine.process("email/task-overdue", new Context(Locale.ROOT, data(false)));
        assertThat(toAssignee).contains("bạn phụ trách đã quá hạn").doesNotContain("mà chưa hoàn thành");
        assertThat(toHost).contains("đã quá hạn mà chưa hoàn thành").doesNotContain("bạn phụ trách");
    }

    private static SpringTemplateEngine engine() {
        ClassLoaderTemplateResolver resolver = new ClassLoaderTemplateResolver();
        resolver.setPrefix("templates/");
        resolver.setSuffix(".html");
        resolver.setTemplateMode(TemplateMode.HTML);
        resolver.setCharacterEncoding("UTF-8");
        SpringTemplateEngine engine = new SpringTemplateEngine();
        engine.setTemplateResolver(resolver);
        return engine;
    }

    private static List<String> templateNames() throws IOException {
        List<String> names = new ArrayList<>();
        for (Resource resource : new PathMatchingResourcePatternResolver()
                .getResources("classpath:templates/email/*.html")) {
            String file = resource.getFilename();
            names.add(file.substring(0, file.length() - ".html".length()));
        }
        return names;
    }

    private static Map<String, Object> data(boolean flag) {
        Map<String, Object> data = new HashMap<>();
        for (String key : new String[]{"subject", "title", "heading", "body", "teamName", "timezone", "startAt",
                "previousStartAt", "hostName", "invitedByName", "displayName", "email", "expiresAt", "dueAt",
                "reason", "overview", "externalMeetingUrl", "durationMinutes"}) {
            data.put(key, "giá trị " + key);
        }
        for (String key : new String[]{"removed", "aiGenerated", "assignee", "fromMeeting", "hasAccount",
                "republished", "termsChanged"}) {
            data.put(key, flag);
        }
        data.put("decisions", flag ? List.of("Chốt phạm vi") : List.of());
        data.put("link", LINK);
        return data;
    }
}

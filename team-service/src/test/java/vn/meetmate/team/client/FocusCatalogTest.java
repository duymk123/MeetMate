package vn.meetmate.team.client;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import vn.meetmate.team.common.ErrorCode;
import vn.meetmate.team.exception.BusinessException;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class FocusCatalogTest {
    private static final String URL = "http://focus.test/internal/app-catalog/items?keys=figma,zalo,old-chat";

    @Test
    void sendsKeysAsOneListAndTrustsOnlyFoundKeys() {
        var builder = RestClient.builder().baseUrl("http://focus.test");
        var server = MockRestServiceServer.bindTo(builder).build();
        var catalog = new FocusCatalog(builder.build());
        // focus-service báo thiếu sai: khóa không nằm trong found vẫn bị coi là không có.
        server.expect(requestTo(URL)).andExpect(method(HttpMethod.GET)).andRespond(withSuccess(
                "{\"found\":[\"figma\",\"zalo\"],\"missing\":[]}", MediaType.APPLICATION_JSON));
        server.expect(requestTo(URL)).andRespond(withSuccess(
                "{\"found\":[\"figma\"],\"missing\":[\"zalo\",\"old-chat\"]}", MediaType.APPLICATION_JSON));
        assertThat(catalog.missing(List.of("figma", "zalo", "old-chat"))).containsExactly("old-chat");
        assertThat(catalog.missing(List.of("figma", "zalo", "old-chat"))).containsExactly("zalo", "old-chat");
        server.verify();
    }

    @Test
    void reportsUnavailableOnErrorsOrBrokenBody() {
        var builder = RestClient.builder().baseUrl("http://focus.test");
        var server = MockRestServiceServer.bindTo(builder).build();
        var catalog = new FocusCatalog(builder.build());
        server.expect(requestTo(URL)).andRespond(withServerError());
        server.expect(requestTo(URL)).andRespond(withSuccess("{\"missing\":[]}", MediaType.APPLICATION_JSON));
        for (int i = 0; i < 2; i++) {
            assertThatThrownBy(() -> catalog.missing(List.of("figma", "zalo", "old-chat")))
                    .isInstanceOfSatisfying(BusinessException.class,
                            error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.FOCUS_SERVICE_UNAVAILABLE));
        }
        server.verify();
    }
}

package vn.meetmate.team.client;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import vn.meetmate.team.common.ErrorCode;
import vn.meetmate.team.common.LlmMode;
import vn.meetmate.team.exception.BusinessException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class AiLlmModesTest {
    private static final String URL = "http://ai.test/internal/llm-modes";
    private static final String MODES = """
            [{"mode":"EXTERNAL_API","enabled":false,"healthy":true},{"mode":"INTERNAL","enabled":true,"healthy":false}]
            """;

    @Test
    void acceptsOnlyModesTheAdminEnabled() {
        var builder = RestClient.builder().baseUrl("http://ai.test");
        var server = MockRestServiceServer.bindTo(builder).build();
        var modes = new AiLlmModes(builder.build());
        server.expect(requestTo(URL)).andExpect(method(HttpMethod.GET)).andRespond(withSuccess(MODES, MediaType.APPLICATION_JSON));
        server.expect(requestTo(URL)).andRespond(withSuccess(MODES, MediaType.APPLICATION_JSON));
        server.expect(requestTo(URL)).andRespond(withSuccess("[{\"mode\":\"EXTERNAL_API\",\"healthy\":true}]",
                MediaType.APPLICATION_JSON));
        // healthy chỉ là kết quả gọi thử gần nhất; enabled mới là cấu hình của admin.
        assertThat(modes.enabled(LlmMode.INTERNAL)).isTrue();
        assertThat(modes.enabled(LlmMode.EXTERNAL_API)).isFalse();
        assertThat(modes.enabled(LlmMode.EXTERNAL_API)).isFalse();
        server.verify();
    }

    @Test
    void reportsUnavailableOnErrorsOrBrokenBody() {
        var builder = RestClient.builder().baseUrl("http://ai.test");
        var server = MockRestServiceServer.bindTo(builder).build();
        var modes = new AiLlmModes(builder.build());
        server.expect(requestTo(URL)).andRespond(withServerError());
        server.expect(requestTo(URL)).andRespond(withSuccess("{\"mode\":\"INTERNAL\"}", MediaType.APPLICATION_JSON));
        for (int i = 0; i < 2; i++) {
            assertThatThrownBy(() -> modes.enabled(LlmMode.INTERNAL))
                    .isInstanceOfSatisfying(BusinessException.class,
                            error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.AI_SERVICE_UNAVAILABLE));
        }
        server.verify();
    }
}

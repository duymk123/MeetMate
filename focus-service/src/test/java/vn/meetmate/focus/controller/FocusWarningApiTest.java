package vn.meetmate.focus.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import vn.meetmate.focus.messaging.KafkaTopics;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Phần focus-service của UC-FOCUS-04. Cuộc họp mẫu dài 3720 giây, PAUSED từ giây 1320 tới 1500. */
class FocusWarningApiTest extends MeetingFlowApiTest {
    private static final int ENDED = 3720;
    private static final String LIVE_STATUS = "/api/v1/focus/meetings/" + MEETING + "/live-status";
    private static final String MY_DETAIL = "/api/v1/focus/me/meetings/" + MEETING;

    // ---- Luồng chính ----

    @Test
    void raisingStoresTheWarningAndUpdatesTheHostCounts() throws Exception {
        started(UNCHANGED);
        String ha = sessionId(open(HA));
        open(MINH);
        setTime(300);
        mvc.perform(raiseRequest(ha, HA, youtube(100, null))).andExpect(status().isCreated())
                .andExpect(jsonPath("$.sessionId").value(ha))
                .andExpect(jsonPath("$.meetingId").value(MEETING.toString()))
                .andExpect(jsonPath("$.userId").value(HA.toString()))
                .andExpect(jsonPath("$.signal").value("S1_OFF_MEETING_APP"))
                .andExpect(jsonPath("$.appCategory").value("VIDEO"))
                .andExpect(jsonPath("$.catalogItemName").value("YouTube"))
                .andExpect(jsonPath("$.startedAt").value(time(100).toString()))
                .andExpect(jsonPath("$.endedAt").isEmpty())
                .andExpect(jsonPath("$.offsetMs").value(100_000))
                .andExpect(jsonPath("$.confidence").value(0.95))
                .andExpect(jsonPath("$.status").value("RAISED"));
        // Cảnh báo thứ hai của cùng một người không đổi số người.
        raise(ha, HA, idle(50, null));

        assertThat(counts()).containsExactly("0/1", "0/2", "1/2");
        assertThat(liveStatus().getLast().toString()).doesNotContain(HA.toString());
        mvc.perform(get(LIVE_STATUS).with(user(LAN))).andExpect(status().isOk())
                .andExpect(jsonPath("$.meetingId").value(MEETING.toString()))
                .andExpect(jsonPath("$.distractedCount").value(1))
                .andExpect(jsonPath("$.monitoredCount").value(2))
                .andExpect(jsonPath("$.updatedAt").value(time(300).toString()))
                .andExpect(content().string(not(containsString(HA.toString()))));
    }

    @Test
    void endingIsAcceptedOnce() throws Exception {
        started(UNCHANGED);
        String ha = sessionId(open(HA));
        setTime(300);
        String warning = raise(ha, HA, youtube(100, null));
        expectError(endRequest(warning, MINH, 360), 404, "NOT_FOUND");
        expectError(endRequest(warning, LAN, 360), 404, "NOT_FOUND");
        expectError(endRequest(UUID.randomUUID().toString(), HA, 360), 404, "NOT_FOUND");
        expectError(endRequest(warning, HA, 99), 400, "VALIDATION_ERROR");
        expectError(body(patch("/api/v1/focus/warnings/" + warning), Map.of()).with(user(HA)), 400,
                "VALIDATION_ERROR");
        mvc.perform(body(patch("/api/v1/focus/warnings/" + warning), Map.of("endedAt", time(360).toString())))
                .andExpect(status().isUnauthorized());

        setTime(365);
        for (int attempt = 0; attempt < 2; attempt++) {
            mvc.perform(endRequest(warning, HA, 360)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.endedAt").value(time(360).toString()))
                    .andExpect(jsonPath("$.durationSeconds").value(260))
                    .andExpect(jsonPath("$.status").value("RAISED"));
        }
        expectError(endRequest(warning, HA, 350), 409, "INVALID_STATE");
        expectError(endRequest(warning, HA, 364), 409, "INVALID_STATE");
        assertThat(counts()).containsExactly("0/1", "1/1", "0/1");
    }

    @Test
    void fastClientClockEndsTheWarningNow() throws Exception {
        started(UNCHANGED);
        String ha = sessionId(open(HA));
        setTime(300);
        mvc.perform(endRequest(raise(ha, HA, youtube(100, null)), HA, 3000)).andExpect(status().isOk())
                .andExpect(jsonPath("$.endedAt").value(time(300).toString()));
        mvc.perform(raiseRequest(ha, HA, idle(100, 3000))).andExpect(status().isCreated())
                .andExpect(jsonPath("$.endedAt").value(time(300).toString()));
    }

    // ---- A2: gửi lặp ----

    @Test
    void repeatingTheSameEventReturnsTheFirstWarning() throws Exception {
        started(UNCHANGED);
        String ha = sessionId(open(HA));
        String minh = sessionId(open(MINH));
        setTime(300);
        ObjectNode event = youtube(100, null);
        String warning = raise(ha, HA, event);
        mvc.perform(raiseRequest(ha, HA, event)).andExpect(status().isOk())
                .andExpect(jsonPath("$.warningId").value(warning)).andExpect(jsonPath("$.endedAt").isEmpty());
        assertThat(counts()).containsExactly("0/1", "0/2", "1/2");

        // Phản hồi đầu bị mất rồi tín hiệu hết: lần gửi lại kèm endedAt phải đóng được cảnh báo.
        mvc.perform(raiseRequest(ha, HA, event.put("endedAt", time(260).toString()))).andExpect(status().isOk())
                .andExpect(jsonPath("$.warningId").value(warning))
                .andExpect(jsonPath("$.durationSeconds").value(160));
        mvc.perform(raiseRequest(ha, HA, event.put("endedAt", time(270).toString()))).andExpect(status().isOk())
                .andExpect(jsonPath("$.durationSeconds").value(160));
        assertThat(counts()).containsExactly("0/1", "0/2", "1/2", "0/2");

        // clientEventId chỉ duy nhất trong một phiên.
        assertThat(raise(minh, MINH, event)).isNotEqualTo(warning);
    }

    @Test
    void parallelRepeatsCreateOneWarning() throws Exception {
        started(UNCHANGED);
        String ha = sessionId(open(HA));
        setTime(300);
        ObjectNode event = youtube(100, null);
        CyclicBarrier barrier = new CyclicBarrier(4);
        List<Integer> statuses = new ArrayList<>();
        try (var pool = Executors.newFixedThreadPool(4)) {
            Callable<Integer> task = () -> {
                MockHttpServletRequestBuilder request = raiseRequest(ha, HA, event);
                barrier.await();
                return mvc.perform(request).andReturn().getResponse().getStatus();
            };
            for (Future<Integer> result : pool.invokeAll(List.of(task, task, task, task))) {
                statuses.add(result.get());
            }
        }
        assertThat(statuses).containsExactlyInAnyOrder(201, 200, 200, 200);
        assertThat(warningRows()).isEqualTo(1);
        assertThat(counts()).containsExactly("0/1", "1/1");
    }

    // ---- Ngoại lệ ----

    @Test
    void refusedWarningsAreNotStored() throws Exception {
        started(UNCHANGED);
        setTime(10);
        String ha = sessionId(open(HA));
        setTime(300);
        // E1
        expectError(raiseRequest(ha, MINH, youtube(100, null)), 404, "NOT_FOUND");
        expectError(raiseRequest(UUID.randomUUID().toString(), HA, youtube(100, null)), 404, "NOT_FOUND");
        // E2: message mẫu tắt camera.
        for (String signal : List.of("S2_ABSENT", "S3_NOT_LOOKING")) {
            expectError(raiseRequest(ha, HA, idle(100, null).put("signal", signal)), 400, "SIGNAL_NOT_ENABLED");
        }
        // E3: trước khi họp bắt đầu, hoặc ở tương lai.
        expectError(raiseRequest(ha, HA, youtube(-1, null)), 409, "INVALID_STATE");
        expectError(raiseRequest(ha, HA, youtube(300, null)), 409, "INVALID_STATE");
        mvc.perform(body(post(SESSIONS + "/" + ha + "/warnings"), youtube(100, null)))
                .andExpect(status().isUnauthorized());

        act(ha, HA, "close", 300);
        expectError(raiseRequest(ha, HA, youtube(100, null)), 404, "NOT_FOUND");
        assertThat(warningRows()).isZero();
        assertThat(counts()).containsExactly("0/1", "0/0");
    }

    @Test
    void cameraMeetingAcceptsCameraSignals() throws Exception {
        started(body -> focus(body).put("cameraEnabled", true));
        String ha = sessionId(open(HA));
        setTime(300);
        raise(ha, HA, idle(0, null).put("signal", "S2_ABSENT"));
        raise(ha, HA, idle(100, null).put("signal", "S3_NOT_LOOKING"));
        assertThat(warningRows()).isEqualTo(2);
    }

    @Test
    void invalidBodiesAre400() throws Exception {
        started(UNCHANGED);
        String ha = sessionId(open(HA));
        setTime(300);
        for (Consumer<ObjectNode> change : List.<Consumer<ObjectNode>>of(
                body -> body.remove("clientEventId"),
                body -> body.remove("signal"),
                body -> body.remove("startedAt"),
                body -> body.remove("confidence"),
                body -> body.put("signal", "S5_VOICE"),
                body -> body.put("confidence", 1.001),
                body -> body.put("confidence", -0.1),
                body -> body.put("appCategory", "NEWS"),
                body -> body.put("catalogItemKey", "YouTube - Chrome"),
                body -> body.put("endedAt", time(99).toString()),
                // appCategory, catalogItemKey chỉ có với S1.
                body -> body.put("signal", "S4_IDLE_SILENT").putNull("appCategory"),
                body -> body.put("signal", "S4_IDLE_SILENT").putNull("catalogItemKey"),
                // BR-FOCUS-06: ứng dụng họp và ngoại lệ của nhóm (figma trong message mẫu).
                body -> body.put("appCategory", "MEETING").put("catalogItemKey", "zoom"),
                body -> body.put("appCategory", "WORK").put("catalogItemKey", "figma"))) {
            ObjectNode body = youtube(100, null);
            change.accept(body);
            expectError(raiseRequest(ha, HA, body), 400, "VALIDATION_ERROR");
        }
        assertThat(warningRows()).isZero();
        // Ứng dụng không nhận ra trong danh mục vẫn gửi được, không có khóa.
        mvc.perform(raiseRequest(ha, HA, youtube(100, null).putNull("catalogItemKey"))).andExpect(status().isCreated())
                .andExpect(jsonPath("$.catalogItemName").isEmpty());
    }

    @Test
    void unknownFieldsAreRefusedWithoutEchoingThem() throws Exception {
        started(UNCHANGED);
        String ha = sessionId(open(HA));
        setTime(300);
        expectError(raiseRequest(ha, HA, youtube(100, null).put("windowTitle", "Đơn xin nghỉ việc")), 400,
                "VALIDATION_ERROR").andExpect(content().string(not(containsString("nghỉ việc"))))
                .andExpect(content().string(not(containsString("windowTitle"))));
        assertThat(warningRows()).isZero();
    }

    // ---- A3: gửi muộn ----

    @Test
    void lateWarningIsAcceptedForFiveMinutesAndRecalculatesTheReport() throws Exception {
        started(UNCHANGED);
        String ha = sessionId(open(HA));
        ended();
        int before = liveStatus().size();
        mvc.perform(get(MY_DETAIL).with(user(HA))).andExpect(jsonPath("$.report.focusRatio").value(1.0));

        setTime(ENDED + 300);
        ObjectNode event = youtube(3000, 3354);
        String warning = raise(ha, HA, event);
        // 354 trên 3540 giây được giám sát (3720 trừ 180 giây PAUSED).
        mvc.perform(get(MY_DETAIL).with(user(HA))).andExpect(jsonPath("$.report.focusRatio").value(0.9))
                .andExpect(jsonPath("$.report.warningCounts.S1_OFF_MEETING_APP").value(1))
                .andExpect(jsonPath("$.report.distractedSeconds.S1_OFF_MEETING_APP").value(354));
        // E3: trong khoảng PAUSED, đúng lúc kết thúc. Khoảng PAUSED gồm mốc đầu, không gồm mốc cuối.
        for (int second : List.of(1320, 1499, ENDED)) {
            expectError(raiseRequest(ha, HA, youtube(second, null)), 409, "INVALID_STATE");
        }
        raise(ha, HA, idle(1500, 1501));
        // Tín hiệu còn chạy lúc họp kết thúc: đóng bằng mốc kết thúc, và vẫn báo lại được một lần.
        String running = raise(ha, HA, idle(3700, null));
        mvc.perform(endRequest(running, HA, ENDED)).andExpect(status().isOk())
                .andExpect(jsonPath("$.endedAt").value(time(ENDED).toString()));
        mvc.perform(endRequest(running, HA, 3710)).andExpect(status().isOk())
                .andExpect(jsonPath("$.durationSeconds").value(10));
        mvc.perform(raiseRequest(ha, HA, idle(3600, 3900))).andExpect(status().isCreated())
                .andExpect(jsonPath("$.endedAt").value(time(ENDED).toString()));

        setTime(ENDED + 301);
        expectError(raiseRequest(ha, HA, youtube(3000, 3100)), 404, "NOT_FOUND");
        // Gửi lặp cảnh báo đã nhận vẫn trả 200, để desktop biết mà xóa khỏi hàng đợi.
        mvc.perform(raiseRequest(ha, HA, event)).andExpect(status().isOk())
                .andExpect(jsonPath("$.warningId").value(warning));
        assertThat(warningRows()).isEqualTo(4);
        assertThat(liveStatus()).hasSize(before);
        assertThat(events(KafkaTopics.FOCUS_REPORT_READY)).hasSize(1);
    }

    @Test
    void lateWarningMustStartBeforeThePersonLeft() throws Exception {
        started(UNCHANGED);
        String ha = sessionId(open(HA));
        setTime(1000);
        act(ha, HA, "close", 1000);
        ended();
        expectError(raiseRequest(ha, HA, youtube(1000, null)), 409, "INVALID_STATE");
        mvc.perform(raiseRequest(ha, HA, youtube(900, 1200))).andExpect(status().isCreated())
                .andExpect(jsonPath("$.endedAt").value(time(1000).toString()));
    }

    @Test
    void leavingBeforeMeetingEndedArrivesDoesNotExtendTheMeeting() throws Exception {
        started(UNCHANGED);
        String ha = sessionId(open(HA));
        setTime(ENDED + 3);
        act(ha, HA, "close", ENDED + 3);
        ended();
        expectError(raiseRequest(ha, HA, youtube(ENDED + 1, null)), 409, "INVALID_STATE");
        mvc.perform(raiseRequest(ha, HA, youtube(3600, ENDED + 2))).andExpect(status().isCreated())
                .andExpect(jsonPath("$.endedAt").value(time(ENDED).toString()));
    }

    // ---- Báo lại mốc kết thúc do server đặt ----

    @Test
    void endSetByTheServerCanBeCorrectedOnceToAnEarlierTime() throws Exception {
        started(UNCHANGED);
        String ha = sessionId(open(HA));
        setTime(300);
        String warning = raise(ha, HA, youtube(100, null));
        ObjectNode second = idle(3000, null);
        setTime(3500);
        String other = raise(ha, HA, second);
        ended();
        // 3620 giây từ 100 tới 3720, trừ 180 giây PAUSED.
        mvc.perform(get(MY_DETAIL).with(user(HA)))
                .andExpect(jsonPath("$.report.distractedSeconds.S1_OFF_MEETING_APP").value(3440));

        // Mốc muộn hơn được kéo về lúc họp kết thúc, tức đúng mốc server đã đặt.
        mvc.perform(endRequest(warning, HA, ENDED + 2)).andExpect(status().isOk())
                .andExpect(jsonPath("$.endedAt").value(time(ENDED).toString()));
        // Mất mạng lúc giây 360, nối lại sau khi họp xong.
        mvc.perform(endRequest(warning, HA, 360)).andExpect(status().isOk())
                .andExpect(jsonPath("$.durationSeconds").value(260));
        expectError(endRequest(warning, HA, 350), 409, "INVALID_STATE");
        // Gửi lại cảnh báo kèm endedAt cũng sửa được.
        mvc.perform(raiseRequest(ha, HA, second.put("endedAt", time(3094).toString()))).andExpect(status().isOk())
                .andExpect(jsonPath("$.warningId").value(other)).andExpect(jsonPath("$.durationSeconds").value(94));

        // 260 + 94 = 354 trên 3540 giây.
        mvc.perform(get(MY_DETAIL).with(user(HA))).andExpect(jsonPath("$.report.focusRatio").value(0.9))
                .andExpect(jsonPath("$.report.distractedSeconds.S1_OFF_MEETING_APP").value(260));
    }

    @Test
    void endSetByTheServerIsFinalAfterFiveMinutes() throws Exception {
        started(UNCHANGED);
        String ha = sessionId(open(HA));
        setTime(300);
        ObjectNode event = youtube(100, null);
        String warning = raise(ha, HA, event);
        ended();
        setTime(ENDED + 301);
        expectError(endRequest(warning, HA, 360), 409, "INVALID_STATE");
        mvc.perform(raiseRequest(ha, HA, event.put("endedAt", time(360).toString()))).andExpect(status().isOk())
                .andExpect(jsonPath("$.endedAt").value(time(ENDED).toString()));
        mvc.perform(endRequest(warning, HA, ENDED)).andExpect(status().isOk());
    }

    @Test
    void endCanBeCorrectedAfterRejoining() throws Exception {
        started(UNCHANGED);
        String ha = sessionId(open(HA));
        setTime(300);
        String warning = raise(ha, HA, youtube(100, null));
        setTime(2600);
        // Message mẫu: Hà mất kết nối lúc giây 2520.
        left(UNCHANGED);
        setTime(2700);
        open(HA);
        // Chỉ sửa về sớm hơn: sau mốc server đã đặt thì Hà không có trong phòng.
        expectError(endRequest(warning, HA, 2650), 409, "INVALID_STATE");
        mvc.perform(endRequest(warning, HA, 360)).andExpect(status().isOk())
                .andExpect(jsonPath("$.durationSeconds").value(260));
        assertThat(counts()).containsExactly("0/1", "1/1", "0/0", "0/1");
    }

    // ---- Quyền xem hai con số ----

    @Test
    void onlyTheHostSeesTheCounts() throws Exception {
        expectError(get(LIVE_STATUS).with(user(LAN)), 404, "NOT_FOUND");
        started(UNCHANGED);
        open(HA);
        expectError(get(LIVE_STATUS).with(user(HA)), 403, "FORBIDDEN");
        expectError(get(LIVE_STATUS).with(user(UUID.randomUUID())), 404, "NOT_FOUND");
        mvc.perform(get(LIVE_STATUS)).andExpect(status().isUnauthorized());
        ended();
        mvc.perform(get(LIVE_STATUS).with(user(LAN))).andExpect(jsonPath("$.monitoredCount").value(0));
    }

    private void ended() throws Exception {
        setTime(ENDED + 5);
        event(KafkaTopics.MEETING_ENDED, UNCHANGED);
    }

    private int warningRows() {
        return count("SELECT COUNT(*) FROM focus_warnings");
    }

    /** Các message focus.live-status theo thứ tự, dạng "mất tập trung/được giám sát". */
    private List<String> counts() throws Exception {
        return liveStatus().stream().map(FocusWarningApiTest::counts).toList();
    }

    private static String counts(JsonNode event) {
        return event.get("distractedCount").asInt() + "/" + event.get("monitoredCount").asInt();
    }
}

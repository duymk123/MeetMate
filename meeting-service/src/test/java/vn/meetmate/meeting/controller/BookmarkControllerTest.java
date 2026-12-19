package vn.meetmate.meeting.controller;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import vn.meetmate.meeting.common.Actor;
import vn.meetmate.meeting.common.BusinessRole;
import vn.meetmate.meeting.common.ErrorCode;
import vn.meetmate.meeting.config.SecurityConfig;
import vn.meetmate.meeting.config.SecurityProperties;
import vn.meetmate.meeting.dto.response.BookmarkResponse;
import vn.meetmate.meeting.dto.response.PersonRef;
import vn.meetmate.meeting.exception.BusinessException;
import vn.meetmate.meeting.service.BookmarkService;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** DUY-13: hình JSON và mã lỗi của API bookmark (meeting-service-openapi.yaml, tag Bookmarks). */
@WebMvcTest(BookmarkController.class)
@Import({SecurityConfig.class, BookmarkControllerTest.Config.class})
class BookmarkControllerTest {
    private static final UUID MINH = UUID.fromString("22222222-2222-4222-8222-222222222222");
    private static final UUID MEETING = UUID.fromString("bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb");
    private static final UUID BOOKMARK = UUID.fromString("dddddddd-dddd-4ddd-8ddd-dddddddddddd");
    private static final Actor ACTOR = new Actor(MINH, BusinessRole.USER, "minh@meetmate.local");
    private static final BookmarkResponse CREATED = new BookmarkResponse(BOOKMARK, MEETING,
            new PersonRef(MINH, "Minh", null), 750_250, "Chốt ngày demo", Instant.parse("2026-12-15T02:12:30.250Z"));

    @TestConfiguration
    @EnableConfigurationProperties(SecurityProperties.class)
    static class Config {
    }

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private BookmarkService bookmarkService;

    @Test
    void createReturns201WithBookmark() throws Exception {
        when(bookmarkService.create(ACTOR, MEETING, "Chốt ngày demo")).thenReturn(CREATED);

        mvc.perform(post("/api/v1/meetings/{id}/bookmarks", MEETING).with(user())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"note\":\"Chốt ngày demo\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.bookmarkId").value(BOOKMARK.toString()))
                .andExpect(jsonPath("$.meetingId").value(MEETING.toString()))
                .andExpect(jsonPath("$.createdBy.userId").value(MINH.toString()))
                .andExpect(jsonPath("$.createdBy.displayName").value("Minh"))
                .andExpect(jsonPath("$.offsetMs").value(750250))
                .andExpect(jsonPath("$.note").value("Chốt ngày demo"))
                .andExpect(jsonPath("$.createdAt").value("2026-12-15T02:12:30.250Z"));
    }

    @Test
    void bodyIsOptional() throws Exception {
        when(bookmarkService.create(ACTOR, MEETING, null)).thenReturn(CREATED);

        mvc.perform(post("/api/v1/meetings/{id}/bookmarks", MEETING).with(user()))
                .andExpect(status().isCreated());
        verify(bookmarkService).create(org.mockito.ArgumentMatchers.eq(ACTOR),
                org.mockito.ArgumentMatchers.eq(MEETING), isNull());
    }

    @Test
    void noteOver200CharsIs400() throws Exception {
        mvc.perform(post("/api/v1/meetings/{id}/bookmarks", MEETING).with(user())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"note\":\"" + "a".repeat(201) + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.fieldErrors[0].field").value("note"));
        verifyNoInteractions(bookmarkService);
    }

    @Test
    void limitReachedIs409() throws Exception {
        when(bookmarkService.create(ACTOR, MEETING, null)).thenThrow(
                new BusinessException(ErrorCode.BOOKMARK_LIMIT_REACHED, "A meeting has at most 100 bookmarks"));

        mvc.perform(post("/api/v1/meetings/{id}/bookmarks", MEETING).with(user()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("BOOKMARK_LIMIT_REACHED"));
    }

    @Test
    void listReturnsArray() throws Exception {
        when(bookmarkService.list(ACTOR, MEETING)).thenReturn(List.of(CREATED));

        mvc.perform(get("/api/v1/meetings/{id}/bookmarks", MEETING).with(user()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].bookmarkId").value(BOOKMARK.toString()))
                .andExpect(jsonPath("$[0].offsetMs").value(750250));
    }

    @Test
    void deleteReturns204AndOthersBookmarkIs404() throws Exception {
        mvc.perform(delete("/api/v1/meetings/{id}/bookmarks/{bookmarkId}", MEETING, BOOKMARK).with(user()))
                .andExpect(status().isNoContent());
        verify(bookmarkService).delete(ACTOR, MEETING, BOOKMARK);

        UUID other = UUID.fromString("dddddddd-dddd-4ddd-8ddd-ddddddddddd2");
        doThrow(new BusinessException(ErrorCode.NOT_FOUND, "Bookmark not found"))
                .when(bookmarkService).delete(ACTOR, MEETING, other);
        mvc.perform(delete("/api/v1/meetings/{id}/bookmarks/{bookmarkId}", MEETING, other).with(user()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }

    @Test
    void anonymousGets401() throws Exception {
        mvc.perform(get("/api/v1/meetings/{id}/bookmarks", MEETING))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(bookmarkService);
    }

    private static RequestPostProcessor user() {
        return authentication(UsernamePasswordAuthenticationToken.authenticated(ACTOR, null,
                List.of(new SimpleGrantedAuthority("ROLE_USER"))));
    }
}

package vn.meetmate.focus.service;

import org.springframework.data.domain.Page;
import vn.meetmate.focus.common.Actor;
import vn.meetmate.focus.dto.response.MyFocusMeeting;
import vn.meetmate.focus.dto.response.ParticipantFocusDetail;

import java.util.UUID;

/** Dữ liệu giám sát của người đang đăng nhập (UC-FOCUS-06). Không bao giờ trả dữ liệu của người khác. */
public interface MyFocusService {

    /** Cuộc họp từng được giám sát còn dữ liệu, mới nhất trước. */
    Page<MyFocusMeeting> meetings(Actor actor, int page, int size);

    /** Dùng cả trong lúc họp (report là null) và sau họp. */
    ParticipantFocusDetail detail(Actor actor, UUID meetingId);
}

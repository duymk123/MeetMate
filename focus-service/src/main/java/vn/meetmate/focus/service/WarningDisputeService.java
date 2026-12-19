package vn.meetmate.focus.service;

import vn.meetmate.focus.common.Actor;
import vn.meetmate.focus.dto.request.DisputeWarningRequest;
import vn.meetmate.focus.dto.request.ResolveDisputeRequest;
import vn.meetmate.focus.dto.response.WarningResponse;

import java.util.UUID;

/** Vòng đời cảnh báo sau khi được tạo: xác nhận, giải trình, xử lý (mục 9.5 SYSTEM-OVERVIEW). */
public interface WarningDisputeService {

    /** UC-FOCUS-06 A1: chủ cảnh báo xác nhận, RAISED sang ACKNOWLEDGED. */
    WarningResponse acknowledge(Actor actor, UUID warningId);

    /** UC-FOCUS-07: chủ cảnh báo giải trình trong hạn, mỗi cảnh báo một lần. Phát focus.warning-disputed. */
    WarningResponse dispute(Actor actor, UUID warningId, DisputeWarningRequest request);

    /** UC-FOCUS-08: chủ trì giữ hoặc bỏ cảnh báo. Bỏ thì tính lại báo cáo. Phát focus.dispute-resolved. */
    WarningResponse resolve(Actor actor, UUID warningId, ResolveDisputeRequest request);
}

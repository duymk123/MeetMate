package vn.meetmate.focus.common;

/** Quyết định của chủ trì (UC-FOCUS-08). API và DB dùng UPHOLD, DISMISS; sự kiện Kafka dùng tên trạng thái cảnh báo. */
public enum DisputeDecision {
    UPHOLD(WarningStatus.UPHELD),
    DISMISS(WarningStatus.DISMISSED);

    private final WarningStatus warningStatus;

    DisputeDecision(WarningStatus warningStatus) {
        this.warningStatus = warningStatus;
    }

    public WarningStatus warningStatus() {
        return warningStatus;
    }
}

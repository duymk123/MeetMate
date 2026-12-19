package vn.meetmate.focus.common;

/**
 * Trạng thái cảnh báo (mục 9.5 SYSTEM-OVERVIEW): RAISED sang ACKNOWLEDGED hoặc DISPUTED, ACKNOWLEDGED sang DISPUTED,
 * DISPUTED sang UPHELD hoặc DISMISSED. DISMISSED không tính vào báo cáo.
 */
public enum WarningStatus {
    RAISED,
    ACKNOWLEDGED,
    DISPUTED,
    UPHELD,
    DISMISSED
}

package vn.meetmate.team.common;

/** Vai trò trong nhóm (BR-TEAM-04, BR-TEAM-07), lưu ở team_members.role, không nằm trong JWT. */
public enum TeamRole {
    /** Trưởng nhóm, đúng một người mỗi nhóm (BR-TEAM-01). Chỉ đổi qua chuyển quyền. */
    OWNER,
    /** Phó nhóm. */
    DEPUTY,
    /** Thư ký: quản lý công việc của nhóm ở task-service, không quản lý nhóm. */
    SECRETARY,
    MEMBER;

    /** Mời người, xóa thành viên, đổi cài đặt nhóm. */
    public boolean managesTeam() {
        return this == OWNER || this == DEPUTY;
    }
}

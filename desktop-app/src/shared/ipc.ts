// Hợp đồng IPC dùng chung cho main, preload, renderer (mục "IPC" của desktop.md).
// Mọi kênh có dạng <miền>:<việc>. Tham số kiểm bằng Zod ở main trước khi xử lý (DA-2).
// NEN-DESK-02 thêm nhóm `auth` (auth:login, auth:access-token, auth:logout và hai sự kiện).
// Muốn thêm kênh khác bảng IPC trong desktop.md thì sửa desktop.md trước, trong cùng PR.

/** Các hàm preload công bố ở `window.meetmate`. Renderer không có cách nào khác để nói chuyện với main. */
export type MeetmateApi = Record<string, never>

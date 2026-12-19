package vn.meetmate.notification.service;

import vn.meetmate.notification.messaging.event.UserRegistered;

/** Danh bạ người dùng của notification-service (NEN-NOTI-01). */
public interface UserEventsService {

    /**
     * Lưu email, tên hiển thị vào user_directory, rồi tạo thông báo TEAM_INVITED cho lời mời nhóm đã gửi tới email
     * này trước khi có tài khoản. Dedup bằng processed_events trong cùng transaction.
     */
    void registered(UserRegistered event);
}

package vn.meetmate.auth.dto.response;

import vn.meetmate.auth.common.StatsPeriod;

/**
 * UserStats (OpenAPI auth-service, UC-ADM-05). totalUsers: mọi hồ sơ; newUsers: hồ sơ tạo trong kỳ; disabledUsers: số
 * tài khoản đang bị khóa lúc gọi. Chỉ số đếm (BR-ADM-01).
 */
public record UserStats(StatsPeriod period, long totalUsers, long newUsers, long disabledUsers) {
}

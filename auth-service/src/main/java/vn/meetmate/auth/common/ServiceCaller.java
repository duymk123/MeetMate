package vn.meetmate.auth.common;

/** Service nội bộ gọi bằng token client_credentials; clientId là claim azp. Chỉ dùng cho /internal/**. */
public record ServiceCaller(String clientId) {
}

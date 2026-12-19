package vn.meetmate.notification.realtime;

/**
 * Từ chối một frame của client. code (UNAUTHORIZED, FORBIDDEN) thành header message của frame ERROR, theo
 * notification-service-openapi.yaml; server đóng kết nối sau frame ERROR.
 */
public class RealtimeAccessException extends RuntimeException {
    public static final String UNAUTHORIZED = "UNAUTHORIZED";
    public static final String FORBIDDEN = "FORBIDDEN";

    private final String code;

    public RealtimeAccessException(String code) {
        super(code);
        this.code = code;
    }

    public String code() {
        return code;
    }
}

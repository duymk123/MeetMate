package vn.meetmate.meeting.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.regex.Pattern;

/**
 * Cấu hình LiveKit Cloud cho cuộc gọi video (meetmate.call trong application.yml, C18). Để trống thì cuộc họp vẫn chạy,
 * chỉ xin vé gọi trả CALL_SERVICE_UNAVAILABLE.
 *
 * @param url             địa chỉ project, dạng wss://tên-project.livekit.cloud. Desktop chỉ mở mạng tới livekit.cloud
 * @param apiKey          khóa ký vé
 * @param apiSecret       bí mật ký vé (HS256, ít nhất 32 ký tự), chỉ ở server
 * @param tokenTtlSeconds vé dùng được trong bao lâu để bắt đầu nối; đã nối rồi thì hết hạn không làm rớt cuộc gọi
 */
@ConfigurationProperties(prefix = "meetmate.call")
public record CallProperties(String url, String apiKey, String apiSecret, Integer tokenTtlSeconds) {
    private static final Pattern CLOUD_URL = Pattern.compile("wss://[a-z0-9-]+(\\.[a-z0-9-]+)*\\.livekit\\.cloud");
    /** HS256 cần ít nhất 32 byte. Chỉ nhận ký tự ASCII, để dán nhầm chuỗi dấu chấm che "••••" thì biết ngay. */
    private static final Pattern SECRET = Pattern.compile("[\\x21-\\x7E]{32,}");

    public CallProperties {
        url = url == null ? "" : url.strip().replaceAll("/+$", "");
        apiKey = apiKey == null ? "" : apiKey.strip();
        apiSecret = apiSecret == null ? "" : apiSecret.strip();
        tokenTtlSeconds = tokenTtlSeconds == null ? 600 : tokenTtlSeconds;
    }

    /** Đủ và đúng cả ba giá trị. */
    public boolean configured() {
        return CLOUD_URL.matcher(url).matches() && !apiKey.isEmpty()
                && SECRET.matcher(apiSecret).matches();
    }

    /** Có điền gì đó nhưng chưa dùng được: thiếu một giá trị, sai địa chỉ hoặc bí mật sai dạng. */
    public boolean incomplete() {
        return !configured() && !(url.isEmpty() && apiKey.isEmpty() && apiSecret.isEmpty());
    }

    /** Địa chỉ REST của cùng project. */
    public String httpUrl() {
        return url.replaceFirst("^wss://", "https://");
    }

    /** Không in khóa khi record bị ghi log (P13). */
    @Override
    public String toString() {
        return "CallProperties[configured=" + configured() + "]";
    }
}

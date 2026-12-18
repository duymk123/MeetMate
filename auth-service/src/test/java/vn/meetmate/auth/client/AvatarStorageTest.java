package vn.meetmate.auth.client;

import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

class AvatarStorageTest {

    @Test
    void urlIsSignedForThePublicEndpointWithoutCallingMinio() {
        // Cổng 1 không có gì lắng nghe: ký URL mà gọi mạng thì sẽ lỗi và trả null.
        var storage = new AvatarStorage("http://127.0.0.1:1", "http://minio.public.test:9000", "meetmate", "secret",
                "meetmate-avatars", Duration.ofHours(24));

        String url = storage.url("users/11111111-1111-4111-8111-111111111111/a.png");

        assertThat(url).startsWith("http://minio.public.test:9000/meetmate-avatars/users/11111111-1111-4111-8111-111111111111/a.png?")
                .contains("X-Amz-Signature=").contains("X-Amz-Expires=86400");
    }
}

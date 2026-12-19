package vn.meetmate.auth.client;

import io.minio.GetPresignedObjectUrlArgs;
import io.minio.MinioClient;
import io.minio.PutObjectArgs;
import io.minio.RemoveObjectArgs;
import io.minio.http.Method;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import vn.meetmate.auth.common.ErrorCode;
import vn.meetmate.auth.exception.BusinessException;

import java.io.ByteArrayInputStream;
import java.time.Duration;
import java.util.concurrent.TimeUnit;

/**
 * Ảnh đại diện trên bucket meetmate-avatars (UC-AUTH-05). Bucket để private (infrastructure/minio/init-buckets.sh),
 * API trả URL ký tạm. Ghi, xóa qua endpoint trong mạng Docker; URL ký bằng endpoint desktop mở được
 * (meetmate.minio.public-endpoint), vì chữ ký gắn với host. Ký URL không gọi mạng vì đã đặt sẵn region.
 */
@Component
public class AvatarStorage {
    private static final Logger log = LoggerFactory.getLogger(AvatarStorage.class);
    /** Region mặc định của MinIO. */
    private static final String REGION = "us-east-1";

    private final MinioClient minio;
    private final MinioClient signer;
    private final String bucket;
    private final Duration urlTtl;

    public AvatarStorage(@Value("${meetmate.minio.endpoint}") String endpoint,
                         @Value("${meetmate.minio.public-endpoint}") String publicEndpoint,
                         @Value("${meetmate.minio.access-key}") String accessKey,
                         @Value("${meetmate.minio.secret-key}") String secretKey,
                         @Value("${meetmate.minio.avatar-bucket}") String bucket,
                         @Value("${meetmate.minio.avatar-url-ttl}") Duration urlTtl) {
        this.minio = MinioClient.builder().endpoint(endpoint).credentials(accessKey, secretKey).region(REGION).build();
        this.minio.setTimeout(TimeUnit.SECONDS.toMillis(2), TimeUnit.SECONDS.toMillis(10), TimeUnit.SECONDS.toMillis(10));
        this.signer = MinioClient.builder().endpoint(publicEndpoint).credentials(accessKey, secretKey).region(REGION)
                .build();
        this.bucket = bucket;
        this.urlTtl = urlTtl;
    }

    /** MinIO không phản hồi hoặc từ chối thì SERVICE_UNAVAILABLE. */
    public void put(String key, byte[] content, String contentType) {
        try {
            minio.putObject(PutObjectArgs.builder().bucket(bucket).object(key)
                    .stream(new ByteArrayInputStream(content), content.length, -1).contentType(contentType).build());
        } catch (Exception error) {
            log.warn("Avatar upload failed: {}", error.getClass().getSimpleName());
            throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE, "Avatar storage unavailable");
        }
    }

    /** Ảnh cũ sau khi đã đổi, hoặc ảnh vừa tải lên khi ghi DB lỗi. Xóa không được thì chỉ ghi log. */
    public void deleteQuietly(String key) {
        try {
            minio.removeObject(RemoveObjectArgs.builder().bucket(bucket).object(key).build());
        } catch (Exception error) {
            log.warn("Avatar {} could not be deleted: {}", key, error.getClass().getSimpleName());
        }
    }

    /** URL ký tạm để desktop tải ảnh; null khi không ký được, để hồ sơ vẫn trả về. */
    public String url(String key) {
        try {
            return signer.getPresignedObjectUrl(GetPresignedObjectUrlArgs.builder().method(Method.GET).bucket(bucket)
                    .object(key).expiry((int) urlTtl.toSeconds()).build());
        } catch (Exception error) {
            log.warn("Avatar URL could not be signed: {}", error.getClass().getSimpleName());
            return null;
        }
    }
}

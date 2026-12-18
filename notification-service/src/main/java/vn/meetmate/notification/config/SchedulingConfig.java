package vn.meetmate.notification.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/** Bật @Scheduled cho bộ gửi email (EmailDispatcher). */
@Configuration
@EnableScheduling
public class SchedulingConfig {
}

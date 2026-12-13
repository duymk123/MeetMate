package vn.meetmate.notification.messaging;

import vn.meetmate.notification.messaging.event.BusinessEvent;
import vn.meetmate.notification.repository.ProcessedEventRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;

/**
 * Claim dedup bằng INSERT trong cùng transaction với thay đổi nghiệp vụ (docs/kafka/events.md, mục "Consumer").
 * Handler gọi claim trước; false thì bỏ qua message vì đã xử lý.
 */
@Component
public class ProcessedEventClaimer {
    private final ProcessedEventRepository repository;
    private final Clock clock;

    public ProcessedEventClaimer(ProcessedEventRepository repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public boolean claim(BusinessEvent event) {
        return repository.claim(event.messageId().toString(), event.eventType(), clock.instant()) == 1;
    }
}

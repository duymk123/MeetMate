package vn.meetmate.notification.messaging;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import vn.meetmate.notification.messaging.event.BusinessEvent;
import vn.meetmate.notification.messaging.event.TaskAssigned;
import vn.meetmate.notification.messaging.event.TaskDue;
import vn.meetmate.notification.messaging.event.TaskStatusChanged;
import vn.meetmate.notification.messaging.event.TasksSuggested;
import vn.meetmate.notification.messaging.event.TasksUnassigned;
import vn.meetmate.notification.service.TaskNotificationService;

/**
 * Nghe sự kiện công việc (MINH-23, MINH-32). Payload sai hợp đồng ném InvalidEventException, KafkaConfig đưa thẳng vào
 * notification.dlq; lỗi khác retry 1, 2, 4 giây rồi vào DLQ. Log chỉ ghi messageId và key (P13).
 */
@Component
public class TaskEventsListener {
    private static final Logger log = LoggerFactory.getLogger(TaskEventsListener.class);

    private final EventDecoder decoder;
    private final TaskNotificationService tasks;

    public TaskEventsListener(EventDecoder decoder, TaskNotificationService tasks) {
        this.decoder = decoder;
        this.tasks = tasks;
    }

    @KafkaListener(id = "task-events",
            topics = {KafkaTopics.TASKS_SUGGESTED, KafkaTopics.TASKS_UNASSIGNED, KafkaTopics.TASK_ASSIGNED,
                    KafkaTopics.TASK_STATUS_CHANGED, KafkaTopics.TASK_DUE_SOON, KafkaTopics.TASK_OVERDUE},
            autoStartup = "${meetmate.kafka.listener-auto-startup:true}")
    public void onMessage(ConsumerRecord<String, String> record) {
        BusinessEvent event = switch (record.topic()) {
            case KafkaTopics.TASKS_SUGGESTED -> {
                var suggested = decode(record, TasksSuggested.class);
                tasks.suggested(suggested);
                yield suggested;
            }
            case KafkaTopics.TASKS_UNASSIGNED -> {
                var unassigned = decode(record, TasksUnassigned.class);
                tasks.unassigned(unassigned);
                yield unassigned;
            }
            case KafkaTopics.TASK_ASSIGNED -> {
                var assigned = decode(record, TaskAssigned.class);
                tasks.assigned(assigned);
                yield assigned;
            }
            case KafkaTopics.TASK_STATUS_CHANGED -> {
                var changed = decode(record, TaskStatusChanged.class);
                tasks.statusChanged(changed);
                yield changed;
            }
            case KafkaTopics.TASK_DUE_SOON -> {
                var due = decode(record, TaskDue.class);
                tasks.dueSoon(due);
                yield due;
            }
            case KafkaTopics.TASK_OVERDUE -> {
                var overdue = decode(record, TaskDue.class);
                tasks.overdue(overdue);
                yield overdue;
            }
            default -> throw new InvalidEventException("Unexpected topic");
        };
        log.debug("Đã xử lý {} {} key {}", event.messageId(), event.eventType(), record.key());
    }

    private <T extends BusinessEvent> T decode(ConsumerRecord<String, String> record, Class<T> type) {
        return decoder.decode(record.value(), type, record.topic(), record.key());
    }
}

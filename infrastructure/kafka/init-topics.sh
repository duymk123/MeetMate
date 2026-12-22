#!/usr/bin/env bash
# Tạo topic của MeetMate rồi thoát. Broker tắt auto.create.topics.enable nên thiếu bước này
# thì consumer dừng với lỗi "Topic(s) [...] is/are not present". Chạy lại an toàn (--if-not-exists).
# Danh sách, số partition và retention theo docs/kafka/events.md, mục "Tạo topic".
set -euo pipefail

BOOTSTRAP="${KAFKA_BOOTSTRAP:-kafka:9092}"
KT=/opt/kafka/bin/kafka-topics.sh

DAY_MS=86400000
DEFAULT_RETENTION=$((7 * DAY_MS))

create() {
  local topic="$1" partitions="$2" retention="$3"
  "$KT" --bootstrap-server "$BOOTSTRAP" --create --if-not-exists \
    --topic "$topic" --partitions "$partitions" --replication-factor 1 \
    --config retention.ms="$retention"
}

topics=(
  user.registered
  team.member-invited team.member-joined team.member-removed
  meeting.scheduled meeting.updated meeting.cancelled
  meeting.started meeting.paused meeting.resumed meeting.ended
  participant.joined participant.left participant.media-changed minutes.published
  processing.progressed summary.generated actionitems.extracted processing.failed
  tasks.suggested tasks.unassigned task.assigned task.status-changed task.due-soon task.overdue
  focus.report-ready focus.warning-disputed focus.dispute-resolved
)

for topic in "${topics[@]}"; do
  create "$topic" 3 "$DEFAULT_RETENTION"
done

# Lưu lượng cao nhất, desktop vào muộn lấy phiên âm qua REST nên chỉ giữ 1 ngày.
create transcript.segment-finalized 6 "$DAY_MS"
# Chỉ có giá trị khi cuộc họp đang diễn ra.
create focus.live-status 3 3600000

# Mỗi service consumer một DLQ, giữ 14 ngày để xem và phát lại.
for dlq in meeting.dlq task.dlq focus.dlq ai.dlq notification.dlq; do
  create "$dlq" 3 $((14 * DAY_MS))
done

echo "Kafka topics ready:"
"$KT" --bootstrap-server "$BOOTSTRAP" --list

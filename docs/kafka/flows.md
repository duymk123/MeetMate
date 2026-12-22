# Luồng sự kiện Kafka

Sơ đồ producer, topic, consumer theo từng giai đoạn. Payload ở [events.md](events.md).

## Nhóm và tài khoản

```mermaid
flowchart LR
    AUTH[auth-service] -->|user.registered| NOTI[notification-service]
    TEAM[team-service] -->|team.member-invited| NOTI
    TEAM -->|team.member-joined| NOTI
    TEAM -->|team.member-removed| MEET[meeting-service]
    TEAM -->|team.member-removed| TASK[task-service]
    TEAM -->|team.member-removed| NOTI
    TASK -->|tasks.unassigned| NOTI
    TASK -->|task.assigned reason MEMBER_REMOVED| NOTI
    MEET -->|meeting.updated, participant.left reason REMOVED| NOTI
```

## Trước và trong cuộc họp

```mermaid
flowchart LR
    MEET[meeting-service] -->|meeting.scheduled, meeting.updated, meeting.cancelled| NOTI[notification-service]
    MEET -->|meeting.started| AI[ai-service]
    MEET -->|meeting.started| FOCUS[focus-service]
    MEET -->|meeting.started| NOTI
    MEET -->|meeting.paused, meeting.resumed| AI
    MEET -->|meeting.paused, meeting.resumed| NOTI
    MEET -->|participant.joined, participant.media-changed| NOTI
    MEET -->|participant.left| AI
    MEET -->|participant.left| FOCUS
    MEET -->|participant.left| NOTI
    AI -->|transcript.segment-finalized| NOTI
    FOCUS -->|focus.live-status| NOTI
    NOTI -->|STOMP /topic/meetings/id/*| DESK[Desktop]
```

## Sau cuộc họp

```mermaid
sequenceDiagram
    participant M as meeting-service
    participant A as ai-service
    participant T as task-service
    participant F as focus-service
    participant N as notification-service

    M->>A: meeting.ended
    M->>F: meeting.ended
    M->>N: meeting.ended
    A->>M: processing.progressed (TRANSCRIBING, SUMMARIZING)
    A->>N: processing.progressed
    A->>M: summary.generated
    A->>N: summary.generated
    Note over M: Tạo biên bản DRAFT phiên bản 1
    A->>T: actionitems.extracted
    A->>M: processing.progressed (COMPLETED)
    T->>N: tasks.suggested
    F->>N: focus.report-ready
    Note over A,N: Lỗi ở bước nào thì A phát processing.failed cho M và N
```

## Công việc và giải trình

```mermaid
flowchart LR
    TASK[task-service] -->|task.assigned| NOTI[notification-service]
    TASK -->|task.status-changed| NOTI
    TSCH[Scheduler task-service mỗi 15 phút] -->|task.due-soon, task.overdue| NOTI
    MEET[meeting-service] -->|minutes.published| NOTI
    FOCUS[focus-service] -->|focus.warning-disputed| NOTI
    FOCUS -->|focus.dispute-resolved| NOTI
```

## Tạo lại tóm tắt

meeting-service gọi ai-service bằng REST `POST /internal/meetings/{meetingId}/reprocess`, không qua Kafka, vì chủ trì cần biết ngay yêu cầu có được nhận không. Sau đó luồng giống phần "Sau cuộc họp", với `generation` tăng lên. Khi có trích xuất lại, `actionitems.extracted` mang `replaceSuggested = true`.

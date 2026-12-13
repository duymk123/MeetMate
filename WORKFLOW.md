# Quy trình làm việc

Tài liệu này ghi cách cả nhóm sửa code, kiểm tra và đưa thay đổi vào `main`. Đây là chính sách nhánh mà mục 23.4 COMMON-ARCHITECTURE giao cho nhóm chốt.

| Phiên bản | Ngày | Trạng thái |
|---|---|---|
| 1.0 | 2026-12-13 | Chốt: mỗi người một nhánh `dev/<tên>`, trưởng nhóm review mọi PR |

Việc của từng người, tiến độ, link PR và kết quả review nằm ở file chia việc `MeetMate-chia-viec.xlsx` do trưởng nhóm giữ. Trang "Quy trình Git" của file đó tóm tắt tài liệu này.

Việc nền (API nội bộ, consumer dùng chung, khung desktop, CI, hạ tầng) không có dòng trên file chia việc. Mỗi service, `desktop-app` và `infrastructure` có file `TIEN-DO.md` ghi việc nền, use case và phần code đã làm (mục "Cập nhật file tiến độ").

## Nhánh

| Nhánh | Của ai | Ghi chú |
|---|---|---|
| `main` | Cả nhóm | Luôn build được. Chỉ nhận thay đổi qua pull request |
| `dev/minh` | Minh | Hạ tầng, auth-service, team-service, notification-service |
| `dev/duy` | Duy | api-gateway, meeting-service, task-service |
| `dev/nam` | Nam | ai-service |
| `dev/truong` | Trường | focus-service, desktop-app |

Quy tắc:

- Mỗi người chỉ push lên nhánh của mình. Cần sửa code ở phần của người khác thì báo người đó, hoặc làm trên nhánh mình và nêu rõ trong PR.
- Nhánh `dev/<tên>` dùng suốt dự án. Không xóa nhánh sau khi merge.
- Không force-push lên `main` hay lên nhánh đã có PR.

## Trước khi sửa

1. Chạy `git status`, kiểm tra đang ở đúng nhánh `dev/<tên>` của mình.
2. Đọc tài liệu liên quan tới việc sắp làm: use case trong docs/use-cases, hợp đồng ở docs/api, docs/kafka, docs/database, quyết định trong docs/project-clarifications.md. Với code Java, đọc thêm docs/architecture/service-skeleton.md.
3. Việc cần quyết định mới thì hỏi trưởng nhóm trước, ghi vào decision log với mã `Cxx`.

Thứ tự làm một thay đổi theo mục 23.2 COMMON-ARCHITECTURE: migration, entity, repository, DTO và mapper, service, controller hoặc messaging, route Gateway, màn hình desktop, tài liệu hợp đồng, kiểm chứng.

## Vòng làm một việc

Một việc là một dòng ở trang của mình trong file chia việc. Ví dụ dưới dùng nhánh `dev/minh` và việc `MINH-03`.

| Bước | Ai | Việc | Lệnh | Trên file chia việc |
|---|---|---|---|---|
| 1 | Người làm | Tạo nhánh, chỉ làm một lần | `git checkout main`<br>`git pull origin main`<br>`git checkout -b dev/minh`<br>`git push -u origin dev/minh` | |
| 2 | Người làm | Lấy `main` mới nhất trước khi làm việc mới | `git checkout dev/minh`<br>`git fetch origin`<br>`git merge origin/main` | Tiến độ: Đang làm, điền Bắt đầu |
| 3 | Người làm | Code, commit nhỏ | `git commit -m "feat(auth): MINH-03 UC-AUTH-01 gửi OTP đăng ký"` | |
| 4 | Người làm | Chạy build và test của phần mình (mục "Kiểm tra trước khi mở PR") | `.\mvnw.cmd -pl auth-service verify` | |
| 5 | Người làm | Push, mở PR từ `dev/minh` vào `main` | `git push` | Dán link PR, Tiến độ: Chờ review |
| 6 | Người làm | Trong lúc chờ review, làm việc tiếp theo nhưng chưa commit | | Việc tiếp theo: Đang làm |
| 7 | Trưởng nhóm | Review, chọn Approve hoặc Request changes | | Kết quả review, Comment |
| 8 | Người làm | Bị yêu cầu sửa: cất việc dở, sửa, push. PR tự cập nhật | `git stash`<br>`git commit -am "fix(auth): MINH-03 sửa theo review"`<br>`git push`<br>`git stash pop` | Cần sửa, xong thì Chờ review |
| 9 | Trưởng nhóm | Merge bằng Create a merge commit | Nút Merge pull request | Đã merge, điền Ngày merge |
| 10 | Người làm | Đồng bộ nhánh với `main` rồi mới commit việc tiếp theo | `git fetch origin`<br>`git merge origin/main`<br>`git push` | |

Bước 6 và 8 cần làm đúng vì mỗi nhánh chỉ có một PR mở. Commit nào push lên `dev/<tên>` trong lúc PR đang mở cũng sẽ vào PR đó.

## Commit

Theo mục 23.4 COMMON-ARCHITECTURE, thêm mã việc và mã use case:

```text
<loại>(<phạm vi>): <mã việc> <mã use case nếu có> <nội dung>
```

| Phần | Giá trị |
|---|---|
| Loại | `feat`, `fix`, `docs`, `test`, `refactor`, `chore` |
| Phạm vi | Tên service bỏ hậu tố `-service` (`auth`, `team`, `meeting`, `task`, `focus`, `notification`, `ai`), hoặc `gateway`, `desktop`, `infra`, `docs` |
| Mã việc | Cột Mã việc ở file chia việc, ví dụ `MINH-03`. Việc nền dùng mã trong TIEN-DO.md, ví dụ `NEN-MEET-01` |

Ví dụ: `feat(meeting): DUY-03 UC-MEET-01 tạo cuộc họp có Idempotency-Key`, `feat(meeting): NEN-MEET-01 nghe team.member-removed`.

Mỗi commit gói một thay đổi kiểm tra được. Migration và hợp đồng đi cùng commit với code dùng chúng.

## Pull request

- Mỗi nhánh chỉ có một PR đang mở.
- Một PR nên gói một việc. Gói vài việc liên quan thì ghi đủ mã việc ở tiêu đề, dán cùng link PR vào từng dòng trong file chia việc.
- Tiêu đề: `[MINH-03] UC-AUTH-01 Gửi OTP đăng ký`.

Mô tả PR có bốn phần (mục 23.4 COMMON-ARCHITECTURE):

```markdown
## Vấn đề
Việc MINH-03, UC-AUTH-01: ...

## Kết quả
- ...

## Cách kiểm tra
- Lệnh đã chạy, luồng đã thử qua Gateway, ảnh màn hình desktop nếu có

## Phụ thuộc còn mở
- Không có / Cần Duy thêm route ...
```

## Kiểm tra trước khi mở PR

| Phần | Lệnh |
|---|---|
| Service Java | `.\mvnw.cmd -pl <tên>-service verify` |
| Cả repo Java, khi sửa POM gốc hoặc code dùng chung | `.\mvnw.cmd clean verify` |
| ai-service | `pytest` trong thư mục ai-service |
| desktop-app | `npm --prefix desktop-app run lint` và `npm --prefix desktop-app run build` |
| Luồng nghiệp vụ | Chạy qua Gateway theo docs/local-development.md; xem MySQL, Kafka UI, Mailpit |

Build qua chưa đủ để coi là xong. Người làm phải chạy thử luồng của use case: luồng chính, một luồng lỗi, quyền sai. Chưa có service thật thì dùng mock sinh từ OpenAPI và message mẫu ở docs/kafka/samples/.

## Review

Trưởng nhóm review mọi PR. PR của chính trưởng nhóm do người được chọn ở ô "Review PR của trưởng nhóm" (trang Tổng quan của file chia việc) review. Không ai tự approve PR của mình.

Người review kiểm:

| Mục | Câu hỏi |
|---|---|
| Đúng việc | Code làm đúng phần việc và use case ghi ở tiêu đề? |
| Hợp đồng | Endpoint, message Kafka, bảng khớp với docs/api, docs/kafka, docs/database? Có sửa hợp đồng thì docs đã sửa trong cùng PR chưa? |
| Quyền | Endpoint kiểm đúng role, đúng chủ sở hữu? `/internal/**` có đúng bên được gọi? |
| Dữ liệu nhạy cảm | Không có mật khẩu, OTP, token, nội dung phiên âm trong log; không commit `.env` |
| Kiểm tra | Mô tả PR có cách kiểm tra? Build và test qua? |

| Kết quả | Khi nào | Bước tiếp |
|---|---|---|
| Approve | Đạt | Trưởng nhóm merge |
| Yêu cầu sửa | Có lỗi sửa được trong PR này | Người làm sửa trên cùng nhánh |
| Reject | Sai hướng, phải làm lại | Đóng PR, trao đổi lại cách làm rồi mở PR mới |

PR đổi hợp đồng của service khác thì trưởng nhóm hỏi ý người phụ trách service đó trước khi merge.

## Merge

- Trưởng nhóm bấm merge sau khi Approve.
- Chỉ dùng Create a merge commit. Squash làm nhánh `dev/<tên>` lệch lịch sử với `main`, nên PR sau sẽ hiện lại commit cũ.
- Không xóa nhánh sau khi merge.
- Người làm đồng bộ nhánh ngay sau merge (bước 10).

## Cài đặt GitHub

Trưởng nhóm, hoặc người giữ quyền admin repo, cài một lần:

| Chỗ | Cài |
|---|---|
| Settings, General, Pull Requests | Bật Allow merge commits. Tắt Allow squash merging và Allow rebase merging. Tắt Automatically delete head branches |
| Settings, Branches, rule cho `main` | Bật Require a pull request before merging, số approve tối thiểu là 1. Bật Do not allow bypassing the above settings. Không cho force push và xóa nhánh |
| Settings, Branches, rule cho `dev/*` | Không cho force push và xóa nhánh |

## Xử lý sự cố

| Tình huống | Cách làm |
|---|---|
| PR báo xung đột với `main` | Trên nhánh mình: `git fetch origin`, `git merge origin/main`, sửa xung đột, commit, push. PR tự cập nhật |
| Lỡ commit việc dở khi PR đang mở, chưa push | `git reset --soft HEAD~1`: bỏ commit, giữ nguyên thay đổi trong thư mục làm việc |
| Lỡ push việc dở vào PR đang mở | Báo trưởng nhóm. Hoặc để việc đó vào PR và sửa tiêu đề, mô tả cho đủ; hoặc `git revert <commit>` rồi push. Không force-push |
| Cần code của người khác chưa merge | Chờ PR của người đó merge rồi `git merge origin/main`. Trong lúc chờ, dùng mock |
| Lỡ commit `.env` hoặc bí mật | Báo trưởng nhóm ngay, đổi bí mật đó. Xóa file khỏi repo không làm bí mật hết hiệu lực |

## Cập nhật file chia việc

| Khi | Ai | Cột |
|---|---|---|
| Bắt đầu việc | Người làm | Tiến độ: Đang làm; Bắt đầu |
| Mở PR | Người làm | Link PR; Tiến độ: Chờ review |
| Review xong | Người review | Kết quả review; Comment của người review |
| Đang sửa theo review | Người làm | Tiến độ: Cần sửa |
| Đã merge | Người merge | Tiến độ: Đã merge; Ngày merge |
| Dời hoặc dừng việc | Trưởng nhóm | Tiến độ: Tạm hoãn; lý do ở Ghi chú |

Cột Cảnh báo tự báo khi việc trễ hạn, sắp tới hạn, thiếu link PR, hoặc đã merge mà chưa Approve.

## Cập nhật file tiến độ

Mỗi thư mục dưới có một file `TIEN-DO.md`. File chia việc giữ link PR, review và ngày merge. TIEN-DO.md ghi phần code đã làm, việc nền và use case nào cần việc nền nào.

| Thư mục | Người phụ trách |
|---|---|
| [api-gateway](api-gateway/TIEN-DO.md), [meeting-service](meeting-service/TIEN-DO.md), [task-service](task-service/TIEN-DO.md) | Duy |
| [infrastructure](infrastructure/TIEN-DO.md), [auth-service](auth-service/TIEN-DO.md), [team-service](team-service/TIEN-DO.md), [notification-service](notification-service/TIEN-DO.md) | Minh |
| [ai-service](ai-service/TIEN-DO.md) | Nam |
| [focus-service](focus-service/TIEN-DO.md), [desktop-app](desktop-app/TIEN-DO.md) | Trường |

| Khi | Ai | Sửa trong TIEN-DO.md |
|---|---|---|
| Bắt đầu một việc | Người làm | Trạng thái: `Đang làm` |
| Code xong một phần và đã kiểm | Người làm hoặc AI agent | Đánh `[x]` mục checklist; thêm một dòng Nhật ký |
| Mở PR | Người làm | Trạng thái: `Chờ review` |
| PR đã merge | Người làm, sau khi đồng bộ nhánh (bước 10) | Trạng thái: `Đã merge` |

Việc nền của ai thì người đó làm. Use case có cột "Cần nền" chưa `Đã merge` thì ghép thật sau, trong lúc chờ dùng mock.

Code bằng AI agent thì agent tự cập nhật TIEN-DO.md trong cùng commit với code, theo [AGENTS.md](AGENTS.md). `CLAUDE.md` nạp AGENTS.md cho Claude Code. Người làm đọc lại phần agent đã sửa trước khi commit.

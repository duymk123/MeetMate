import { Outlet } from 'react-router'
import { Brand } from '@/components/features/shell/brand'

const notes = [
  { at: '09:00', text: 'Gọi video ngay trong MeetMate, hoặc họp như thường lệ trên Meet, Zoom, trong phòng.' },
  { at: '09:45', text: 'MeetMate ghi lại ai nói gì, có mốc giờ để nghe lại.' },
  { at: '10:00', text: 'Họp xong có biên bản nháp và danh sách việc chờ bạn duyệt.' },
]

/** Khung của màn hình khách: SCR-01 đăng nhập, SCR-02 đăng ký, SCR-03 quên mật khẩu. */
export function AuthLayout() {
  return (
    <main className="grid min-h-screen lg:grid-cols-[minmax(0,1.1fr)_minmax(28rem,1fr)]">
      <div className="hidden flex-col justify-between bg-sidebar p-12 text-sidebar-foreground lg:flex">
        <Brand className="text-xl text-sidebar-primary" />
        <div className="max-w-xl space-y-8">
          <p className="text-4xl leading-[1.2] font-semibold tracking-tight text-balance text-sidebar-primary">
            Cứ tập trung họp, việc ghi chép để MeetMate lo.
          </p>
          <ol className="sheet text-card-foreground [--sheet-margin:5rem]">
            {notes.map((note) => (
              <li key={note.at} className="sheet-row">
                <span>{note.at}</span>
                <span className="text-sm leading-relaxed">{note.text}</span>
              </li>
            ))}
          </ol>
        </div>
        <p className="text-sm">Chỉ ghi âm khi mọi người trong phòng đã đọc và đồng ý điều khoản.</p>
      </div>
      <div className="flex items-center justify-center p-6">
        <div className="w-full max-w-md space-y-6">
          <Brand className="text-xl text-primary lg:hidden" />
          <Outlet />
        </div>
      </div>
    </main>
  )
}

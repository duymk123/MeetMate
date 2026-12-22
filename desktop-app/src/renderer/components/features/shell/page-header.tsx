import { cn } from 'cn'
import { ArrowLeft } from 'lucide-react'
import type { ReactNode } from 'react'
import { Link } from 'react-router'

/** Đầu trang thống nhất: đường quay lại, tiêu đề, một dòng phụ, nút thao tác bên phải. */
export function PageHeader({ title, back, badges, description, actions }: {
  title: ReactNode
  back?: { to: string; label: string }
  badges?: ReactNode
  description?: ReactNode
  actions?: ReactNode
}) {
  return (
    <header className="space-y-2">
      {back && (
        <Link to={back.to} className="inline-flex items-center gap-1.5 text-sm text-muted-foreground hover:text-primary">
          <ArrowLeft className="size-4" aria-hidden />{back.label}
        </Link>
      )}
      <div className="flex flex-wrap items-start justify-between gap-x-6 gap-y-3">
        <div className="min-w-0 space-y-1.5">
          <div className="flex flex-wrap items-center gap-x-3 gap-y-1.5">
            <h1 className="text-[1.75rem] leading-tight font-semibold break-words">{title}</h1>
            {badges}
          </div>
          {description && <div className="max-w-[70ch] text-sm text-muted-foreground">{description}</div>}
        </div>
        {actions && <div className="flex flex-wrap gap-2">{actions}</div>}
      </div>
    </header>
  )
}

/** Khung trắng cho một nhóm nội dung có tiêu đề. */
export function Panel({ title, actions, className, children, id }: {
  title?: string
  actions?: ReactNode
  className?: string
  children: ReactNode
  id?: string
}) {
  return (
    <section aria-label={title} id={id} className={cn('space-y-4 rounded-lg border bg-card p-5', className)}>
      {title && (
        <div className="flex flex-wrap items-center justify-between gap-2">
          <h2 className="font-semibold">{title}</h2>
          {actions && <div className="flex flex-wrap items-center gap-1">{actions}</div>}
        </div>
      )}
      {children}
    </section>
  )
}

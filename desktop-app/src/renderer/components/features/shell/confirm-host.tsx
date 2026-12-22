import { useEffect, useState } from 'react'
import { ConfirmDialog } from '@/components/features/shell/confirm-dialog'
import { confirmer, type Question } from '@/lib/confirmer'

/** Hiện câu hỏi của `confirmer.ask`. Đặt một lần ở Providers. */
export function ConfirmHost() {
  const [question, setQuestion] = useState<Question | null>(null)
  useEffect(() => confirmer.attach(setQuestion), [])
  if (!question) return null
  const answer = (agreed: boolean) => {
    setQuestion(null)
    question.answer(agreed)
  }
  return (
    <ConfirmDialog open title={question.title} description={question.description} confirmLabel={question.confirmLabel}
      destructive={question.destructive} onConfirm={() => answer(true)} onClose={() => answer(false)} />
  )
}

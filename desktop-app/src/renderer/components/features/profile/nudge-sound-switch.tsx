import { useState } from 'react'
import { Label } from '@/components/ui/label'
import { Switch } from '@/components/ui/switch'
import { isNudgeSoundOn, setNudgeSoundOn } from '@/lib/focus/nudges'

/** Bật, tắt tiếng chuông của lời nhắc tập trung trên máy này (UC-FOCUS-03 A2). */
export function NudgeSoundSwitch() {
  const [on, setOn] = useState(isNudgeSoundOn)
  return (
    <div className="flex items-center justify-between gap-4">
      <div className="space-y-1">
        <Label htmlFor="nudge-sound">Tiếng chuông khi nhắc</Label>
        <p id="nudge-sound-help" className="text-sm text-muted-foreground">
          Tắt thì lời nhắc trong cuộc họp vẫn hiện, chỉ không phát tiếng. Cài đặt lưu trên máy này.
        </p>
      </div>
      <Switch id="nudge-sound" aria-describedby="nudge-sound-help" checked={on}
        onCheckedChange={(next) => {
          setNudgeSoundOn(next)
          setOn(next)
        }} />
    </div>
  )
}

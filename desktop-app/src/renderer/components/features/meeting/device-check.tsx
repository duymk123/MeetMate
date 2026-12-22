import { useEffect, useState } from 'react'
import { getPreferredMic, setPreferredMic, useAudioInputs, useMicLevel } from '@/audio/devices'
import { MicLevelMeter } from '@/components/features/meeting/mic-level-meter'
import { Field } from '@/components/features/shell/field'
import { Select } from '@/components/ui/select'

const PROBLEMS: Record<string, string> = {
  MIC_PERMISSION_DENIED: 'Windows đang chặn mic. Mở Cài đặt Windows, mục Quyền riêng tư, Micrô, rồi bật "Cho ứng dụng máy tính truy cập micrô".',
  MIC_NOT_FOUND: 'Không tìm thấy mic. Hãy cắm mic hoặc chọn thiết bị khác.',
  MIC_UNAVAILABLE: 'Mic đang bị ứng dụng khác giữ. Hãy đóng ứng dụng đó hoặc chọn mic khác.',
}

/** Chọn mic và thử mức âm lượng ở phòng chờ (UC-MEET-05 bước 1, E5). */
export function MicCheck() {
  const [deviceId, setDeviceId] = useState(getPreferredMic)
  const { inputs, refresh } = useAudioInputs()
  const mic = useMicLevel(deviceId)
  useEffect(() => { if (mic.open) refresh() }, [mic.open, refresh])
  return (
    <div className="space-y-3">
      <Field id="lobby-mic" label="Mic">
        <Select id="lobby-mic" value={deviceId ?? ''} onChange={(event) => {
          const next = event.target.value || null
          setPreferredMic(next)
          setDeviceId(next)
        }}>
          <option value="">Mic mặc định của Windows</option>
          {inputs.filter((input) => input.deviceId !== 'default' && input.deviceId !== 'communications').map((input, index) =>
            <option key={input.deviceId} value={input.deviceId}>{input.label || 'Mic ' + (index + 1)}</option>)}
        </Select>
      </Field>
      {mic.error ? <p role="alert" className="rounded-md bg-warning/10 p-3 text-sm">
        {PROBLEMS[mic.error] ?? 'Không mở được mic. Hãy thử mic khác.'} Bạn vẫn vào phòng được nhưng giọng của bạn sẽ không được ghi.
      </p> : <div className="space-y-1.5">
        <MicLevelMeter level={mic.level} />
        <p className="text-sm text-muted-foreground">{mic.open ? 'Nói thử một câu, thanh phải nhảy theo giọng bạn.' : 'Đang mở mic…'}</p>
      </div>}
    </div>
  )
}

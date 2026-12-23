import { activeAudioSession } from '@/audio/session'
import { MicLevelMeter } from '@/components/features/meeting/mic-level-meter'
import { useStore, type ReadableStore } from '@/lib/store'

/** Mức âm lượng đang gửi tới phiên âm, để người dùng biết mic có thu được giọng mình. */
export function SendingLevel() {
  const level = activeAudioSession()?.level
  return level ? <LevelOf store={level} /> : null
}

function LevelOf({ store }: { store: ReadableStore<number> }) {
  return <span className="flex w-40 items-center gap-2 text-sm text-live">
    Đang ghi<MicLevelMeter level={useStore(store)} className="flex-1" />
  </span>
}

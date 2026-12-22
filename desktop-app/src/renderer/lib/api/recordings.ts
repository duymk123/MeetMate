import type { RecordingFile } from '@shared/ipc'
import type { ImportValues } from '@/schemas/forms'
import { fileBridge } from '@/lib/desktop'
import { api } from './client'
import { ApiError, type ErrorMessages } from './errors'

const uploads = '/recordings/uploads'
const formats: Record<string, string> = {
  mp3: 'audio/mpeg', m4a: 'audio/mp4', wav: 'audio/wav', webm: 'audio/webm',
}
const errorMessages: ErrorMessages = {
  INVALID_AUDIO_FILE: ({ body }) => {
    switch (body?.reason) {
      case 'TOO_LONG': return 'Thời lượng vượt quá 4 giờ.'
      case 'TOO_LARGE': return 'Dung lượng vượt quá 500 MB.'
      case 'UNSUPPORTED_FORMAT': return 'Chỉ nhận MP3, WAV, M4A và WebM.'
      default: return 'Không đọc được âm thanh. Hãy chọn file khác.'
    }
  },
  UPLOAD_EXPIRED: 'Phiên đã hết hạn. Hãy tải lại từ đầu.',
  UPLOAD_INCOMPLETE: 'File còn thiếu dữ liệu. Hãy tiếp tục tải lên.',
  CONSENT_REQUIRED: 'Cần xác nhận sự đồng ý của những người trong file.',
  RECORDING_NOT_READY: 'Bản ghi chưa sẵn sàng hoặc đã được sử dụng.',
  IDEMPOTENCY_KEY_REUSED: 'Yêu cầu trước đã được xử lý. Hãy kiểm tra danh sách cuộc họp.',
}

type Upload = {
  uploadId: string
  status: 'UPLOADING' | 'PROCESSING' | 'READY' | 'FAILED'
  partSizeBytes: number
  totalParts: number
  receivedParts: number[]
  expiresAt: string
}
export type Recording = { recordingId: string; durationSeconds: number }
type Pending = Pick<Upload, 'uploadId' | 'expiresAt'> & Pick<RecordingFile, 'name' | 'sizeBytes'>

export function uploadKey(userId: string, teamId: string) {
  return 'meetmate.upload.' + userId + '.' + teamId
}

// Dọn cả phiên của lần mở app trước, kể cả khi người dùng không quay lại SCR-20.
export function pruneUploads() {
  for (let i = localStorage.length - 1; i >= 0; i--) {
    const key = localStorage.key(i)
    if (key?.startsWith('meetmate.upload.') && !pendingUpload(key)) localStorage.removeItem(key)
  }
}

export function pendingUpload(key: string): Pending | null {
  try {
    const item = JSON.parse(localStorage.getItem(key) || 'null')
    if (item && typeof item.name === 'string' && typeof item.uploadId === 'string' &&
      Number.isInteger(item.sizeBytes) && Date.parse(item.expiresAt) > Date.now()) return item
  } catch { /* Bỏ dữ liệu cục bộ hỏng. */ }
  return null
}

export async function uploadRecording(
  teamId: string, file: RecordingFile, key: string, signal: AbortSignal, progress: (percent: number) => void,
) {
  const pending = pendingUpload(key)
  const options = { signal, errorMessages }
  try {
    const resume = pending && pending.name === file.name && pending.sizeBytes === file.sizeBytes
    const upload = resume
      ? await api<Upload>(uploads + '/' + encodeURIComponent(pending.uploadId), options)
      : await api<Upload>(uploads, {
        ...options, method: 'POST', body: {
          teamId, fileName: file.name, sizeBytes: file.sizeBytes,
          contentType: formats[file.name.split('.').pop()!.toLowerCase()],
        },
      })
    const { uploadId, expiresAt, partSizeBytes, totalParts } = upload
    const url = uploads + '/' + encodeURIComponent(uploadId)
    if (upload.status === 'FAILED') {
      localStorage.removeItem(key)
      throw new Error('Phiên trước đã thất bại. Hãy chọn lại file.')
    }
    if (Math.ceil(file.sizeBytes / partSizeBytes) !== totalParts) throw new Error('Kích thước file đã thay đổi.')
    localStorage.setItem(key, JSON.stringify({ uploadId, expiresAt, name: file.name, sizeBytes: file.sizeBytes }))
    const received = new Set(upload.receivedParts)
    let sent = 0
    const lengthOf = (part: number) => Math.min(partSizeBytes, file.sizeBytes - (part - 1) * partSizeBytes)
    const report = () => progress(Math.floor(100 * sent / file.sizeBytes))
    for (const part of received) sent += lengthOf(part)
    report()
    for (let part = 1; upload.status === 'UPLOADING' && part <= totalParts; part++) {
      if (received.has(part)) continue
      signal.throwIfAborted()
      const chunk = await fileBridge().readPart({
        fileId: file.fileId, offset: (part - 1) * partSizeBytes, length: lengthOf(part),
      })
      if (!chunk.ok) throw new Error('Hãy chọn lại đúng file ban đầu để tiếp tục tải.')
      await api<void>(url + '/parts/' + part, {
        ...options, method: 'PUT', body: new Blob([chunk.value], { type: 'application/octet-stream' }),
        headers: { 'Content-Type': 'application/octet-stream' },
      })
      sent += lengthOf(part)
      report()
    }
    const recording = await api<Recording>(url + '/complete', { ...options, method: 'POST' })
    localStorage.removeItem(key)
    return recording
  } catch (error) {
    if (error instanceof ApiError && ['UPLOAD_EXPIRED', 'INVALID_AUDIO_FILE', 'NOT_FOUND'].includes(error.code)) {
      localStorage.removeItem(key)
    }
    throw error
  }
}

export function importMeeting(teamId: string, recording: Recording, values: ImportValues, signal: AbortSignal) {
  const start = new Date(values.occurredAt)
  if (start.getTime() + recording.durationSeconds * 1000 > Date.now()) {
    throw new Error('Hãy chọn giờ bắt đầu sao cho cuộc họp đã kết thúc.')
  }
  return api<{ meetingId: string }>('/meetings/imports', {
    method: 'POST', signal, errorMessages, headers: { 'Idempotency-Key': recording.recordingId },
    body: {
      ...values, teamId, recordingId: recording.recordingId, occurredAt: start.toISOString(),
      agenda: values.agenda.split('\n').map(line => line.trim()).filter(Boolean),
    },
  })
}

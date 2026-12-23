import type { Participant, Track } from 'livekit-client'
import { CallRefusedError, type CallEnd, type CallPerson, type CallPicture, type OpenCall } from './transport'

// Nối cuộc gọi qua LiveKit Cloud (C18). Chỗ duy nhất dùng `livekit-client`, nạp khi vào cuộc họp IN_APP. Log của thư
// viện tắt vì có vé và mã người dùng (P13).

const pictures = new WeakMap<Track, CallPicture>()

function pictureOf(track: Track | undefined): CallPicture | null {
  if (!track) return null
  let picture = pictures.get(track)
  if (!picture) {
    picture = {
      attach(element) {
        track.attach(element)
        return () => void track.detach(element)
      },
    }
    pictures.set(track, picture)
  }
  return picture
}

export const openLiveKit: OpenCall = async (ticket, events) => {
  const { ConnectionError, ConnectionErrorReason, DisconnectReason, Room, RoomEvent, ScreenSharePresets, setLogLevel, Track, VideoPresets } =
    await import('livekit-client')
  setLogLevel('silent')
  const room = new Room({
    // Máy nhận chỉ lấy cỡ vừa ô hình, ô không hiện thì ngừng; máy gửi bỏ cỡ không ai xem. Đỡ băng thông và hạn mức.
    adaptiveStream: true,
    dynacast: true,
    videoCaptureDefaults: { resolution: VideoPresets.h540.resolution },
    audioCaptureDefaults: { echoCancellation: true, noiseSuppression: true, autoGainControl: true },
    publishDefaults: { screenShareEncoding: ScreenSharePresets.h1080fps15.encoding },
  })
  const { localParticipant } = room
  let ready = false
  let closed = false

  const shown = (participant: Participant, source: Track.Source): CallPicture | null => {
    const publication = participant.getTrackPublication(source)
    return publication && !publication.isMuted ? pictureOf(publication.track) : null
  }
  const describe = (participant: Participant): CallPerson => ({
    userId: participant.identity,
    self: participant === localParticipant,
    speaking: participant.isSpeaking,
    micOn: participant.isMicrophoneEnabled,
    camera: shown(participant, Track.Source.Camera),
    screen: shown(participant, Track.Source.ScreenShare),
  })
  const changed = (): void => {
    if (ready && !closed) events.onPeople([localParticipant, ...room.remoteParticipants.values()].map(describe))
  }
  const interrupted = (value: boolean) => (): void => {
    if (ready && !closed) events.onInterrupted(value)
  }

  room
    .on(RoomEvent.ParticipantConnected, changed)
    .on(RoomEvent.ParticipantDisconnected, changed)
    .on(RoomEvent.TrackMuted, changed)
    .on(RoomEvent.TrackUnmuted, changed)
    .on(RoomEvent.TrackUnpublished, changed)
    .on(RoomEvent.LocalTrackPublished, changed)
    .on(RoomEvent.LocalTrackUnpublished, changed)
    .on(RoomEvent.ActiveSpeakersChanged, changed)
    .on(RoomEvent.TrackSubscribed, (track) => {
      // Tiếng phát ở mọi màn hình của app, không gắn với ô hình.
      if (track.kind === Track.Kind.Audio) track.attach()
      changed()
    })
    .on(RoomEvent.TrackUnsubscribed, (track) => {
      track.detach()
      changed()
    })
    .on(RoomEvent.SignalReconnecting, interrupted(true))
    .on(RoomEvent.Reconnecting, interrupted(true))
    .on(RoomEvent.Reconnected, interrupted(false))
    .on(RoomEvent.Disconnected, (reason) => {
      if (!ready || closed) return
      closed = true
      const ends: Partial<Record<number, CallEnd>> = {
        [DisconnectReason.DUPLICATE_IDENTITY]: 'replaced',
        [DisconnectReason.PARTICIPANT_REMOVED]: 'removed',
        [DisconnectReason.ROOM_DELETED]: 'closed',
      }
      events.onEnd((reason !== undefined && ends[reason]) || 'lost')
    })

  try {
    await room.connect(ticket.url, ticket.token)
  } catch (error) {
    closed = true
    void room.disconnect()
    throw error instanceof ConnectionError && error.reason === ConnectionErrorReason.NotAllowed ? new CallRefusedError() : error
  }
  ready = true
  changed()

  return {
    async setMic(on, deviceId) {
      await localParticipant.setMicrophoneEnabled(on, deviceId ? { deviceId } : undefined)
    },
    async setCamera(on) {
      await localParticipant.setCameraEnabled(on)
    },
    async setScreen(on) {
      await localParticipant.setScreenShareEnabled(on, {
        audio: false,
        contentHint: 'detail',
        resolution: ScreenSharePresets.h1080fps15.resolution,
      })
    },
    close() {
      closed = true
      void room.disconnect()
    },
  }
}

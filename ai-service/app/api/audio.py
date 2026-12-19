"""WebSocket /ws/audio. Danh tính, quyền gửi và mốc ACK do server xác định."""
import asyncio
import json
import logging
import time
from uuid import UUID

from fastapi import APIRouter, HTTPException, WebSocket, WebSocketDisconnect

from app.config import get_settings
from app.live.pipeline import Transcriber
from app.live.protocol import AudioError, Frame, auth_frame, validate_access
from app.live.store import captured_part, utc
from app.security import Actor, decode_token, principal_from_claims

router = APIRouter()
log = logging.getLogger(__name__)


async def identity(token):
    try:
        settings = get_settings()
        claims = await asyncio.to_thread(decode_token, token, settings)
        actor = principal_from_claims(claims, settings)
        if not isinstance(actor, Actor) or float(claims["exp"]) <= time.time():
            raise AudioError("UNAUTHORIZED")
        return actor.user_id, float(claims["exp"])
    except HTTPException:
        raise AudioError("UNAUTHORIZED") from None


@router.websocket("/ws/audio")
async def audio(ws: WebSocket):
    await ws.accept()
    services = ws.app.state
    stream = transcriber = None
    pending = []
    connected = True
    send_lock = asyncio.Lock()
    code = 1000
    durable_seq = -1

    async def send(message):
        async with send_lock:
            if connected:
                try:
                    await ws.send_json(message)
                except (WebSocketDisconnect, RuntimeError):
                    pass

    async def persist():
        nonlocal durable_seq
        if pending:
            seq, chunks = await services.audio_store.save(stream, pending)
            durable_seq = seq
            pending.clear()
            if seq >= 0:
                await send({"type": "ack", "seq": seq})
            for chunk in chunks:
                await transcriber.push(chunk)

    try:
        try:
            msg = await asyncio.wait_for(ws.receive(), timeout=5)
            auth = auth_frame(msg.get("text"))
        except TimeoutError:
            raise AudioError("UNAUTHORIZED") from None
        user, expiry = await identity(auth.accessToken)
        try:
            meeting = UUID(ws.query_params.get("meetingId", ""))
        except ValueError:
            raise AudioError("INVALID_STATE") from None
        access = await services.meetings.participant(meeting, user)
        validate_access(access, opening=True)
        detail = await services.meetings.detail(meeting)
        if detail["status"] != "LIVE" or detail["captureMode"] == "IMPORT":
            raise AudioError("INVALID_STATE")
        if detail["captureMode"] != "PER_DEVICE" and str(user) != detail["hostId"]:
            raise AudioError("AUDIO_SOURCE_NOT_ALLOWED")
        stream = await services.audio_store.open(detail, str(user), str(auth.clientSessionId))
        validate_access(await services.meetings.participant(meeting, user), opening=True)
        transcriber = Transcriber(services.speech, services.sessions, stream, send)
        await send({"type": "ready", "lastAckSeq": stream.ack, "sampleRate": 16000, "channels": 1, "maxFrameMs": 200})
        last_seq = durable_seq = stream.ack
        last_flush = last_check = last_access = last_frame = time.monotonic()
        while True:
            if time.time() >= expiry:
                raise AudioError("UNAUTHORIZED")
            tick = time.monotonic()
            if tick - last_check >= 1:
                status = await services.audio_store.check(stream)
                last_check = tick
                if status == "ENDED":
                    await persist()
                    raise AudioError("MEETING_ENDED")
            if tick - last_access >= 5:
                access = await services.meetings.participant(meeting, user)
                if access["meetingStatus"] == "ENDED" and access["status"] != "REMOVED":
                    ended = await services.meetings.detail(meeting)
                    cutoff = round((utc(ended["endedAt"]) - utc(ended["startedAt"])).total_seconds() * 1000)
                    pending[:] = [part for f in pending if (part := captured_part(f, [(cutoff, "ENDED")]))]
                    await persist()
                    raise AudioError("MEETING_ENDED")
                validate_access(access, opening=False)
                last_access = tick
            if tick - last_flush >= 1 or len(pending) >= 100:
                await persist()
                last_flush = tick
            if tick - last_frame >= 0.6:
                await persist()
                await transcriber.flush()
            try:
                msg = await asyncio.wait_for(ws.receive(), timeout=min(0.25, max(0.001, expiry-time.time())))
            except TimeoutError:
                continue
            if msg["type"] == "websocket.disconnect":
                connected = False
                await persist()
                break
            if msg.get("bytes") is not None:
                frame = Frame.parse(msg["bytes"])
                if frame.seq <= last_seq:
                    if frame.seq <= durable_seq:
                        await send({"type": "ack", "seq": durable_seq})
                    continue
                pending.append(frame)
                last_seq, last_frame = frame.seq, time.monotonic()
            else:
                try:
                    refresh = json.loads(msg.get("text") or "")
                    if refresh["type"] != "token" or not isinstance(refresh["accessToken"], str):
                        raise ValueError
                    next_user, expiry = await identity(refresh["accessToken"])
                except (KeyError, ValueError, TypeError):
                    raise AudioError("UNAUTHORIZED") from None
                if next_user != user:
                    raise AudioError("UNAUTHORIZED")
    except WebSocketDisconnect:
        connected = False
    except AudioError as error:
        code = error.code
        if connected:
            await ws.close(code=code, reason=error.reason)
    except Exception as error:
        log.warning("Luồng audio gián đoạn (%s)", type(error).__name__)
        code = 4503
        if connected:
            await ws.close(code=code, reason="AI_SERVICE_UNAVAILABLE")
    finally:
        connected = False
        if stream:
            try:
                await services.audio_store.close(stream, code)
            finally:
                if transcriber:
                    await transcriber.finish()

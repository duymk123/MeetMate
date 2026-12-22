import asyncio
import json
import struct
import time
from pathlib import Path
from types import SimpleNamespace
from uuid import uuid4

import jwt
import pytest
from cryptography.hazmat.primitives.asymmetric import rsa
from fastapi import FastAPI
from fastapi.testclient import TestClient
from starlette.websockets import WebSocketDisconnect

from app.api import audio
from app.config import get_settings
from app.live.events import envelope
from app.live.protocol import AudioError, Frame, validate_access
from app.live.store import captured_part
from app.live.speech import SpeechEngine, Voices
from app.live.store import Chunk, Stream

SAMPLES = Path(__file__).resolve().parents[2] / "docs/kafka/samples"


def test_kafka_contract_and_frame_boundaries():
    for topic in ("meeting.started", "meeting.paused", "meeting.resumed", "participant.left", "meeting.ended"):
        raw = (SAMPLES / (topic + ".json")).read_bytes()
        meeting = json.loads(raw)["meetingId"].encode()
        assert envelope(topic, meeting, raw)["eventType"] == topic
        with pytest.raises(ValueError):
            envelope(topic, b"wrong-key", raw)
    raw = struct.pack(">Iq", 10, 200) + bytes(6400)
    assert Frame.parse(raw).end == 400
    with pytest.raises(AudioError):
        Frame.parse(raw + bytes(2))
    boundaries = [(300, "PAUSED"), (700, "LIVE"), (1100, "ENDED")]
    assert captured_part(Frame.parse(raw), boundaries).end == 300
    assert captured_part(Frame(11, 700, bytes(6400)), boundaries).end == 900
    assert captured_part(Frame(12, 1080, bytes(6400)), boundaries).end == 1100
    assert captured_part(Frame(13, 1100, bytes(6400)), boundaries) is None


@pytest.mark.parametrize(("changes", "reason"), [
    ({"status": "REMOVED"}, "FORBIDDEN"), ({"status": "LEFT"}, "INVALID_STATE"),
    ({"consentValid": False}, "CONSENT_REQUIRED"), ({"sendsAudio": False}, "AUDIO_SOURCE_NOT_ALLOWED"),
    ({"meetingStatus": "ENDED"}, "MEETING_ENDED"), ({"meetingStatus": "PAUSED"}, "INVALID_STATE")])
def test_audio_permission(changes, reason):
    participant = {"status": "JOINED", "meetingStatus": "LIVE", "consentValid": True, "sendsAudio": True}
    with pytest.raises(AudioError, match=reason):
        validate_access({**participant, **changes}, opening=True)


def test_websocket_checks_signed_user_and_acks_only_persisted_audio(monkeypatch):
    settings = get_settings()
    private = rsa.generate_private_key(public_exponent=65537, key_size=2048)
    monkeypatch.setattr("app.security._jwk_client", lambda _: SimpleNamespace(
        get_signing_key_from_jwt=lambda _: SimpleNamespace(key=private.public_key())))
    user, meeting = uuid4(), uuid4()
    def token(subject, expires=60):
        return jwt.encode(dict(sub=str(subject), azp="meetmate-auth-service", iss=settings.keycloak_issuer,
                               aud=settings.meetmate_jwt_audience, iat=int(time.time())-5,
                               exp=int(time.time())+expires, realm_access={"roles": ["USER"]}), private, algorithm="RS256")

    app = FastAPI()
    app.include_router(audio.router)
    persisted = []
    class Meetings:
        async def participant(self, mid, uid):
            assert (mid, uid) == (meeting, user)
            return dict(meetingStatus="LIVE", status="JOINED", consentValid=True, sendsAudio=True)
        async def detail(self, mid):
            return dict(meetingId=str(mid), captureMode="PER_DEVICE", status="LIVE")
    class Store:
        async def open(self, detail, uid, session):
            assert uid == str(user)
            return SimpleNamespace(ack=-1, mode="PER_DEVICE")
        async def save(self, stream, frames):
            persisted.extend(f.seq for f in frames)
            return persisted[-1], []
        async def check(self, stream):
            return "LIVE"
        async def close(self, stream, code):
            pass
    app.state.meetings, app.state.audio_store = Meetings(), Store()
    app.state.speech, app.state.sessions = SimpleNamespace(slot=asyncio.Lock()), None
    client = TestClient(app)
    path = f"/ws/audio?meetingId={meeting}"
    auth = dict(type="auth", clientSessionId=str(uuid4()), resumeFromSeq=0)
    for invalid in ("", token(user, -1)):
        with client.websocket_connect(path) as ws:
            ws.send_json({**auth, "accessToken": invalid})
            with pytest.raises(WebSocketDisconnect) as error:
                ws.receive_json()
            assert error.value.code == 4401
    with client.websocket_connect(path) as ws:
        ws.send_json({**auth, "accessToken": token(user), "speakerId": str(uuid4())})
        assert ws.receive_json() == dict(type="ready", lastAckSeq=-1, sampleRate=16000, channels=1, maxFrameMs=200)
        first = struct.pack(">Iq", 0, 10) + bytes(6400)
        ws.send_bytes(first)
        ws.send_bytes(first)
        assert ws.receive_json() == {"type": "ack", "seq": 0}
        assert persisted == [0]
        ws.send_json({"type": "token", "accessToken": token(uuid4())})
        with pytest.raises(WebSocketDisconnect) as error:
            ws.receive_json()
        assert error.value.code == 4401


def test_mixed_audio_assigns_different_labels_within_one_whisper_segment():
    import numpy as np
    engine = SpeechEngine(get_settings())
    turns = [(SimpleNamespace(start=0, end=0.4), None, "A"), (SimpleNamespace(start=0.4, end=1), None, "B")]
    annotation = SimpleNamespace(labels=lambda: ["A", "B"], itertracks=lambda yield_label: iter(turns))
    engine.diarizer = lambda data, return_embeddings: (annotation, np.eye(2))
    words = [SimpleNamespace(word=" Xin", start=0, end=0.3), SimpleNamespace(word=" chào", start=0.5, end=0.9)]
    segment = SimpleNamespace(start=0, end=0.9, no_speech_prob=0.0, avg_logprob=-0.1, text="Xin chào", words=words)
    engine.whisper = SimpleNamespace(transcribe=lambda *args, **kwargs: ([segment], None))
    voices = Voices()
    result = engine.recognize([Chunk("mixed", 1000, 2000, bytes(32000))], voices, False)
    assert [(w.start, w.text, w.voice) for w in result] == [(1000, "Xin", 0), (1500, "chào", 1)]
    assert voices.match(np.eye(2)[::-1]) == {0: 1, 1: 0}


def mixed_engine(labels=(), turns=(), vectors=()):
    """Engine với model giả. Trả thêm danh sách tùy chọn đã gửi cho Whisper."""
    engine = SpeechEngine(SimpleNamespace(stt_model="small", stt_device="cpu", stt_compute_type="int8"))
    annotation = SimpleNamespace(labels=lambda: list(labels), itertracks=lambda yield_label: iter(
        [(SimpleNamespace(start=start, end=end), None, label) for start, end, label in turns]))
    engine.diarizer = lambda data, return_embeddings: (annotation, vectors)
    word = SimpleNamespace(word=" Đồng ý", start=0, end=0.5)
    segment = SimpleNamespace(start=0, end=0.5, no_speech_prob=0.0, avg_logprob=-0.1, text=" Đồng ý", words=[word])
    calls = []
    engine.whisper = SimpleNamespace(transcribe=lambda *_args, **options: (calls.append(options) or iter([segment]), None))
    return engine, calls


def test_short_mixed_utterance_keeps_text_and_last_speaker():
    chunks = [Chunk("short", 1000, 1600, bytes(19200))]
    engine, calls = mixed_engine()
    voices = Voices()
    voices.last = 1
    assert [(w.text, w.voice) for w in engine.recognize(chunks, voices, False)] == [("Đồng ý", 1)]
    assert "vad_filter" not in calls[-1]
    # Sau họp: luồng ngắn không tách được người nói không còn làm hỏng cả job, im lặng do VAD lọc.
    assert engine.recognize(chunks, Voices(live=False), False)[0].voice == 0
    assert calls[-1]["vad_filter"]
    assert engine.recognize(chunks, Voices(live=False, allow_silence=True), False) == []


def test_long_speech_of_one_person_stays_split_by_sentence():
    engine, _ = mixed_engine(["A"], [(0, 9, "A")], [[1.0, 0]])

    def sentence(start, *words):
        return SimpleNamespace(start=start, end=start + 1, no_speech_prob=0.0, avg_logprob=-0.1, text="".join(words),
                               words=[SimpleNamespace(word=w, start=start + i / 2, end=start + i / 2 + 0.4)
                                      for i, w in enumerate(words)])

    engine.whisper = SimpleNamespace(transcribe=lambda *_args, **_options: (
        iter([sentence(0, " Chào", " cả nhà."), sentence(4, " Bắt", " đầu nhé.")]), None))
    result = engine.recognize([Chunk("", 0, 9000, bytes(288000))], Voices(live=False), False)
    assert [(w.start, w.end, w.text, w.voice) for w in result] == [
        (0, 900, "Chào cả nhà.", 0), (4000, 4900, "Bắt đầu nhé.", 0)]


def test_noisy_embeddings_do_not_invent_speakers():
    import numpy as np
    voices = Voices()
    assert voices.match(np.array([[1.0, 0, 0]]), [3]) == {0: 0}
    assert voices.match(np.array([[np.nan] * 3]), [0.3]) == {0: 0}
    assert voices.match(np.zeros((1, 3)), [0.3]) == {0: 0}
    assert voices.match(np.array([[0, 1.0, 0]]), [0.6]) == {0: 0}
    assert len(voices.centers) == 1 and voices.centers[0].tolist() == [1, 0, 0]
    # Nói đủ lâu mới được tính là người mới.
    assert voices.match(np.array([[0, 1.0, 0]]), [2]) == {0: 1}
    # Hai người trong cùng một cửa sổ thì vẫn là hai người dù nói ngắn.
    assert Voices().match(np.eye(2), [0.4, 0.6]) == {0: 0, 1: 1}


def test_live_text_does_not_wait_for_finished_meeting():
    chunks = [Chunk("live", 0, 1000, bytes(32000))]
    engine, _ = mixed_engine(["A"], [(0, 0.5, "A")], [[1.0, 0]])
    # Phiên âm sau họp đang tách người nói cho một file dài.
    with engine.diarizer_lock:
        assert engine.recognize(chunks, None, False)[0].text == "Đồng ý"
        assert engine.recognize(chunks, Voices(), False)[0].voice == 0
    # Whisper chỉ bị giữ theo từng câu: giữa hai câu, cuộc họp khác chen vào được.
    long_file = engine._transcribe(None, "small")
    next(long_file)
    assert engine.recognize(chunks, None, False)[0].text == "Đồng ý"


def test_slow_notice_clears_after_catching_up(monkeypatch):
    from app.live import pipeline

    async def saved(*_args):
        pass
    monkeypatch.setattr(pipeline, "save_segments", saved)
    failing = [True]

    def recognize(*_args):
        if failing.pop() if failing else False:
            raise RuntimeError()
        return []

    async def run():
        sent = []

        async def send(message):
            sent.append(message)
        stream = Stream("s", "m", "u", "Duy", "PER_DEVICE", None, -1)
        live = pipeline.Transcriber(SimpleNamespace(slot=asyncio.Lock(), recognize=recognize), None, stream, send)
        for start in (0, 1000):
            live.queue.put_nowait(([Chunk("", start, start + 1000, bytes(32000))], True))
            while not live.queue.empty() or live.engine.slot.locked():
                await asyncio.sleep(0.01)
            await asyncio.sleep(0.05)
        await live.finish()
        return [message["transcriptionLagging"] for message in sent]
    assert asyncio.run(run()) == [True, False]


def test_labels_survive_short_reconnect():
    async def reconnect():
        engine = SpeechEngine(get_settings())
        room = engine.join_mixed("room")
        room.labels[0] = "SPEAKER_1"
        engine.leave_mixed("room")
        assert engine.join_mixed("room") is room
        assert room.labels == {0: "SPEAKER_1"}
        engine.leave_mixed("room")
    asyncio.run(reconnect())


def test_invented_sentences_are_dropped():
    from app.live.store import Chunk

    def said(text, no_speech):
        return SimpleNamespace(text=text, no_speech_prob=no_speech, avg_logprob=-0.1, start=0, end=1, words=None)

    engine = SpeechEngine(SimpleNamespace(stt_model="small", stt_device="cpu", stt_compute_type="int8"))
    engine.whisper = SimpleNamespace(transcribe=lambda *_args, **_options: ([
        said(" Hãy subscribe cho kênh Ghiền Mì Gõ Để không bỏ lỡ những video hấp dẫn", 0.01),
        said(" Cảm ơn các bạn đã theo dõi và hẹn gặp lại.", 0.8),
        said(" Cảm ơn các bạn đã theo dõi phần trình bày.", 0.05),
        said(" Nhóm mình cần sửa kênh thông báo.", 0.9),
    ], None))
    groups = engine.recognize([Chunk("", 0, 100, bytes(3200))], None, False)
    assert [group.text for group in groups] == [
        "Cảm ơn các bạn đã theo dõi phần trình bày.", "Nhóm mình cần sửa kênh thông báo."]

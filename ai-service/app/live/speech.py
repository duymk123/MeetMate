"""VAD WebRTC, faster-whisper tiếng Việt và tách giọng cho luồng trộn. Model nạp khi cần."""
import asyncio
import math
import re
import threading
import time
from dataclasses import dataclass, field

import numpy as np
import webrtcvad

from app.live.store import Chunk


# Whisper học từ phụ đề YouTube nên gặp đoạn im hoặc ồn hay tự viết ra lời kết video. Nhóm đầu không bao giờ là lời họp
# nên luôn bỏ. Nhóm sau người thật có thể nói, chỉ bỏ khi model cũng nghi đoạn đó không có tiếng nói.
INVENTED = re.compile(r"ghiền mì gõ|subscribe cho kênh|không bỏ lỡ những video hấp dẫn", re.IGNORECASE)
MAYBE_INVENTED = re.compile(r"^\W*(cảm|cám) ơn (các bạn|quý vị) đã (theo dõi|xem|lắng nghe)|hẹn gặp lại các bạn trong những video",
                            re.IGNORECASE)


def invented(text, no_speech):
    return bool(INVENTED.search(text) or (no_speech > 0.5 and MAYBE_INVENTED.search(text)))


@dataclass(frozen=True)
class WordGroup:
    start: int
    end: int
    text: str
    confidence: float
    voice: int | None = None


# Giọng quá ngắn cho embedding rất nhiễu, đủ để một người bị tính thành nhiều người.
MIN_NEW_VOICE_SECONDS = 1.5


class Voices:
    """Ghép embedding giữa các cửa sổ bằng cosine. Chỉ giữ trong RAM của luồng.

    live: đang họp. Lúc này chữ phải ra ngay nên không chờ bộ tách người nói đang bận; nhãn được gán lại sau họp
    (UC-TRANS-01 A5).
    """
    def __init__(self, *, allow_silence=False, live=True):
        self.allow_silence = allow_silence
        self.live = live
        self.centers = []
        self.last = 0

    def match(self, embeddings, seconds=None):
        """Số thứ tự embedding -> số giọng. seconds: thời lượng nói của từng embedding, bỏ trống khi không biết."""
        result = {}
        taken = set()
        for index, vector in enumerate(embeddings):
            norm = np.linalg.norm(vector)
            if not np.isfinite(norm) or norm < 1e-8:
                # pyannote trả NaN khi đoạn quá ngắn: không đủ để biết là ai, coi như người vừa nói.
                result[index] = self.last
                continue
            vector = vector / norm
            scores = [(float(v @ vector), i) for i, v in enumerate(self.centers) if i not in taken]
            score, label = max(scores, default=(-1, -1))
            if score >= 0.72:
                center = self.centers[label] + vector
                self.centers[label] = center / max(np.linalg.norm(center), 1e-8)
            elif not scores or seconds is None or seconds[index] >= MIN_NEW_VOICE_SECONDS:
                label = len(self.centers)
                self.centers.append(vector)
            taken.add(label)
            result[index] = self.last = label
        return result


@dataclass
class MixedMeeting:
    voices: Voices = field(default_factory=Voices)
    labels: dict = field(default_factory=dict)
    lock: asyncio.Lock = field(default_factory=asyncio.Lock)
    users: int = 0
    release_timer: asyncio.TimerHandle | None = None


class SpeechEngine:
    def __init__(self, settings):
        self.settings = settings
        self.whisper = None
        self.loaded_model = settings.stt_model
        self.diarizer = None
        # slot xếp hàng các luồng đang họp. Phiên âm sau họp không giữ slot: nó chỉ giữ whisper_lock theo từng câu và
        # diarizer_lock lúc tách người nói, để cuộc họp khác vẫn ra chữ trong khi chờ.
        self.slot = asyncio.Lock()
        self.whisper_lock = threading.Lock()
        self.diarizer_lock = threading.Lock()
        self.mixed = {}

    def join_mixed(self, meeting):
        if meeting not in self.mixed:
            self.mixed[meeting] = MixedMeeting()
        room = self.mixed[meeting]
        if room.release_timer:
            room.release_timer.cancel()
        room.users += 1
        return room

    def leave_mixed(self, meeting):
        room = self.mixed[meeting]
        room.users -= 1
        if not room.users:
            # Giữ nhãn qua khoảng nối lại V09 rồi giải phóng embedding khỏi RAM.
            room.release_timer = asyncio.get_running_loop().call_later(60, self.mixed.pop, meeting, None)

    def _diarize(self, waveform, voices):
        """Các lượt nói (bắt đầu, kết thúc, giọng). Rỗng khi không tách được, None khi bộ tách đang bận."""
        if not self.diarizer_lock.acquire(blocking=not voices.live):
            return None
        try:
            import torch
            if self.diarizer is None:
                from pyannote.audio import Pipeline
                pipeline = Pipeline.from_pretrained("pyannote/speaker-diarization-3.1",
                                                    use_auth_token=self.settings.hf_token or None)
                pipeline.to(torch.device(self.settings.diarization_device))
                self.diarizer = pipeline
            annotation, vectors = self.diarizer({"waveform": torch.from_numpy(waveform[None, :]),
                                                 "sample_rate": 16000}, return_embeddings=True)
        finally:
            self.diarizer_lock.release()
        names = annotation.labels()
        if not names:
            return []
        tracks = [(turn.start, turn.end, name) for turn, _, name in annotation.itertracks(yield_label=True)]
        seconds = [sum(end - start for start, end, owner in tracks if owner == name) for name in names]
        matches = voices.match(vectors, seconds)
        labels = {name: matches[i] for i, name in enumerate(names)}
        return [(start, end, labels[name]) for start, end, name in tracks]

    def _transcribe(self, waveform, target, **options):
        from faster_whisper import WhisperModel

        with self.whisper_lock:
            # Giải phóng model cũ trước khi nạp để hạn chế VRAM.
            if self.whisper is None or target != self.loaded_model:
                self.whisper = None
                self.loaded_model = target
                self.whisper = WhisperModel(target, device=self.settings.stt_device,
                                            compute_type=self.settings.stt_compute_type)
            segments = iter(self.whisper.transcribe(waveform, language="vi", condition_on_previous_text=False,
                                                    **options)[0])
        while True:
            with self.whisper_lock:
                segment = next(segments, None)
            if segment is None:
                return
            yield segment
            # threading.Lock không xếp hàng: nhường một nhịp để luồng đang họp lấy được khóa.
            time.sleep(0.005)

    def recognize(self, chunks, voices, partial, model=None):
        waveform = np.frombuffer(b"".join(c.pcm for c in chunks), dtype="<i2").astype("float32") / 32768
        origin = chunks[0].start
        turns = []
        guess = None
        if voices is not None and not partial:
            turns = self._diarize(waveform, voices)
            if not turns:
                if turns is not None and voices.allow_silence:
                    # File nhập có thể chứa cả một cửa sổ im lặng.
                    return []
                # Câu quá ngắn hoặc bộ tách đang bận: vẫn ra chữ, tạm gán cho người vừa nói.
                turns, guess = [], voices.last
        options = dict(beam_size=1 if partial else 3, word_timestamps=bool(turns))
        if guess is not None and not voices.live:
            # Sau họp không có VAD của luồng trực tiếp chặn trước, tự lọc im lặng để Whisper không bịa chữ.
            options["vad_filter"] = True
        result = []
        for seg in self._transcribe(waveform, model or self.settings.stt_model, **options):
            if invented(seg.text, seg.no_speech_prob):
                continue
            confidence = min(1.0, math.exp(min(0, seg.avg_logprob)))
            if not turns:
                if seg.text.strip():
                    result.append(WordGroup(origin + round(seg.start*1000), origin + round(seg.end*1000),
                                            seg.text.strip(), confidence, guess))
                continue
            # Chỉ gộp từ trong cùng một câu của Whisper. Gộp qua nhiều câu thì cả buổi một người nói thành một đoạn duy
            # nhất: không nghe lại được từng câu, bằng chứng của biên bản trỏ về cả buổi.
            first = len(result)
            for word in seg.words or ():
                # Gán theo khoảng chồng lấn của từng từ, kể cả khi đổi người giữa một câu Whisper.
                _, _, label = max(turns, key=lambda t: min(t[1], word.end) - max(t[0], word.start))
                start, end = origin + round(word.start*1000), origin + round(word.end*1000)
                if len(result) > first and result[-1].voice == label:
                    prev = result.pop()
                    result.append(WordGroup(prev.start, end, prev.text + word.word, confidence, label))
                else:
                    result.append(WordGroup(start, end, word.word.lstrip(), confidence, label))
        return result


class Utterances:
    def __init__(self):
        self.vad = webrtcvad.Vad(2)
        self.chunks: list[Chunk] = []
        self.last_speech = None

    def push(self, chunk):
        last = None
        for i in range(0, len(chunk.pcm), 640):
            block = chunk.pcm[i:i + 640].ljust(640, b"\0")
            if self.vad.is_speech(block, 16000):
                last = chunk.start + i // 32 + 20
        self.chunks.append(chunk)
        if last is not None:
            self.last_speech = min(last, chunk.end)
        return (self.last_speech is None or chunk.end - self.last_speech >= 400
                or chunk.end - self.chunks[0].start >= 12000)

    def take(self):
        chunks, speech = self.chunks, self.last_speech is not None
        self.chunks, self.last_speech = [], None
        return chunks, speech

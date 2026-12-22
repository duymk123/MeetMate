import asyncio
import logging
from contextlib import nullcontext

from app.live.segments import save_segments
from app.live.speech import Utterances

log = logging.getLogger(__name__)


class Transcriber:
    def __init__(self, engine, sessions, stream, send):
        self.engine, self.sessions, self.stream, self.send = engine, sessions, stream, send
        self.turn = Utterances()
        self.room = None if stream.mode == "PER_DEVICE" else engine.join_mixed(stream.meeting)
        self.queue = asyncio.Queue(maxsize=3)
        self.partial = None
        self.lagging = False
        self.closed = False
        self.worker = asyncio.create_task(self._work())

    async def _status(self, lag):
        if not self.closed and self.lagging != lag:
            self.lagging = lag
            await self.send({"type": "status", "transcriptionLagging": lag})

    async def push(self, chunk):
        if self.turn.chunks and abs(chunk.start - self.turn.chunks[-1].end) > 1:
            await self.flush()
        if self.turn.push(chunk):
            await self.flush()
        elif (self.partial is None or self.partial.done()) and not self.engine.slot.locked() and self.queue.empty():
            self.partial = asyncio.create_task(self._preview(list(self.turn.chunks)))
        elif not self.queue.empty():
            # Chỉ có câu đã nói xong phải chờ mới là chậm (A7). Bỏ bớt một bản chữ mờ thì không.
            await self._status(True)

    async def _preview(self, chunks):
        try:
            async with self.engine.slot:
                words = await asyncio.to_thread(self.engine.recognize, chunks, None, True, self.stream.stt_model)
            if words and not self.closed and self.turn.chunks and chunks[0] == self.turn.chunks[0]:
                await self.send({"type": "partial", "startMs": chunks[0].start,
                                 "text": " ".join(w.text for w in words)})
        except Exception as error:
            log.warning("Không thể tạo phiên âm tạm (%s)", type(error).__name__)
            await self._status(True)

    async def flush(self):
        if not self.turn.chunks:
            return
        job = self.turn.take()
        if self.queue.full():
            # Audio đã bền vững; giữ transcribed=FALSE cho bước phiên âm bù.
            await self._status(True)
        else:
            self.queue.put_nowait(job)

    async def _work(self):
        while (job := await self.queue.get()) is not None:
            chunks, speech = job
            try:
                words = []
                async with (self.room.lock if self.room else nullcontext()):
                    if speech:
                        async with self.engine.slot:
                            voices = self.room.voices if self.room else None
                            words = await asyncio.to_thread(self.engine.recognize, chunks, voices, False, self.stream.stt_model)
                    await save_segments(self.sessions, self.stream, chunks, words, self.room.labels if self.room else {})
                # Đuổi kịp thì tắt báo chậm, kể cả khi còn khúc cũ chờ phiên âm bù sau họp.
                if self.queue.empty():
                    await self._status(False)
            except Exception as error:
                log.warning("Khúc audio chờ phiên âm bù (%s)", type(error).__name__)
                await self._status(True)

    async def finish(self):
        self.closed = True
        await self.flush()
        await self.queue.put(None)
        try:
            await self.worker
            if self.partial:
                await self.partial
        finally:
            if self.room:
                self.engine.leave_mixed(self.stream.meeting)

"""Đo STT trên WAV có lời chuẩn. Chạy từ ai-service bằng python -m scripts.benchmark_stt."""
import argparse
import re
import statistics
import subprocess
import threading
import time
import unicodedata
import wave
from pathlib import Path

from app.config import Settings
from app.live.speech import SpeechEngine, Voices
from app.live.store import Chunk


def tokens(value):
    return re.findall(r"[^\W_]+", unicodedata.normalize("NFC", value.casefold()))


def edits(reference, hypothesis):
    previous = list(range(len(hypothesis) + 1))
    for i, expected in enumerate(reference, 1):
        row = [i]
        for j, actual in enumerate(hypothesis, 1):
            row.append(min(row[-1] + 1, previous[j] + 1, previous[j-1] + (expected != actual)))
        previous = row
    return previous[-1]


def samples(folder):
    references = (folder / "reference.txt").read_text(encoding="utf-8-sig").splitlines()
    if not references:
        raise ValueError("Thiếu lời chuẩn")
    for index, sentence in enumerate(references, 1):
        with wave.open(str(folder / f"{index}.wav"), "rb") as audio:
            if (audio.getnchannels(), audio.getframerate(), audio.getsampwidth()) != (1, 16000, 2):
                raise ValueError("Cần WAV PCM 16 kHz mono 16 bit")
            pcm = audio.readframes(audio.getnframes())
        if not pcm or not tokens(sentence):
            raise ValueError(f"Mẫu {index} thiếu audio hoặc lời chuẩn")
        yield Chunk(str(index), 0, round(len(pcm) / 32), pcm), tokens(sentence)


def run(folder, mixed, repeats, partial=False):
    settings = Settings(stt_device="cuda", stt_compute_type="int8")
    engine = SpeechEngine(settings)
    voices = Voices() if mixed else None
    clips = list(samples(folder))
    print("STT:", settings.stt_model, "INT8, beam:", 1 if partial else 3,
          "tách giọng:", settings.diarization_device if mixed else "tắt")
    # Đo toàn GPU vì bộ nhớ của CTranslate2 nằm ngoài bộ đếm của PyTorch.
    memory = []
    monitor = subprocess.Popen(["nvidia-smi", "-i", "0", "--query-gpu=memory.used",
                                "--format=csv,noheader,nounits", "-lms", "50"],
                               stdout=subprocess.PIPE, text=True)

    def collect():
        for line in monitor.stdout:
            if line.strip().isdigit():
                memory.append(int(line))

    reader = threading.Thread(target=collect, daemon=True)
    reader.start()
    try:
        for _ in range(100):
            if memory:
                break
            time.sleep(0.05)
        if not memory:
            raise RuntimeError("Không lấy được VRAM từ nvidia-smi")
        start = time.perf_counter()
        engine.recognize([clips[0][0]], voices, partial)
        print(f"Lần đầu {time.perf_counter()-start:.3f} s")
        errors = total = 0
        for clip, reference in clips:
            latency = []
            counts = []
            for _ in range(repeats):
                start = time.perf_counter()
                words = engine.recognize([clip], voices, partial)
                latency.append(round((time.perf_counter()-start)*1000))
                counts.append(edits(reference, tokens(" ".join(w.text for w in words))))
            errors += sum(counts)
            total += repeats * len(reference)
            print(f"{clip.id}.wav {clip.end} ms, STT {latency} ms, trung vị {statistics.median(latency)} ms,"
                  f" lỗi {counts} trên {len(reference)} từ mỗi lượt")
        print(f"WER {errors}/{total} = {errors/total:.2%}")
    finally:
        monitor.terminate()
        monitor.wait()
        reader.join()
        if memory:
            print(f"VRAM nền {memory[0]}, đỉnh {max(memory)}, tăng {max(memory)-memory[0]} MiB")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("folder", type=Path)
    mode = parser.add_mutually_exclusive_group()
    mode.add_argument("--mixed", action="store_true", help="Chạy thêm pyannote trên từng đoạn")
    mode.add_argument("--partial", action="store_true", help="Đo cấu hình bản tạm với beam_size=1")
    parser.add_argument("--repeats", type=int, default=5)
    args = parser.parse_args()
    if args.repeats < 1:
        parser.error("Số lượt phải dương")
    run(args.folder, args.mixed, args.repeats, args.partial)

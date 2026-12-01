from http.server import BaseHTTPRequestHandler, HTTPServer
from io import BytesIO
import logging

import av
import numpy as np
from faster_whisper import WhisperModel


MAX_BYTES = 50 * 1024 * 1024
SAMPLE_RATE = 16_000
MAX_SAMPLES = 15 * 60 * SAMPLE_RATE


class DurationLimit(Exception):
    pass


def decode_audio(data):
    resampler = av.AudioResampler(format="flt", layout="mono", rate=SAMPLE_RATE)
    chunks = []
    samples = 0

    def collect(frames):
        nonlocal samples
        for frame in frames:
            samples += frame.samples
            if samples > MAX_SAMPLES:
                raise DurationLimit
            chunks.append(frame.to_ndarray().reshape(-1))

    with av.open(BytesIO(data)) as source:
        if not source.streams.audio:
            raise ValueError("Audio stream missing")
        for frame in source.decode(audio=0):
            collect(resampler.resample(frame))
        collect(resampler.resample(None))
    if not chunks:
        raise ValueError("Empty audio")
    return np.concatenate(chunks)


class Handler(BaseHTTPRequestHandler):
    def do_POST(self):
        if self.path != "/transcribe":
            self.send_error(404)
            return
        try:
            length = int(self.headers.get("Content-Length", "0"))
        except ValueError:
            self.send_error(400)
            return
        if not 0 < length <= MAX_BYTES:
            self.send_error(413)
            return
        self.connection.settimeout(30)
        try:
            audio = decode_audio(self.rfile.read(length))
        except DurationLimit:
            self.send_error(413)
            return
        except (av.error.FFmpegError, ValueError):
            self.send_error(422)
            return
        except Exception:
            logging.exception("Falha ao decodificar o áudio")
            self.send_error(500)
            return
        try:
            segments, _ = self.server.model.transcribe(audio, beam_size=3, vad_filter=True)
            result = "\n".join(segment.text.strip() for segment in segments if segment.text.strip())
        except Exception:
            logging.exception("Falha na inferência da transcrição")
            self.send_error(500)
            return
        body = result.encode("utf-8")
        self.send_response(200)
        self.send_header("Content-Type", "text/plain; charset=utf-8")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)


if __name__ == "__main__":
    model = WhisperModel("/opt/whisper-base", device="cpu", compute_type="int8", cpu_threads=2, local_files_only=True)
    with HTTPServer(("0.0.0.0", 8090), Handler) as server:
        server.model = model
        server.serve_forever()

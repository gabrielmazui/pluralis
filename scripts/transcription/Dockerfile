FROM python:3.12-slim

ENV PYTHONUNBUFFERED=1 PIP_NO_CACHE_DIR=1 HF_HUB_DISABLE_XET=1
WORKDIR /app
RUN pip install faster-whisper==1.2.1
RUN python -c "from faster_whisper.utils import download_model; download_model('base', output_dir='/opt/whisper-base')"
COPY --chmod=644 server.py ./
USER 65534:65534
CMD ["python", "/app/server.py"]

FROM ollama/ollama:0.13.5

ENV OLLAMA_NO_CLOUD=1 OLLAMA_NUM_PARALLEL=1
ARG REPORT_AI_MODEL=qwen3:4b
RUN ollama serve >/tmp/ollama-build.log 2>&1 & \
    server=$!; \
    trap 'kill "$server" 2>/dev/null || true' EXIT; \
    for attempt in $(seq 1 30); do ollama list >/dev/null 2>&1 && break; sleep 1; done; \
    ollama pull "$REPORT_AI_MODEL"

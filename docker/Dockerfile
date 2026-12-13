FROM python:3.11-slim

RUN apt-get update \
    && apt-get install -y --no-install-recommends zstd imagemagick ca-certificates \
    && rm -rf /var/lib/apt/lists/*

WORKDIR /app
COPY server/ /app/

ENV AURORA_DATA=/data \
    AURORA_PORT=8791 \
    PYTHONUNBUFFERED=1

VOLUME ["/data"]
EXPOSE 8791
CMD ["python3", "/app/server.py"]

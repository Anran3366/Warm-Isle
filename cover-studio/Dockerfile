FROM python:3.11-slim

ENV DEBIAN_FRONTEND=noninteractive \
    PYTHONUNBUFFERED=1 \
    PIP_NO_CACHE_DIR=1 \
    PIP_DISABLE_PIP_VERSION_CHECK=1 \
    OMP_NUM_THREADS=2 \
    MKL_NUM_THREADS=2 \
    OPENBLAS_NUM_THREADS=2 \
    NUMEXPR_NUM_THREADS=2

RUN sed -i 's|deb.debian.org|mirrors.tencent.com|g' /etc/apt/sources.list.d/debian.sources /etc/apt/sources.list 2>/dev/null || true \
 && apt-get update \
 && apt-get install -y --no-install-recommends ffmpeg libsndfile1 ca-certificates curl util-linux \
 && rm -rf /var/lib/apt/lists/*

ARG TORCH_VERSION=2.4.1
RUN pip install --index-url https://mirrors.cloud.tencent.com/pypi/simple \
        --trusted-host mirrors.cloud.tencent.com \
        --find-links https://mirrors.aliyun.com/pytorch-wheels/cpu/ \
        torch==${TORCH_VERSION} torchaudio==${TORCH_VERSION}

COPY requirements.txt /tmp/requirements.txt
RUN pip install --index-url https://mirrors.cloud.tencent.com/pypi/simple \
        --trusted-host mirrors.cloud.tencent.com -r /tmp/requirements.txt

WORKDIR /app
COPY app /app

EXPOSE 34001
CMD ["uvicorn", "server:app", "--host", "0.0.0.0", "--port", "34001", "--workers", "1", "--timeout-keep-alive", "75"]

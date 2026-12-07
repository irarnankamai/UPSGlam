
FROM nvidia/cuda:12.8.1-devel-ubuntu22.04@sha256:a99a1860ba8e2916e5c3e73b72ec4c4301653a84586e05bfc9a2aa2d58027e97

LABEL org.opencontainers.image.title="UPSGlam GPU Service"
LABEL org.opencontainers.image.description="Servicio REST de procesamiento paralelo CUDA"
LABEL org.opencontainers.image.version="1.2.0"

ENV DEBIAN_FRONTEND=noninteractive \
    PYTHONUNBUFFERED=1 \
    PYTHONDONTWRITEBYTECODE=1 \
    CUDA_HOME=/usr/local/cuda \
    PIP_NO_CACHE_DIR=1

WORKDIR /app

# Dependencias del sistema.
RUN apt-get update && apt-get install -y \
    python3 \
    python3-dev \
    python3-pip \
    build-essential \
    ca-certificates \
    && rm -rf /var/lib/apt/lists/*

# Herramientas Python.
RUN python3 -m pip install \
    pip==25.1.1 \
    setuptools==80.9.0 \
    wheel==0.45.1

# Dependencias verificadas y REST.
COPY requirements.txt requirements-gpu.lock.txt ./

RUN python3 -m pip install -r requirements.txt \
    && python3 -m pip check

# Codigo fuente.
COPY app/ ./app/
COPY kernels/ ./kernels/
COPY scripts/ ./scripts/
COPY tests/ ./tests/

# Recurso institucional.
COPY assets/institutional/ ./assets/institutional/

RUN mkdir -p assets/input assets/output

# Puerto REST.
EXPOSE 8000

# Comprobacion del servicio.
HEALTHCHECK --interval=30s --timeout=5s --start-period=120s --retries=3 \
    CMD python3 -c "import urllib.request; urllib.request.urlopen('http://127.0.0.1:8000/health', timeout=3).read()" || exit 1

# Un solo proceso para el motor CUDA.
CMD ["python3", "-m", "uvicorn", "app.main:app", "--host", "0.0.0.0", "--port", "8000", "--workers", "1"]

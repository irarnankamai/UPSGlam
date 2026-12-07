FROM python:3.12.16-slim

ENV PYTHONUNBUFFERED=1 \
    PYTHONDONTWRITEBYTECODE=1 \
    MPLBACKEND=Agg

WORKDIR /analysis

COPY requirements.lock.txt .

RUN python -m pip install --no-cache-dir -r requirements.lock.txt

COPY consolidate_results.py .

ENTRYPOINT ["python", "/analysis/consolidate_results.py"]
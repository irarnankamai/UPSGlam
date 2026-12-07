
import os
import json
import base64
import hashlib
import math

from pathlib import Path
from io import BytesIO
from uuid import uuid4
from time import perf_counter
from threading import Barrier
from concurrent.futures import ThreadPoolExecutor

import httpx
import pytest

from PIL import Image


ROOT = Path(__file__).resolve().parents[1]

BASE_URL = os.getenv(
    "TEST_BASE_URL",
    "http://127.0.0.1:8000"
)

API_KEY = os.environ["INTERNAL_API_KEY"]

ENDPOINT = f"{BASE_URL}/api/v1/process"

IMAGE_BYTES = (
    ROOT / "assets" / "input" / "original.jpg"
).read_bytes()

OUTPUT_DIR = ROOT / "assets" / "output"

USER_A = str(uuid4())
USER_B = str(uuid4())

FILTERS = {
    "mean": "01_mean.png",
    "sharpen": "02_sharpen.png",
    "laplacian": "03_laplacian.png",
    "gaussian": "04_gaussian.png",
    "sepia": "05_sepia.png",
    "ups": "06_ups.png"
}


def send_request(
    filter_name="mean",
    image_bytes=IMAGE_BYTES,
    api_key=API_KEY,
    user_id=USER_A,
    request_id=None,
    extra=None,
    filename="original.jpg",
    content_type="image/jpeg"
):

    request_id = (
        str(uuid4())
        if request_id is None
        else request_id
    )

    headers = {}

    if api_key is not None:

        headers["X-Internal-API-Key"] = api_key

    data = {
        "filter": filter_name,
        "request_id": request_id,
        "user_id": user_id
    }

    if extra:
        data.update(extra)

    files = {
        "image": (
            filename,
            image_bytes,
            content_type
        )
    }

    start = perf_counter()

    response = httpx.post(
        ENDPOINT,
        headers=headers,
        data=data,
        files=files,
        timeout=120.0
    )

    elapsed_ms = (
        perf_counter() - start
    ) * 1000

    return response, request_id, elapsed_ms


def validate_success(
    response,
    request_id,
    user_id,
    filter_name
):

    assert response.status_code == 200, (
        response.text[:500]
    )

    result = response.json()

    assert result["status"] == "SUCCESS"
    assert result["request_id"] == request_id
    assert result["user_id"] == user_id
    assert result["filter"] == filter_name
    assert result["content_type"] == "image/png"

    raw = base64.b64decode(
        result["image_base64"],
        validate=True
    )

    actual_hash = hashlib.sha256(raw).hexdigest()

    assert actual_hash == result["sha256"]

    assert len(raw) == result["output_bytes"]

    reference = (
        OUTPUT_DIR / FILTERS[filter_name]
    ).read_bytes()

    reference_hash = hashlib.sha256(
        reference
    ).hexdigest()

    assert actual_hash == reference_hash

    metrics = result["metrics"]

    with Image.open(BytesIO(raw)) as image:

        image.load()

        assert image.format == "PNG"

        assert image.size == (
            metrics["width"],
            metrics["height"]
        )

    assert metrics["filter"] == filter_name
    assert metrics["status"] == "SUCCESS"

    assert metrics["width"] == 415
    assert metrics["height"] == 739

    assert metrics["block"] == [16, 16, 1]

    assert metrics["grid"] == [26, 47, 1]

    assert metrics["total_threads"] == (
        math.prod(metrics["block"])
        * math.prod(metrics["grid"])
    )

    assert metrics["total_threads"] == 312832

    assert math.isfinite(metrics["kernel_ms"])

    assert metrics["kernel_ms"] >= 0

    assert math.isfinite(metrics["processing_ms"])

    assert metrics["processing_ms"] >= 0

    if filter_name == "ups":

        assert metrics["logo_width"] == 103
        assert metrics["logo_height"] == 31

        assert metrics["offset_x"] == 304
        assert metrics["offset_y"] == 700

        assert metrics["opacity"] == pytest.approx(
            0.85
        )

    return {
        "request_id": request_id,
        "user_id": user_id,
        "filter": filter_name,
        "sha256": actual_hash,
        "reference_match": True,
        "metrics": metrics
    }


@pytest.mark.parametrize(
    "filter_name",
    list(FILTERS.keys())
)
def test_valid_filters(filter_name):

    response, request_id, elapsed = send_request(
        filter_name=filter_name
    )

    result = validate_success(
        response,
        request_id,
        USER_A,
        filter_name
    )

    result["http_ms"] = elapsed

    print(json.dumps(result, indent=2))


def test_missing_key():

    response, _, _ = send_request(
        api_key=None
    )

    assert response.status_code == 401


def test_invalid_key():

    response, _, _ = send_request(
        api_key="invalid-test-key"
    )

    assert response.status_code == 401


def test_invalid_filter():

    response, _, _ = send_request(
        filter_name="invalid"
    )

    assert response.status_code == 422


def test_empty_image():

    response, _, _ = send_request(
        image_bytes=b""
    )

    assert response.status_code == 400


def test_corrupted_image():

    response, _, _ = send_request(
        image_bytes=b"not-a-valid-image"
    )

    assert response.status_code == 400


def test_unsupported_format():

    buffer = BytesIO()

    Image.new(
        "RGB",
        (10, 10),
        (100, 150, 200)
    ).save(buffer, format="GIF")

    response, _, _ = send_request(
        image_bytes=buffer.getvalue(),
        filename="invalid.gif",
        content_type="image/gif"
    )

    assert response.status_code == 415


def test_invalid_uuid():

    response, _, _ = send_request(
        request_id="invalid-uuid"
    )

    assert response.status_code == 422


def test_invalid_opacity():

    response, _, _ = send_request(
        filter_name="ups",
        extra={"opacity": "1.5"}
    )

    assert response.status_code == 422


def test_invalid_logo_width():

    response, _, _ = send_request(
        filter_name="ups",
        extra={"logo_width": "0.90"}
    )

    assert response.status_code == 422


def test_incompatible_parameter():

    response, _, _ = send_request(
        filter_name="gaussian",
        extra={"opacity": "0.5"}
    )

    assert response.status_code == 400


def test_file_too_large():

    response, _, _ = send_request(
        image_bytes=b"x" * (
            20 * 1024 * 1024 + 1
        )
    )

    assert response.status_code == 413


def test_request_too_large():

    response, _, _ = send_request(
        image_bytes=b"x" * (
            22 * 1024 * 1024
        )
    )

    assert response.status_code == 413


def concurrent_request(index, barrier):

    filter_name = list(FILTERS)[
        index % len(FILTERS)
    ]

    user_id = (
        USER_A
        if index % 2 == 0
        else USER_B
    )

    barrier.wait(timeout=30)

    response, request_id, elapsed = send_request(
        filter_name=filter_name,
        user_id=user_id
    )

    record = {
        "request_id": request_id,
        "user_id": user_id,
        "filter": filter_name,
        "http_status": response.status_code,
        "http_ms": elapsed
    }

    if response.status_code == 200:

        result = validate_success(
            response,
            request_id,
            user_id,
            filter_name
        )

        record.update(result)

    elif response.status_code == 429:

        assert (
            response.json()["detail"]["code"]
            == "SERVICE_BUSY"
        )

    else:

        pytest.fail(
            f"Respuesta inesperada: "
            f"{response.status_code}"
        )

    return record


def execute_concurrent_requests(count):

    barrier = Barrier(count)

    with ThreadPoolExecutor(
        max_workers=count
    ) as executor:

        futures = [
            executor.submit(
                concurrent_request,
                index,
                barrier
            )
            for index in range(count)
        ]

        results = [
            future.result()
            for future in futures
        ]

    print(json.dumps(results, indent=2))

    return results


def test_concurrent_requests():

    results = execute_concurrent_requests(4)

    assert all(
        item["http_status"] == 200
        for item in results
    )

    assert len({
        item["request_id"]
        for item in results
    }) == 4

    assert len({
        item["user_id"]
        for item in results
    }) == 2


def test_saturation():

    results = execute_concurrent_requests(16)

    successful = sum(
        item["http_status"] == 200
        for item in results
    )

    rejected = sum(
        item["http_status"] == 429
        for item in results
    )

    print(json.dumps({
        "total_requests": len(results),
        "successful": successful,
        "rejected": rejected,
        "unexpected_errors": 0,
        "saturation_observed": rejected > 0
    }, indent=2))

    assert successful > 0

    assert successful + rejected == 16

    if rejected == 0:

        pytest.skip(
            "No se alcanzo la saturacion; "
            "se requiere otra prueba controlada"
        )


def test_recovery():

    health = httpx.get(
        f"{BASE_URL}/health",
        timeout=30
    )

    assert health.status_code == 200

    assert health.json()["gpu_ready"] is True

    response, request_id, _ = send_request(
        filter_name="gaussian",
        user_id=USER_B
    )

    validate_success(
        response,
        request_id,
        USER_B,
        "gaussian"
    )


"""
UPSGlam - Preparacion de datos de prueba para Storage.

Utiliza resultados CUDA previamente validados.
No imprime credenciales ni tokens.
"""

import hashlib
import json
import math
import os
import sys
import uuid

from pathlib import Path
from datetime import datetime, timezone
from urllib.request import Request, urlopen
from urllib.error import HTTPError

from PIL import Image, ImageOps


# =========================================================
# CONFIGURACION
# =========================================================

ROOT = Path(__file__).resolve().parents[1]

ASSETS = Path("/gpu-assets")

INPUT = ASSETS / "input" / "original.jpg"
OUTPUT = ASSETS / "output"

MANIFEST = ROOT / "seeds" / "storage_fixture.json"

URL = os.environ["SUPABASE_URL"].rstrip("/")
PUBLIC_KEY = os.environ["SUPABASE_PUBLISHABLE_KEY"]
SECRET_KEY = os.environ["SUPABASE_SECRET_KEY"]

GPU_NAME = "NVIDIA GeForce RTX 3070"

USERS = [
    {
        "label": "A",
        "email": os.environ["TEST_USER_A_EMAIL"],
        "password": os.environ["TEST_USER_A_PASSWORD"],
        "filter": "gaussian"
    },
    {
        "label": "B",
        "email": os.environ["TEST_USER_B_EMAIL"],
        "password": os.environ["TEST_USER_B_PASSWORD"],
        "filter": "ups"
    }
]


# =========================================================
# FUNCIONES AUXILIARES
# =========================================================

def now():
    return datetime.now(timezone.utc).isoformat()


def sha256(data):
    return hashlib.sha256(data).hexdigest()


def require(condition, message):
    if not condition:
        raise RuntimeError(message)


def request(
    method,
    path,
    payload=None,
    admin=False,
    token=None,
    binary=None,
    content_type="application/json"
):

    key = SECRET_KEY if admin else PUBLIC_KEY

    headers = {
        "apikey": key,
        "Accept": "application/json",
        "Content-Type": content_type
    }

    if token:
        headers["Authorization"] = f"Bearer {token}"

    if admin and method in ("POST", "PATCH", "DELETE"):
        headers["Prefer"] = "return=representation"

    body = binary

    if payload is not None:
        body = json.dumps(payload).encode("utf-8")

    req = Request(
        URL + path,
        data=body,
        headers=headers,
        method=method
    )

    try:
        with urlopen(req, timeout=60) as response:
            return response.status, response.read()

    except HTTPError as error:
        return error.code, error.read()


def expect(status, allowed, operation):

    require(
        status in allowed,
        f"{operation}: HTTP {status}"
    )


def save_manifest(manifest):

    MANIFEST.write_text(
        json.dumps(manifest, indent=2),
        encoding="utf-8"
    )


# =========================================================
# AUTENTICACION
# =========================================================

def login(user):

    status, raw = request(
        "POST",
        "/auth/v1/token?grant_type=password",
        payload={
            "email": user["email"],
            "password": user["password"]
        }
    )

    expect(status, (200,), "Inicio de sesion")

    session = json.loads(raw)

    return session["user"]["id"]


# =========================================================
# OPERACIONES ADMINISTRATIVAS
# =========================================================

def insert(table, payload):

    status, raw = request(
        "POST",
        f"/rest/v1/{table}",
        payload=payload,
        admin=True
    )

    expect(status, (201,), f"INSERT {table}")

    rows = json.loads(raw)

    require(
        isinstance(rows, list) and len(rows) == 1,
        f"Registro no confirmado: {table}"
    )

    return rows[0]


def update_job(job_id, payload):

    status, raw = request(
        "PATCH",
        f"/rest/v1/processing_jobs?id=eq.{job_id}",
        payload=payload,
        admin=True
    )

    expect(status, (200,), "Actualizar procesamiento")

    rows = json.loads(raw)

    require(
        len(rows) == 1,
        "Procesamiento no encontrado"
    )

    return rows[0]


def upload(bucket, path, data, content_type):

    status, _ = request(
        "POST",
        f"/storage/v1/object/{bucket}/{path}",
        binary=data,
        content_type=content_type,
        admin=True
    )

    expect(status, (200, 201), f"Upload {bucket}")


def verify_empty_tables():

    for table in (
        "images",
        "processing_jobs",
        "posts",
        "likes",
        "comments"
    ):

        status, raw = request(
            "GET",
            f"/rest/v1/{table}?select=*&limit=1",
            admin=True
        )

        expect(status, (200,), f"Consultar {table}")

        require(
            json.loads(raw) == [],
            f"La tabla {table} contiene registros previos"
        )


# =========================================================
# VALIDACION DE ARCHIVOS Y METRICAS
# =========================================================

def validate_assets():

    original = INPUT.read_bytes()

    require(
        0 < len(original) <= 20971520,
        "Tamano original no permitido"
    )

    with Image.open(INPUT) as image:

        require(
            image.format == "JPEG",
            "El original debe ser JPEG"
        )

        width, height = ImageOps.exif_transpose(image).size

    require(
        1 <= width <= 4096 and 1 <= height <= 4096,
        "Dimensiones no permitidas"
    )

    metrics = json.loads(
        (OUTPUT / "metrics.json").read_text(
            encoding="utf-8"
        )
    )

    selected = {}

    for name in ("gaussian", "ups"):

        metric = next(
            item for item in metrics
            if item["filter"] == name
        )

        result_path = OUTPUT / metric["output_file"]
        result = result_path.read_bytes()

        require(
            metric["status"] == "SUCCESS",
            "Procesamiento no exitoso"
        )

        require(
            metric["file_validation"] == "PASS",
            "Archivo no validado"
        )

        require(
            sha256(result) == metric["sha256"],
            "SHA256 de salida incorrecto"
        )

        require(
            len(result) == metric["output_bytes"],
            "Tamano de salida incorrecto"
        )

        require(
            0 < len(result) <= 52428800,
            "Resultado demasiado grande"
        )

        require(
            metric["width"] == width
            and metric["height"] == height,
            "Dimensiones incompatibles"
        )

        require(
            math.prod(metric["block"])
            * math.prod(metric["grid"])
            == metric["total_threads"],
            "Numero de hilos incorrecto"
        )

        for field in ("kernel_ms", "processing_ms"):

            require(
                math.isfinite(metric[field])
                and metric[field] >= 0,
                f"Metrica invalida: {field}"
            )

        with Image.open(result_path) as image:

            require(
                image.format == "PNG"
                and image.size == (width, height),
                "Resultado PNG incorrecto"
            )

            image.load()

        if name == "ups":

            require(
                metric["overlay_validation"] == "PASS"
                and metric["outside_region_preserved"]
                and metric["overlay_max_error"] <= 1e-4,
                "Validacion institucional incorrecta"
            )

        selected[name] = (metric, result)

        print(f"[PASS] Archivo y metricas: {name}")

    return original, width, height, selected


# =========================================================
# CREACION DE REGISTROS
# =========================================================

def create_fixture(
    user,
    user_id,
    original,
    width,
    height,
    metric,
    result,
    manifest
):

    image_id = str(uuid.uuid4())
    job_id = str(uuid.uuid4())

    original_path = (
        f"{user_id}/{image_id}/original.jpg"
    )

    result_path = (
        f"{user_id}/{job_id}/result.png"
    )

    entry = {
        "label": user["label"],
        "user_id": user_id,
        "image_id": image_id,
        "job_id": job_id,
        "filter": user["filter"],
        "original_path": original_path,
        "result_path": result_path,
        "original_sha256": sha256(original),
        "result_sha256": sha256(result),
        "kernel_ms": metric["kernel_ms"],
        "status": "CREATING"
    }

    manifest["users"].append(entry)
    save_manifest(manifest)

    # 1. Almacenar imagen original.

    upload(
        "originals",
        original_path,
        original,
        "image/jpeg"
    )

    # 2. Registrar imagen original.

    insert(
        "images",
        {
            "id": image_id,
            "user_id": user_id,
            "original_name": "original.jpg",
            "storage_path": original_path,
            "content_type": "image/jpeg",
            "size_bytes": len(original),
            "width": width,
            "height": height,
            "sha256": sha256(original)
        }
    )

    # 3. Crear procesamiento PENDING.

    parameters = {
        "source": "validated_cuda_fixture"
    }

    if user["filter"] == "ups":

        for field in (
            "logo_width",
            "logo_height",
            "offset_x",
            "offset_y",
            "opacity"
        ):
            parameters[field] = metric[field]

    insert(
        "processing_jobs",
        {
            "id": job_id,
            "user_id": user_id,
            "image_id": image_id,
            "filter": user["filter"],
            "status": "PENDING",
            "parameters": parameters
        }
    )

    # 4. Cambiar estado a PROCESSING.

    update_job(
        job_id,
        {"status": "PROCESSING"}
    )

    # 5. Almacenar resultado CUDA.

    upload(
        "processed",
        result_path,
        result,
        "image/png"
    )

    # 6. Registrar metricas reales.

    block = metric["block"]
    grid = metric["grid"]

    job = update_job(
        job_id,
        {
            "status": "SUCCESS",
            "width": width,
            "height": height,
            "block_x": block[0],
            "block_y": block[1],
            "block_z": block[2],
            "grid_x": grid[0],
            "grid_y": grid[1],
            "grid_z": grid[2],
            "total_threads": metric["total_threads"],
            "kernel_ms": metric["kernel_ms"],
            "processing_ms": metric["processing_ms"],
            "gpu_name": GPU_NAME,
            "output_path": result_path,
            "output_bytes": len(result),
            "output_sha256": sha256(result)
        }
    )

    require(
        job["status"] == "SUCCESS"
        and job["started_at"] is not None
        and job["finished_at"] is not None,
        "Estado final incorrecto"
    )

    entry["status"] = "SUCCESS"

    save_manifest(manifest)

    print(
        f"[PASS] Usuario {user['label']} | "
        f"Filtro: {user['filter']} | "
        f"Kernel: {metric['kernel_ms']:.6f} ms"
    )


# =========================================================
# PROGRAMA PRINCIPAL
# =========================================================

def main():

    print("=" * 65)
    print("UPSGlam - Preparacion de datos Storage")
    print("=" * 65)
    print("Fecha UTC:", now())

    require(
        SECRET_KEY.startswith("sb_secret_"),
        "Se requiere una clave secreta de Supabase"
    )

    require(
        not MANIFEST.exists(),
        "Ya existe un manifiesto de datos de prueba"
    )

    original, width, height, selected = validate_assets()

    verify_empty_tables()

    print("[PASS] Tablas iniciales vacias")

    identities = [login(user) for user in USERS]

    require(
        identities[0] != identities[1],
        "Los usuarios deben ser diferentes"
    )

    print("[PASS] Identidades independientes")

    manifest = {
        "project": "UPSGlam",
        "created_at": now(),
        "source": "validated_cuda_fixture",
        "users": []
    }

    save_manifest(manifest)

    for user, user_id in zip(USERS, identities):

        metric, result = selected[user["filter"]]

        create_fixture(
            user,
            user_id,
            original,
            width,
            height,
            metric,
            result,
            manifest
        )

    print("\n" + "=" * 65)
    print("Usuarios preparados: 2")
    print("Imagenes originales: 2")
    print("Procesamientos exitosos: 2")
    print("Archivos almacenados: 4")
    print("Manifiesto:", MANIFEST.name)
    print("Validacion: True")
    print("=" * 65)

    return 0


if __name__ == "__main__":

    try:
        sys.exit(main())

    except Exception as error:

        print("Validacion: False")
        print("Tipo de error:", type(error).__name__)

        if isinstance(error, RuntimeError):
            print("Detalle:", str(error))

        sys.exit(1)

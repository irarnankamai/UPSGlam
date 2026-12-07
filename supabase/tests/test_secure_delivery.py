
"""
UPSGlam - Validacion de entrega segura de imagenes.

Migracion 006.
Pruebas de autorizacion RPC, Storage y revocacion.

No imprime credenciales ni tokens.
No elimina imagenes ni procesamientos.
"""

import os
import json
import uuid
import hashlib

from pathlib import Path
from datetime import datetime, timezone
from urllib.request import Request, urlopen
from urllib.error import HTTPError
from urllib.parse import quote


SUPABASE_URL = os.environ["SUPABASE_URL"].rstrip("/")
PUBLISHABLE_KEY = os.environ["SUPABASE_PUBLISHABLE_KEY"]
SECRET_KEY = os.environ["SUPABASE_SECRET_KEY"]

FIXTURE_PATH = (
    Path(__file__).resolve().parents[1]
    / "seeds"
    / "storage_fixture.json"
)

RESULTS = []


def request(method, path, token=None, admin=False,
            payload=None, extra_headers=None):

    headers = {
        "apikey": SECRET_KEY if admin else PUBLISHABLE_KEY,
        "Accept": "application/json",
    }

    if token:
        headers["Authorization"] = f"Bearer {token}"

    if admin and SECRET_KEY.startswith("eyJ"):
        headers["Authorization"] = f"Bearer {SECRET_KEY}"

    data = None

    if payload is not None:
        data = json.dumps(payload).encode("utf-8")
        headers["Content-Type"] = "application/json"

    if extra_headers:
        headers.update(extra_headers)

    req = Request(
        SUPABASE_URL + path,
        data=data,
        headers=headers,
        method=method,
    )

    try:
        with urlopen(req, timeout=30) as response:
            return response.status, response.read(), response.headers

    except HTTPError as error:
        return error.code, error.read(), error.headers


def decode(body):

    if not body:
        return None

    try:
        return json.loads(body.decode("utf-8"))
    except (ValueError, UnicodeDecodeError):
        return None


def login(label):

    status, body, _ = request(
        "POST",
        "/auth/v1/token?grant_type=password",
        payload={
            "email": os.environ[f"TEST_USER_{label}_EMAIL"],
            "password": os.environ[f"TEST_USER_{label}_PASSWORD"],
        },
    )

    data = decode(body)

    if status != 200 or not isinstance(data, dict):
        raise RuntimeError(f"Error de autenticacion: {label}")

    return {
        "id": data["user"]["id"],
        "token": data["access_token"],
    }


def authorize(job_id, user_id, admin=True, token=None):

    status, body, _ = request(
        "POST",
        "/rest/v1/rpc/authorize_processed_download",
        admin=admin,
        token=token,
        payload={
            "p_job_id": job_id,
            "p_user_id": user_id,
        },
    )

    return status, decode(body)


def download(bucket, path, token=None, admin=False,
             bypass=False):

    url = (
        "/storage/v1/object/authenticated/"
        + bucket
        + "/"
        + quote(path, safe="/")
    )

    headers = {}

    if bypass:
        url += "?diagnostic=" + uuid.uuid4().hex
        headers["Cache-Control"] = "no-cache, no-store, max-age=0"
        headers["Pragma"] = "no-cache"

    status, body, response_headers = request(
        "GET",
        url,
        token=token,
        admin=admin,
        extra_headers=headers,
    )

    return {
        "status": status,
        "bytes": len(body),
        "sha256": hashlib.sha256(body).hexdigest(),
        "cache": response_headers.get("CF-Cache-Status"),
        "error": decode(body) if status >= 400 else None,
    }


def denied(response):

    status = response["status"]

    if status in (401, 403, 404):
        return True

    if status == 400:

        error = json.dumps(
            response.get("error"),
            ensure_ascii=False,
        ).lower()

        return any(
            marker in error
            for marker in (
                "not_found",
                "nosuchkey",
                "not found",
                "unauthorized",
                "forbidden",
                "permission denied",
                "access denied",
            )
        )

    return False


def image_valid(response, expected_sha):

    return (
        response["status"] == 200
        and response["sha256"] == expected_sha
    )


def authorized(status, rows, fixture, owner, published):

    return (
        status == 200
        and isinstance(rows, list)
        and len(rows) == 1
        and rows[0]["job_id"] == fixture["job_id"]
        and rows[0]["owner_id"] == fixture["user_id"]
        and rows[0]["storage_path"] == fixture["result_path"]
        and rows[0]["output_sha256"] == fixture["result_sha256"]
        and rows[0]["content_type"] == "image/png"
        and rows[0]["output_bytes"] > 0
        and rows[0]["is_owner"] is owner
        and rows[0]["is_published"] is published
    )


def check(code, description, passed, detail=None):

    result = {
        "test": code,
        "description": description,
        "result": "PASS" if passed else "FAIL",
        "detail": detail,
    }

    RESULTS.append(result)

    print(
        f"[{result['result']}] {code} - {description}"
    )

    if detail is not None:
        print(json.dumps(detail, ensure_ascii=False))

    return passed


def check_download(code, description, bucket, path,
                   token, expected_sha=None, admin=False):

    normal = download(
        bucket, path, token=token, admin=admin
    )

    fresh = download(
        bucket, path, token=token,
        admin=admin, bypass=True
    )

    if expected_sha is None:
        passed = denied(normal) and denied(fresh)
    else:
        passed = (
            image_valid(normal, expected_sha)
            and image_valid(fresh, expected_sha)
        )

    check(
        code,
        description,
        passed,
        {
            "normal": normal,
            "fresh": fresh,
        },
    )


def main():

    print("=" * 65)
    print("UPSGlam - Seguridad de entrega de imagenes")
    print("=" * 65)

    print(
        "Fecha UTC:",
        datetime.now(timezone.utc).isoformat()
    )

    fixture = json.loads(
        FIXTURE_PATH.read_text(encoding="utf-8")
    )

    users = {
        item["label"]: item
        for item in fixture["users"]
    }

    a = users["A"]
    b = users["B"]

    ua = login("A")
    ub = login("B")

    ta = ua["token"]
    tb = ub["token"]

    post_id = None
    cleanup_ok = True

    check(
        "SEC-01", "Autenticacion de A",
        ua["id"] == a["user_id"]
    )

    check(
        "SEC-02", "Autenticacion de B",
        ub["id"] == b["user_id"]
        and ua["id"] != ub["id"]
    )

    if any(r["result"] == "FAIL" for r in RESULTS):
        raise RuntimeError("Identidades incorrectas")

    # Verificar que el procesamiento de prueba
    # no tiene una publicacion previa.

    status, body, _ = request(
        "GET",
        "/rest/v1/posts?select=id&job_id=eq."
        + a["job_id"],
        admin=True,
    )

    if status != 200 or decode(body) != []:
        raise RuntimeError(
            "El procesamiento A debe estar sin publicar"
        )

    try:

        status, rows = authorize(
            a["job_id"], ua["id"]
        )

        check(
            "SEC-03", "RPC autoriza resultado propio de A",
            authorized(status, rows, a, True, False),
            {"http_status": status},
        )

        status, rows = authorize(
            b["job_id"], ub["id"]
        )

        check(
            "SEC-04", "RPC autoriza resultado propio de B",
            authorized(status, rows, b, True, False),
            {"http_status": status},
        )

        status, rows = authorize(
            a["job_id"], ub["id"]
        )

        check(
            "SEC-05", "RPC rechaza resultado privado ajeno",
            status == 200 and rows == [],
            {"http_status": status},
        )

        status, rows = authorize(
            str(uuid.uuid4()), ua["id"]
        )

        check(
            "SEC-06", "RPC rechaza procesamiento inexistente",
            status == 200 and rows == [],
            {"http_status": status},
        )

        status, rows = authorize(
            a["job_id"], str(uuid.uuid4())
        )

        check(
            "SEC-07", "RPC rechaza usuario inexistente",
            status == 200 and rows == [],
            {"http_status": status},
        )

        status, rows = authorize(
            a["job_id"], ua["id"],
            admin=False, token=ta
        )

        check(
            "SEC-08", "Cliente autenticado no ejecuta RPC",
            status in (401, 403),
            {"http_status": status},
        )

        status, rows = authorize(
            a["job_id"], ua["id"],
            admin=False
        )

        check(
            "SEC-09", "Cliente anonimo no ejecuta RPC",
            status in (401, 403),
            {"http_status": status},
        )

        check_download(
            "SEC-10", "A no descarga directamente su resultado",
            "processed", a["result_path"], ta
        )

        check_download(
            "SEC-11", "B no descarga directamente su resultado",
            "processed", b["result_path"], tb
        )

        check_download(
            "SEC-12", "A no descarga resultado de B",
            "processed", b["result_path"], ta
        )

        check_download(
            "SEC-13", "B no descarga resultado de A",
            "processed", a["result_path"], tb
        )

        check_download(
            "SEC-14", "A conserva acceso a su original",
            "originals", a["original_path"], ta,
            expected_sha=a["original_sha256"]
        )

        check_download(
            "SEC-15", "B conserva acceso a su original",
            "originals", b["original_path"], tb,
            expected_sha=b["original_sha256"]
        )

        check_download(
            "SEC-16", "Servidor descarga resultado de A",
            "processed", a["result_path"], None,
            expected_sha=a["result_sha256"],
            admin=True
        )

        check_download(
            "SEC-17", "Servidor descarga resultado de B",
            "processed", b["result_path"], None,
            expected_sha=b["result_sha256"],
            admin=True
        )

        # Crear una publicacion temporal.

        status, body, _ = request(
            "POST",
            "/rest/v1/posts",
            token=ta,
            payload={
                "user_id": ua["id"],
                "job_id": a["job_id"],
                "caption": "Prueba temporal de entrega segura",
            },
            extra_headers={
                "Prefer": "return=representation"
            },
        )

        rows = decode(body)

        if status != 201 or not rows:
            raise RuntimeError(
                "No se pudo crear la publicacion temporal"
            )

        post_id = rows[0]["id"]

        status, rows = authorize(
            a["job_id"], ub["id"]
        )

        check(
            "SEC-18", "RPC autoriza resultado publicado",
            authorized(status, rows, a, False, True),
            {"http_status": status},
        )

        check_download(
            "SEC-19", "Storage bloquea resultado publicado",
            "processed", a["result_path"], tb
        )

        # Eliminar la publicacion temporal.

        status, body, _ = request(
            "DELETE",
            "/rest/v1/posts?id=eq." + post_id,
            token=ta,
            extra_headers={
                "Prefer": "return=representation"
            },
        )

        if status != 200 or not decode(body):
            raise RuntimeError(
                "No se confirmo la eliminacion"
            )

        status, rows = authorize(
            a["job_id"], ub["id"]
        )

        check(
            "SEC-20", "RPC revoca acceso inmediatamente",
            status == 200 and rows == [],
            {"http_status": status},
        )

        check_download(
            "SEC-21", "Antigua ruta HTTP permanece bloqueada",
            "processed", a["result_path"], tb
        )

    finally:

        if post_id is not None:

            try:

                request(
                    "DELETE",
                    "/rest/v1/posts?id=eq." + post_id,
                    token=ta,
                )

                status, body, _ = request(
                    "GET",
                    "/rest/v1/posts?select=id&id=eq." + post_id,
                    admin=True,
                )

                cleanup_ok = (
                    status == 200 and decode(body) == []
                )

            except Exception:
                cleanup_ok = False

        print("\nLimpieza correcta:", cleanup_ok)

    passed = sum(
        r["result"] == "PASS" for r in RESULTS
    )

    failed = len(RESULTS) - passed

    valid = (
        len(RESULTS) == 21
        and failed == 0
        and cleanup_ok
    )

    print("\n" + "=" * 65)
    print("RESUMEN DE SEGURIDAD")
    print("=" * 65)

    print(json.dumps(
        RESULTS,
        indent=2,
        ensure_ascii=False
    ))

    print("\nPruebas esperadas: 21")
    print("Pruebas ejecutadas:", len(RESULTS))
    print("Pruebas aprobadas:", passed)
    print("Pruebas fallidas:", failed)
    print("Limpieza correcta:", cleanup_ok)
    print("Validacion:", valid)
    print("=" * 65)

    return 0 if valid else 1


if __name__ == "__main__":

    try:
        raise SystemExit(main())

    except Exception as error:
        print("ERROR:", type(error).__name__, str(error))
        raise SystemExit(1)

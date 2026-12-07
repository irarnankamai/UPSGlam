
"""
UPSGlam - Pruebas de seguridad de Supabase Storage y RLS.

Objetivos:
- Verificar el aislamiento entre usuarios.
- Validar permisos de lectura y escritura.
- Comprobar la integridad SHA256.
- Verificar el historial privado de procesamiento.
"""

import os
import sys
import json
import hashlib
import urllib.request
import urllib.error

from pathlib import Path
from datetime import datetime, timezone
from urllib.parse import quote


# ============================================================
# 1. CONFIGURACION
# ============================================================

ROOT = Path(__file__).resolve().parents[1]

FIXTURE_PATH = ROOT / "seeds" / "storage_fixture.json"

SUPABASE_URL = os.environ["SUPABASE_URL"].rstrip("/")
PUBLISHABLE_KEY = os.environ["SUPABASE_PUBLISHABLE_KEY"]

EXPECTED_TESTS = 19
TIMEOUT = 60

RESULTS = []


# ============================================================
# 2. FUNCIONES AUXILIARES
# ============================================================

def sha256(data):
    return hashlib.sha256(data).hexdigest()


def request(method, path, token=None, data=None,
            content_type="application/json"):

    headers = {
        "apikey": PUBLISHABLE_KEY,
        "Accept": "*/*",
        "Content-Type": content_type
    }

    if token:
        headers["Authorization"] = f"Bearer {token}"

    if isinstance(data, (dict, list)):
        data = json.dumps(data).encode("utf-8")

    req = urllib.request.Request(
        SUPABASE_URL + path,
        data=data,
        headers=headers,
        method=method
    )

    try:
        with urllib.request.urlopen(
            req,
            timeout=TIMEOUT
        ) as response:

            return response.status, response.read()

    except urllib.error.HTTPError as error:

        return error.code, error.read()

    except urllib.error.URLError as error:

        raise RuntimeError(
            f"Error de conexion: {error.reason}"
        ) from error


def decode_json(data):
    return json.loads(data.decode("utf-8"))


def record(code, description, passed, http_status=None):

    result = "PASS" if passed else "FAIL"

    RESULTS.append({
        "test": code,
        "description": description,
        "http_status": http_status,
        "result": result
    })

    print(
        f"[{result}] {code} - {description}"
        f" | HTTP: {http_status}"
    )


def login(label):

    email = os.environ[f"TEST_USER_{label}_EMAIL"]
    password = os.environ[f"TEST_USER_{label}_PASSWORD"]

    status, body = request(
        "POST",
        "/auth/v1/token?grant_type=password",
        data={
            "email": email,
            "password": password
        }
    )

    if status != 200:
        raise RuntimeError(
            f"No se pudo autenticar usuario {label}: HTTP {status}"
        )

    response = decode_json(body)

    return (
        response["access_token"],
        response["user"]["id"]
    )


def load_fixture():

    if not FIXTURE_PATH.is_file():
        raise FileNotFoundError(
            "No existe seeds/storage_fixture.json"
        )

    fixture = json.loads(
        FIXTURE_PATH.read_text(encoding="utf-8")
    )

    users = {
        user["label"]: user
        for user in fixture["users"]
    }

    if set(users) != {"A", "B"}:
        raise ValueError("Manifiesto de usuarios invalido")

    return users


def download(bucket, path, token=None):

    encoded_path = quote(path, safe="/")

    return request(
        "GET",
        f"/storage/v1/object/authenticated/"
        f"{bucket}/{encoded_path}",
        token=token
    )


def access_denied(status, body):

    if status in (401, 403, 404):
        return True

    # Algunas respuestas de Storage representan
    # errores de permisos mediante HTTP 400.

    if status == 400:

        try:
            payload = decode_json(body)
        except (ValueError, UnicodeDecodeError):
            return False

        message = json.dumps(payload).lower()

        markers = (
            "unauthorized",
            "forbidden",
            "not found",
            "not_found",
            "notfound",
            "access denied",
            "permission denied",
            "row-level security",
            "row level security",
            "invalid jwt",
            "jwt required",
            "missing authorization",
            "authorization header"
        )

        return any(
            marker in message
            for marker in markers
        )

    return False


def check_history(user, token):

    status, body = request(
        "GET",
        "/rest/v1/processing_jobs?select=*",
        token=token
    )

    if status != 200:
        return False, status

    rows = decode_json(body)

    if not isinstance(rows, list) or not rows:
        return False, status

    own_records = all(
        row["user_id"] == user["user_id"]
        for row in rows
    )

    expected_job = any(
        row["id"] == user["job_id"]
        and row["filter"] == user["filter"]
        and row["status"] == "SUCCESS"
        for row in rows
    )

    return own_records and expected_job, status


# ============================================================
# 3. EJECUCION DE PRUEBAS
# ============================================================

def main():

    print("=" * 65)
    print("UPSGlam - Seguridad de Storage y RLS")
    print("=" * 65)

    print(
        "Fecha UTC:",
        datetime.now(timezone.utc).isoformat()
    )

    users = load_fixture()

    user_a = users["A"]
    user_b = users["B"]

    token_a, id_a = login("A")
    token_b, id_b = login("B")

    if id_a != user_a["user_id"]:
        raise RuntimeError("Identidad A incorrecta")

    if id_b != user_b["user_id"]:
        raise RuntimeError("Identidad B incorrecta")

    if id_a == id_b or token_a == token_b:
        raise RuntimeError("Identidades no independientes")

    print("Identidades verificadas: True")
    print()

    # ========================================================
    # 4. DESCARGAS AUTORIZADAS
    # ========================================================

    status_oa, original_a = download(
        "originals",
        user_a["original_path"],
        token_a
    )

    record(
        "ST-01",
        "Usuario A descarga su imagen original",
        status_oa == 200 and len(original_a) > 0,
        status_oa
    )

    status_ob, original_b = download(
        "originals",
        user_b["original_path"],
        token_b
    )

    record(
        "ST-02",
        "Usuario B descarga su imagen original",
        status_ob == 200 and len(original_b) > 0,
        status_ob
    )

    status_ra, result_a = download(
        "processed",
        user_a["result_path"],
        token_a
    )

    record(
        "ST-03",
        "Usuario A descarga su resultado",
        status_ra == 200 and len(result_a) > 0,
        status_ra
    )

    status_rb, result_b = download(
        "processed",
        user_b["result_path"],
        token_b
    )

    record(
        "ST-04",
        "Usuario B descarga su resultado",
        status_rb == 200 and len(result_b) > 0,
        status_rb
    )

    # ========================================================
    # 5. AISLAMIENTO ENTRE USUARIOS
    # ========================================================

    unauthorized_cases = [
        (
            "ST-05",
            "Usuario A no descarga original de B",
            "originals",
            user_b["original_path"],
            token_a
        ),
        (
            "ST-06",
            "Usuario B no descarga original de A",
            "originals",
            user_a["original_path"],
            token_b
        ),
        (
            "ST-07",
            "Usuario A no descarga resultado privado de B",
            "processed",
            user_b["result_path"],
            token_a
        ),
        (
            "ST-08",
            "Usuario B no descarga resultado privado de A",
            "processed",
            user_a["result_path"],
            token_b
        ),
        (
            "ST-09",
            "Usuario anonimo no descarga original",
            "originals",
            user_a["original_path"],
            None
        ),
        (
            "ST-10",
            "Usuario anonimo no descarga resultado",
            "processed",
            user_a["result_path"],
            None
        )
    ]

    for code, description, bucket, path, token in unauthorized_cases:

        status, body = download(bucket, path, token)

        record(
            code,
            description,
            access_denied(status, body),
            status
        )

    # ========================================================
    # 6. PROTECCION CONTRA ESCRITURAS DIRECTAS
    # ========================================================

    if status_oa != 200:
        raise RuntimeError(
            "No se dispone del original para probar escrituras"
        )

    # Se utiliza una ruta exclusiva de prueba.
    # No se modifica el archivo original del usuario.

    import uuid

    probe_id = str(uuid.uuid4())

    probe_path = (
        f"{id_a}/{probe_id}/original.jpg"
    )

    encoded_probe = quote(probe_path, safe="/")

    object_endpoint = (
        f"/storage/v1/object/originals/{encoded_probe}"
    )

    # ST-11: intento de insercion directa.

    status, body = request(
        "POST",
        object_endpoint,
        token=token_a,
        data=original_a,
        content_type="image/jpeg"
    )

    record(
        "ST-11",
        "Insercion directa de archivo rechazada",
        access_denied(status, body),
        status
    )

    # Si la insercion fue permitida, existe un fallo
    # de seguridad. Se detiene para evitar mas cambios.

    if 200 <= status < 300:

        print("ALERTA: se creo un objeto no autorizado.")
        print("Ruta de prueba:", probe_path)

        raise RuntimeError(
            "Insercion directa permitida incorrectamente"
        )

    # ST-12: intentar actualizar un objeto existente
    # usando exactamente los mismos bytes.
    # Asi se evita alterar el contenido de la imagen.

    original_endpoint = (
        "/storage/v1/object/originals/"
        + quote(user_a["original_path"], safe="/")
    )

    status, body = request(
        "PUT",
        original_endpoint,
        token=token_a,
        data=original_a,
        content_type="image/jpeg"
    )

    record(
        "ST-12",
        "Actualizacion directa de archivo rechazada",
        access_denied(status, body),
        status
    )

    # ST-13: intento de eliminar el objeto existente.
    # Se verifica que siga disponible despues del intento.

    delete_status, delete_body = request(
        "DELETE",
        "/storage/v1/object/originals",
        token=token_a,
        data={
            "prefixes": [
                user_a["original_path"]
            ]
        }
    )

    check_status, check_body = download(
        "originals",
        user_a["original_path"],
        token_a
    )

    preserved = (
        check_status == 200
        and sha256(check_body) == user_a["original_sha256"]
    )

    # Storage puede devolver HTTP 200 con una lista vacia
    # cuando RLS impide eliminar las filas.

    empty_delete = False

    if delete_status == 200:
        try:
            empty_delete = decode_json(delete_body) == []
        except (ValueError, UnicodeDecodeError):
            empty_delete = False

    record(
        "ST-13",
        "Eliminacion directa rechazada y archivo conservado",
        preserved and (
            access_denied(delete_status, delete_body)
            or empty_delete
        ),
        delete_status
    )

    if not preserved:
        print(
            "ALERTA: verificar y restaurar el original A "
            "desde la copia local antes de continuar."
        )

    # ========================================================
    # 7. VALIDACION DE INTEGRIDAD SHA256
    # ========================================================

    integrity_cases = [
        (
            "ST-14",
            "Integridad SHA256 del original A",
            status_oa,
            original_a,
            user_a["original_sha256"]
        ),
        (
            "ST-15",
            "Integridad SHA256 del original B",
            status_ob,
            original_b,
            user_b["original_sha256"]
        ),
        (
            "ST-16",
            "Integridad SHA256 del resultado A",
            status_ra,
            result_a,
            user_a["result_sha256"]
        ),
        (
            "ST-17",
            "Integridad SHA256 del resultado B",
            status_rb,
            result_b,
            user_b["result_sha256"]
        )
    ]

    for code, description, status, content, expected in integrity_cases:

        valid = (
            status == 200
            and sha256(content) == expected
        )

        record(
            code,
            description,
            valid,
            status
        )

    # ========================================================
    # 8. HISTORIAL PRIVADO
    # ========================================================

    valid_a, status_a = check_history(
        user_a,
        token_a
    )

    record(
        "ST-18",
        "Usuario A consulta solamente su historial",
        valid_a,
        status_a
    )

    valid_b, status_b = check_history(
        user_b,
        token_b
    )

    record(
        "ST-19",
        "Usuario B consulta solamente su historial",
        valid_b,
        status_b
    )


# ============================================================
# 9. RESUMEN FINAL
# ============================================================

def summary():

    passed = sum(
        item["result"] == "PASS"
        for item in RESULTS
    )

    failed = sum(
        item["result"] == "FAIL"
        for item in RESULTS
    )

    executed = len(RESULTS)

    valid = (
        executed == EXPECTED_TESTS
        and passed == EXPECTED_TESTS
        and failed == 0
    )

    print()
    print("=" * 65)
    print("RESUMEN DE PRUEBAS STORAGE Y RLS")
    print("=" * 65)

    print(
        json.dumps(
            RESULTS,
            indent=2,
            ensure_ascii=False
        )
    )

    print()
    print("Pruebas esperadas:", EXPECTED_TESTS)
    print("Pruebas ejecutadas:", executed)
    print("Pruebas aprobadas:", passed)
    print("Pruebas fallidas:", failed)
    print("Validacion:", valid)
    print("=" * 65)

    return valid


if __name__ == "__main__":

    execution_error = False

    try:
        main()

    except Exception as error:

        execution_error = True

        print()
        print(
            "ERROR:",
            type(error).__name__,
            str(error)
        )

    validation = summary()

    sys.exit(
        0 if validation and not execution_error else 1
    )

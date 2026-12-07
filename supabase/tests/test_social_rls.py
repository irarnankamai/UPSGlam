
"""
UPSGlam - Pruebas funcionales y de seguridad social.

Componentes:
- Supabase Auth
- PostgreSQL
- Row Level Security
- Supabase Storage
- Publicaciones, likes y comentarios
"""

import os
import sys
import json
import hashlib
import uuid

from pathlib import Path
from datetime import datetime, timezone
from urllib.request import Request, urlopen
from urllib.error import HTTPError
from urllib.parse import urlencode, quote


# ============================================================
# 1. CONFIGURACION
# ============================================================

ROOT = Path(__file__).resolve().parents[1]

SUPABASE_URL = os.environ["SUPABASE_URL"].rstrip("/")
PUBLISHABLE_KEY = os.environ["SUPABASE_PUBLISHABLE_KEY"]

FIXTURE_PATH = ROOT / "seeds" / "storage_fixture.json"

EXPECTED_TESTS = 21

results = []


# ============================================================
# 2. CLIENTE HTTP
# ============================================================

def request(method, path, token=None, payload=None):

    headers = {
        "apikey": PUBLISHABLE_KEY,
        "Accept": "application/json",
        "Prefer": "return=representation",
    }

    if token:
        headers["Authorization"] = f"Bearer {token}"

    data = None

    if payload is not None:
        headers["Content-Type"] = "application/json"
        data = json.dumps(payload).encode("utf-8")

    req = Request(
        SUPABASE_URL + path,
        data=data,
        headers=headers,
        method=method,
    )

    try:
        with urlopen(req, timeout=30) as response:
            return response.status, response.read()

    except HTTPError as error:
        return error.code, error.read()


def decode_json(body):

    if not body:
        return None

    return json.loads(body.decode("utf-8"))


def rest(method, table, token=None, payload=None, filters=None):

    path = f"/rest/v1/{table}"

    if filters:
        path += "?" + urlencode(filters)

    status, body = request(
        method,
        path,
        token,
        payload,
    )

    return status, decode_json(body)


def select_rows(table, token, **filters):

    query = {"select": "*"}

    for key, value in filters.items():
        query[key] = f"eq.{value}"

    return rest(
        "GET",
        table,
        token,
        filters=query,
    )


def download(bucket, path, token):

    encoded_path = quote(path, safe="/")

    return request(
        "GET",
        f"/storage/v1/object/authenticated/"
        f"{bucket}/{encoded_path}",
        token,
    )


def sha256(data):
    return hashlib.sha256(data).hexdigest()


# ============================================================
# 3. AUTENTICACION
# ============================================================

def login(label):

    email = os.environ[f"TEST_USER_{label}_EMAIL"]
    password = os.environ[f"TEST_USER_{label}_PASSWORD"]

    status, body = request(
        "POST",
        "/auth/v1/token?grant_type=password",
        payload={
            "email": email,
            "password": password,
        },
    )

    if status != 200:
        raise RuntimeError(
            f"No se pudo autenticar usuario {label}: "
            f"HTTP {status}"
        )

    data = decode_json(body)

    return {
        "id": data["user"]["id"],
        "token": data["access_token"],
    }


# ============================================================
# 4. REGISTRO DE PRUEBAS
# ============================================================

def check(code, description, condition, http_status=None):

    passed = bool(condition)

    result = {
        "test": code,
        "description": description,
        "http_status": http_status,
        "result": "PASS" if passed else "FAIL",
    }

    results.append(result)

    print(
        f"[{result['result']}] "
        f"{code} - {description} | "
        f"HTTP: {http_status}"
    )

    return passed


def require(condition, message):

    if not condition:
        raise RuntimeError(message)


def one_row(rows, **expected):

    return (
        isinstance(rows, list)
        and len(rows) == 1
        and all(
            rows[0].get(key) == value
            for key, value in expected.items()
        )
    )


def rejected(status, body):

    return (
        status in (400, 401, 403, 404, 409)
        or (status == 200 and body == [])
    )


# ============================================================
# 5. PRUEBAS SOCIALES
# ============================================================

def main():

    print("=" * 65)
    print("UPSGlam - Funciones sociales y seguridad RLS")
    print("=" * 65)

    print(
        "Fecha UTC:",
        datetime.now(timezone.utc).isoformat(),
    )

    fixture = json.loads(
        FIXTURE_PATH.read_text(encoding="utf-8")
    )

    fixtures = {
        item["label"]: item
        for item in fixture["users"]
    }

    user_a = login("A")
    user_b = login("B")

    a = fixtures["A"]
    b = fixtures["B"]

    ta = user_a["token"]
    tb = user_b["token"]

    ua = user_a["id"]
    ub = user_b["id"]

    require(
        ua == a["user_id"]
        and ub == b["user_id"]
        and ua != ub,
        "Las identidades no coinciden con el manifiesto",
    )

    print("Identidades verificadas: True")

    # Comprobar que los procesamientos siguen disponibles.

    for user, item in ((user_a, a), (user_b, b)):

        status, rows = select_rows(
            "processing_jobs",
            user["token"],
            id=item["job_id"],
        )

        require(
            status == 200
            and one_row(
                rows,
                id=item["job_id"],
                user_id=user["id"],
                status="SUCCESS",
                output_path=item["result_path"],
            ),
            "Procesamiento de prueba no disponible",
        )

    # Evitar modificar publicaciones preexistentes.

    for item in (a, b):

        status, rows = select_rows(
            "posts",
            ta,
            job_id=item["job_id"],
        )

        require(
            status == 200 and rows == [],
            "Ya existe una publicacion para el fixture",
        )

    created_posts = []

    run_id = uuid.uuid4().hex[:12]

    caption_a = f"UPSGlam Gaussian - {run_id}"
    caption_b = f"UPSGlam UPS - {run_id}"

    execution_ok = True
    cleanup_ok = True

    try:

        # ----------------------------------------------------
        # SOC-01: Publicacion del usuario A
        # ----------------------------------------------------

        status, rows = rest(
            "POST",
            "posts",
            ta,
            {
                "user_id": ua,
                "job_id": a["job_id"],
                "caption": caption_a,
            },
        )

        if status == 201 and isinstance(rows, list) and rows:
            created_posts.append((ta, rows[0]["id"]))

        require(
            check(
                "SOC-01",
                "Usuario A publica su imagen procesada",
                status == 201 and one_row(
                    rows,
                    user_id=ua,
                    job_id=a["job_id"],
                    caption=caption_a,
                ),
                status,
            ),
            "No se pudo crear publicacion A",
        )

        post_a = rows[0]["id"]

        # ----------------------------------------------------
        # SOC-02: Publicacion del usuario B
        # ----------------------------------------------------

        status, rows = rest(
            "POST",
            "posts",
            tb,
            {
                "user_id": ub,
                "job_id": b["job_id"],
                "caption": caption_b,
            },
        )

        if status == 201 and isinstance(rows, list) and rows:
            created_posts.append((tb, rows[0]["id"]))

        require(
            check(
                "SOC-02",
                "Usuario B publica su imagen procesada",
                status == 201 and one_row(
                    rows,
                    user_id=ub,
                    job_id=b["job_id"],
                    caption=caption_b,
                ),
                status,
            ),
            "No se pudo crear publicacion B",
        )

        post_b = rows[0]["id"]

        # ----------------------------------------------------
        # SOC-03: A consulta publicacion B
        # ----------------------------------------------------

        status, rows = select_rows(
            "posts", ta, id=post_b
        )

        check(
            "SOC-03",
            "Usuario A consulta publicaciones de B",
            status == 200 and one_row(
                rows, id=post_b, user_id=ub
            ),
            status,
        )

        # ----------------------------------------------------
        # SOC-04: B consulta publicacion A
        # ----------------------------------------------------

        status, rows = select_rows(
            "posts", tb, id=post_a
        )

        check(
            "SOC-04",
            "Usuario B consulta publicaciones de A",
            status == 200 and one_row(
                rows, id=post_a, user_id=ua
            ),
            status,
        )

        # ----------------------------------------------------
        # SOC-05: Descargar resultado publicado
        # ----------------------------------------------------

        status, body = download(
            "processed",
            a["result_path"],
            tb,
        )

        check(
            "SOC-05",
            "Usuario B descarga resultado publicado de A",
            status == 200
            and sha256(body) == a["result_sha256"],
            status,
        )

        # ----------------------------------------------------
        # SOC-06: Original permanece privado
        # ----------------------------------------------------

        status, body = download(
            "originals",
            a["original_path"],
            tb,
        )

        check(
            "SOC-06",
            "Imagen original de A permanece privada",
            status in (400, 401, 403, 404),
            status,
        )

        # ----------------------------------------------------
        # SOC-07: Publicacion de procesamiento ajeno
        # ----------------------------------------------------

        # Se retira temporalmente la publicacion B para
        # evitar que UNIQUE(job_id) oculte un fallo de RLS.

        status, rows = rest(
            "DELETE",
            "posts",
            tb,
            filters={"id": f"eq.{post_b}"},
        )

        require(
            status == 200 and one_row(rows, id=post_b),
            "No se pudo retirar temporalmente post B",
        )

        status, rows = rest(
            "POST",
            "posts",
            ta,
            {
                "user_id": ua,
                "job_id": b["job_id"],
                "caption": f"Intento ajeno {run_id}",
            },
        )

        attack_status = status

        if status == 201 and isinstance(rows, list) and rows:
            created_posts.append((ta, rows[0]["id"]))

        verify_status, verify_rows = select_rows(
            "posts", ta, job_id=b["job_id"]
        )

        check(
            "SOC-07",
            "Usuario A no publica procesamiento ajeno",
            attack_status in (400, 401, 403, 409)
            and verify_status == 200
            and verify_rows == [],
            attack_status,
        )

        require(
            verify_status == 200 and verify_rows == [],
            "Se detecto una publicacion ajena inesperada",
        )

        # Restaurar publicacion B.

        status, rows = rest(
            "POST",
            "posts",
            tb,
            {
                "user_id": ub,
                "job_id": b["job_id"],
                "caption": caption_b,
            },
        )

        if status == 201 and isinstance(rows, list) and rows:
            created_posts.append((tb, rows[0]["id"]))

        require(
            status == 201 and one_row(
                rows, user_id=ub, job_id=b["job_id"]
            ),
            "No se pudo restaurar publicacion B",
        )

        post_b = rows[0]["id"]

        # ----------------------------------------------------
        # SOC-08: Actualizar publicacion propia
        # ----------------------------------------------------

        updated_caption = f"Publicacion actualizada {run_id}"

        status, rows = rest(
            "PATCH",
            "posts",
            ta,
            {"caption": updated_caption},
            {"id": f"eq.{post_a}"},
        )

        check(
            "SOC-08",
            "Usuario A modifica su publicacion",
            status == 200 and one_row(
                rows,
                id=post_a,
                caption=updated_caption,
            ),
            status,
        )

        # ----------------------------------------------------
        # SOC-09: Actualizar publicacion ajena
        # ----------------------------------------------------

        status, rows = rest(
            "PATCH",
            "posts",
            tb,
            {"caption": "Modificacion no autorizada"},
            {"id": f"eq.{post_a}"},
        )

        verify_status, verify_rows = select_rows(
            "posts", ta, id=post_a
        )

        check(
            "SOC-09",
            "Usuario B no modifica publicaciones ajenas",
            rejected(status, rows)
            and verify_status == 200
            and one_row(
                verify_rows,
                id=post_a,
                caption=updated_caption,
            ),
            status,
        )

        # ----------------------------------------------------
        # SOC-10: Registrar like
        # ----------------------------------------------------

        like_payload = {
            "post_id": post_a,
            "user_id": ub,
        }

        status, rows = rest(
            "POST", "likes", tb, like_payload
        )

        require(
            check(
                "SOC-10",
                "Usuario B registra un like",
                status == 201
                and one_row(rows, **like_payload),
                status,
            ),
            "No se pudo crear like",
        )

        # ----------------------------------------------------
        # SOC-11: Impedir like duplicado
        # ----------------------------------------------------

        status, rows = rest(
            "POST", "likes", tb, like_payload
        )

        verify_status, verify_rows = select_rows(
            "likes", tb, **like_payload
        )

        check(
            "SOC-11",
            "Se impiden likes duplicados",
            status == 409
            and isinstance(rows, dict)
            and rows.get("code") == "23505"
            and verify_status == 200
            and one_row(verify_rows, **like_payload),
            status,
        )

        # ----------------------------------------------------
        # SOC-12: Eliminar like ajeno
        # ----------------------------------------------------

        like_filters = {
            "post_id": f"eq.{post_a}",
            "user_id": f"eq.{ub}",
        }

        status, rows = rest(
            "DELETE",
            "likes",
            ta,
            filters=like_filters,
        )

        verify_status, verify_rows = select_rows(
            "likes", tb, **like_payload
        )

        check(
            "SOC-12",
            "Usuario A no elimina el like de B",
            rejected(status, rows)
            and verify_status == 200
            and one_row(verify_rows, **like_payload),
            status,
        )

        # ----------------------------------------------------
        # SOC-13: Eliminar like propio
        # ----------------------------------------------------

        status, rows = rest(
            "DELETE",
            "likes",
            tb,
            filters=like_filters,
        )

        verify_status, verify_rows = select_rows(
            "likes", tb, **like_payload
        )

        check(
            "SOC-13",
            "Usuario B elimina su like",
            status in (200, 204)
            and verify_status == 200
            and verify_rows == [],
            status,
        )

        # ----------------------------------------------------
        # SOC-14: Crear comentario
        # ----------------------------------------------------

        comment_content = f"Excelente imagen {run_id}"

        status, rows = rest(
            "POST",
            "comments",
            tb,
            {
                "post_id": post_a,
                "user_id": ub,
                "content": comment_content,
            },
        )

        require(
            check(
                "SOC-14",
                "Usuario B crea un comentario",
                status == 201 and one_row(
                    rows,
                    post_id=post_a,
                    user_id=ub,
                    content=comment_content,
                ),
                status,
            ),
            "No se pudo crear comentario",
        )

        comment_id = rows[0]["id"]

        # ----------------------------------------------------
        # SOC-15: Actualizar comentario propio
        # ----------------------------------------------------

        updated_comment = f"Comentario editado {run_id}"

        status, rows = rest(
            "PATCH",
            "comments",
            tb,
            {"content": updated_comment},
            {"id": f"eq.{comment_id}"},
        )

        check(
            "SOC-15",
            "Usuario B modifica su comentario",
            status == 200 and one_row(
                rows,
                id=comment_id,
                content=updated_comment,
            ),
            status,
        )

        # ----------------------------------------------------
        # SOC-16: Actualizar comentario ajeno
        # ----------------------------------------------------

        status, rows = rest(
            "PATCH",
            "comments",
            ta,
            {"content": "Edicion no autorizada"},
            {"id": f"eq.{comment_id}"},
        )

        verify_status, verify_rows = select_rows(
            "comments", tb, id=comment_id
        )

        check(
            "SOC-16",
            "Usuario A no modifica comentarios ajenos",
            rejected(status, rows)
            and verify_status == 200
            and one_row(
                verify_rows,
                id=comment_id,
                content=updated_comment,
            ),
            status,
        )

        # ----------------------------------------------------
        # SOC-17: Eliminar comentario ajeno
        # ----------------------------------------------------

        status, rows = rest(
            "DELETE",
            "comments",
            ta,
            filters={"id": f"eq.{comment_id}"},
        )

        verify_status, verify_rows = select_rows(
            "comments", tb, id=comment_id
        )

        check(
            "SOC-17",
            "Usuario A no elimina comentarios ajenos",
            rejected(status, rows)
            and verify_status == 200
            and one_row(
                verify_rows,
                id=comment_id,
                content=updated_comment,
            ),
            status,
        )

        # ----------------------------------------------------
        # SOC-18: Eliminar comentario propio
        # ----------------------------------------------------

        status, rows = rest(
            "DELETE",
            "comments",
            tb,
            filters={"id": f"eq.{comment_id}"},
        )

        verify_status, verify_rows = select_rows(
            "comments", tb, id=comment_id
        )

        check(
            "SOC-18",
            "Usuario B elimina su comentario",
            status in (200, 204)
            and verify_status == 200
            and verify_rows == [],
            status,
        )

        # ----------------------------------------------------
        # SOC-19: Acceso anonimo
        # ----------------------------------------------------

        status, rows = select_rows(
            "posts", None, id=post_a
        )

        check(
            "SOC-19",
            "Usuario anonimo no accede a publicaciones",
            status in (401, 403)
            or (status == 200 and rows == []),
            status,
        )

        # ----------------------------------------------------
        # SOC-20: Eliminar publicacion propia
        # ----------------------------------------------------

        status, rows = rest(
            "DELETE",
            "posts",
            ta,
            filters={"id": f"eq.{post_a}"},
        )

        verify_status, verify_rows = select_rows(
            "posts", tb, id=post_a
        )

        check(
            "SOC-20",
            "Usuario A elimina su publicacion",
            status in (200, 204)
            and verify_status == 200
            and verify_rows == [],
            status,
        )

        # ----------------------------------------------------
        # SOC-21: Resultado vuelve a ser privado
        # ----------------------------------------------------

        status, body = download(
            "processed",
            a["result_path"],
            tb,
        )

        owner_status, owner_body = download(
            "processed",
            a["result_path"],
            ta,
        )

        check(
            "SOC-21",
            "El resultado de A vuelve a ser privado",
            status in (400, 401, 403, 404)
            and owner_status == 200
            and sha256(owner_body) == a["result_sha256"],
            status,
        )

    except Exception as error:

        execution_ok = False

        print(
            "\nError de ejecucion:",
            type(error).__name__,
            str(error),
        )

    finally:

        # Eliminar solamente las publicaciones creadas
        # por esta ejecucion. Las relaciones dependientes
        # se eliminan mediante ON DELETE CASCADE.

        print("\nLimpieza de datos sociales de prueba")

        for token, post_id in reversed(created_posts):

            try:

                status, rows = rest(
                    "DELETE",
                    "posts",
                    token,
                    filters={"id": f"eq.{post_id}"},
                )

                verify_status, verify_rows = select_rows(
                    "posts",
                    token,
                    id=post_id,
                )

                clean = (
                    status in (200, 204)
                    and verify_status == 200
                    and verify_rows == []
                )

                cleanup_ok = cleanup_ok and clean

            except Exception:

                cleanup_ok = False

        print("Limpieza correcta:", cleanup_ok)

    # ========================================================
    # 6. VERIFICAR CONSERVACION DE DATOS ORIGINALES
    # ========================================================

    fixtures_preserved = True

    for user, item in ((user_a, a), (user_b, b)):

        token = user["token"]

        status_original, original = download(
            "originals",
            item["original_path"],
            token,
        )

        status_result, processed = download(
            "processed",
            item["result_path"],
            token,
        )

        job_status, job_rows = select_rows(
            "processing_jobs",
            token,
            id=item["job_id"],
        )

        image_status, image_rows = select_rows(
            "images",
            token,
            id=item["image_id"],
        )

        preserved = (
            status_original == 200
            and sha256(original) == item["original_sha256"]
            and status_result == 200
            and sha256(processed) == item["result_sha256"]
            and job_status == 200
            and one_row(
                job_rows,
                id=item["job_id"],
                user_id=user["id"],
                status="SUCCESS",
            )
            and image_status == 200
            and one_row(
                image_rows,
                id=item["image_id"],
                user_id=user["id"],
            )
        )

        fixtures_preserved = (
            fixtures_preserved and preserved
        )

    print(
        "Imagenes y procesamientos conservados:",
        fixtures_preserved,
    )

    # ========================================================
    # 7. RESUMEN FINAL
    # ========================================================

    passed = sum(
        item["result"] == "PASS"
        for item in results
    )

    failed = len(results) - passed

    valid = (
        execution_ok
        and cleanup_ok
        and fixtures_preserved
        and len(results) == EXPECTED_TESTS
        and failed == 0
    )

    print("\n" + "=" * 65)
    print("RESUMEN DE PRUEBAS SOCIALES")
    print("=" * 65)

    print(
        json.dumps(
            results,
            indent=2,
            ensure_ascii=False,
        )
    )

    print("\nPruebas esperadas:", EXPECTED_TESTS)
    print("Pruebas ejecutadas:", len(results))
    print("Pruebas aprobadas:", passed)
    print("Pruebas fallidas:", failed)
    print("Limpieza correcta:", cleanup_ok)
    print("Datos originales conservados:", fixtures_preserved)
    print("Validacion:", valid)
    print("=" * 65)

    return 0 if valid else 1


if __name__ == "__main__":

    try:
        sys.exit(main())

    except Exception as error:

        print(
            "Error general:",
            type(error).__name__,
            str(error),
        )

        sys.exit(1)

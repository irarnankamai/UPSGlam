
"""
UPSGlam - Diagnostico de revocacion de acceso.

Comprueba:
1. Privacidad antes de publicar.
2. Acceso autorizado despues de publicar.
3. Eliminacion de la publicacion.
4. Revocacion inmediata y temporal del acceso.
5. Conservacion de los archivos originales.

No utiliza la clave administrativa.
No modifica las politicas RLS.
"""

import json
import time
import uuid

from datetime import datetime, timezone

from test_social_rls import (
    FIXTURE_PATH,
    login,
    rest,
    select_rows,
)

from diagnose_storage_cache import (
    download_diagnostic,
)


MAX_WAIT_SECONDS = 30
INTERVAL_SECONDS = 1


def require(condition, message):

    if not condition:
        raise RuntimeError(message)


def denied(response):

    status = response["http_status"]

    if status in (401, 403, 404):
        return True

    if status == 400:

        body = response.get("error_body", "").lower()

        return any(
            marker in body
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


def valid_image(response, expected_sha):

    return (
        response["http_status"] == 200
        and response["sha256"] == expected_sha
    )


def main():

    print("=" * 65)
    print("UPSGlam - Revocacion de acceso a Storage")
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

    user_a = login("A")
    user_b = login("B")

    ta = user_a["token"]
    tb = user_b["token"]

    require(
        user_a["id"] == a["user_id"]
        and user_b["id"] == b["user_id"]
        and user_a["id"] != user_b["id"],
        "Identidades incorrectas"
    )

    path = a["result_path"]
    expected_sha = a["result_sha256"]

    post_id = None
    cleanup_ok = True

    status, rows = select_rows(
        "posts",
        ta,
        job_id=a["job_id"],
    )

    require(
        status == 200 and rows == [],
        "El procesamiento A ya tiene una publicacion"
    )

    try:

        # ----------------------------------------------------
        # REV-01: Imagen inicialmente privada
        # ----------------------------------------------------

        before = download_diagnostic(path, tb)

        require(
            denied(before),
            "Usuario B tiene acceso antes de publicar"
        )

        print("[PASS] REV-01 - Imagen inicialmente privada")

        # ----------------------------------------------------
        # REV-02: Publicar imagen
        # ----------------------------------------------------

        status, rows = rest(
            "POST",
            "posts",
            ta,
            {
                "user_id": a["user_id"],
                "job_id": a["job_id"],
                "caption": (
                    "Prueba revocacion "
                    + uuid.uuid4().hex[:12]
                ),
            },
        )

        if status == 201 and isinstance(rows, list) and rows:
            post_id = rows[0]["id"]

        require(
            status == 201 and post_id is not None,
            "No se pudo crear la publicacion"
        )

        print("[PASS] REV-02 - Publicacion creada")

        # ----------------------------------------------------
        # REV-03: Descargar como usuario B
        # ----------------------------------------------------

        published = download_diagnostic(path, tb)

        require(
            valid_image(published, expected_sha),
            "Usuario B no descarga la imagen publicada"
        )

        print("[PASS] REV-03 - Descarga publicada correcta")

        print(
            json.dumps(
                published,
                indent=2,
                ensure_ascii=False,
            )
        )

        # ----------------------------------------------------
        # REV-04: Eliminar publicacion
        # ----------------------------------------------------

        status, rows = rest(
            "DELETE",
            "posts",
            ta,
            filters={"id": f"eq.{post_id}"},
        )

        start = time.monotonic()

        require(
            status in (200, 204),
            "No se pudo eliminar la publicacion"
        )

        print("[PASS] REV-04 - Solicitud de eliminacion correcta")

        # ----------------------------------------------------
        # REV-05: Medir revocacion del acceso
        # ----------------------------------------------------

        samples = []

        first_denied_normal = None
        first_denied_bypass = None

        print("\nMediciones posteriores a la eliminacion:")

        while True:

            normal_start = time.monotonic() - start

            normal = download_diagnostic(
                path,
                tb,
                bypass_cache=False,
            )

            normal_end = time.monotonic() - start

            bypass_start = time.monotonic() - start

            bypass = download_diagnostic(
                path,
                tb,
                bypass_cache=True,
            )

            bypass_end = time.monotonic() - start

            normal_denied = denied(normal)
            bypass_denied = denied(bypass)

            if (
                normal_denied
                and first_denied_normal is None
            ):

                first_denied_normal = normal_end

            if (
                bypass_denied
                and first_denied_bypass is None
            ):

                first_denied_bypass = bypass_end

            sample = {
                "normal_request_start_s": round(normal_start, 3),
                "normal_response_s": round(normal_end, 3),
                "normal_http": normal["http_status"],
                "normal_cache": normal["headers"].get(
                    "CF-Cache-Status"
                ),
                "normal_image_received": valid_image(
                    normal, expected_sha
                ),
                "normal_denied": normal_denied,

                "bypass_request_start_s": round(bypass_start, 3),
                "bypass_response_s": round(bypass_end, 3),
                "bypass_http": bypass["http_status"],
                "bypass_cache": bypass["headers"].get(
                    "CF-Cache-Status"
                ),
                "bypass_image_received": valid_image(
                    bypass, expected_sha
                ),
                "bypass_denied": bypass_denied,
            }

            samples.append(sample)

            print(
                json.dumps(
                    sample,
                    ensure_ascii=False,
                )
            )

            # Continuar hasta obtener tres mediciones
            # consecutivas con ambos accesos denegados.

            if len(samples) >= 3:

                last_three = samples[-3:]

                stable = all(
                    item["normal_denied"]
                    and item["bypass_denied"]
                    for item in last_three
                )

                if stable:
                    break

            if time.monotonic() - start >= MAX_WAIT_SECONDS:
                break

            time.sleep(INTERVAL_SECONDS)

        # ----------------------------------------------------
        # REV-06: Confirmar estado de PostgreSQL
        # ----------------------------------------------------

        status, rows = select_rows(
            "posts",
            tb,
            id=post_id,
        )

        publication_deleted = (
            status == 200 and rows == []
        )

        # ----------------------------------------------------
        # REV-07: Verificar acceso del propietario
        # ----------------------------------------------------

        owner = download_diagnostic(path, ta)

        owner_access = valid_image(
            owner,
            expected_sha,
        )

        # ----------------------------------------------------
        # RESULTADOS
        # ----------------------------------------------------

        immediate_normal = samples[0]["normal_denied"]

        immediate_bypass = samples[0]["bypass_denied"]

        stable_revocation = (
            len(samples) >= 3
            and all(
                item["normal_denied"]
                and item["bypass_denied"]
                for item in samples[-3:]
            )
        )

        all_requests_denied = all(
            item["normal_denied"]
            and item["bypass_denied"]
            for item in samples
        )

        summary = {
            "samples": len(samples),

            "immediate_normal_denied": immediate_normal,

            "immediate_bypass_denied": immediate_bypass,

            "first_denied_normal_s": (
                round(first_denied_normal, 3)
                if first_denied_normal is not None
                else None
            ),

            "first_denied_bypass_s": (
                round(first_denied_bypass, 3)
                if first_denied_bypass is not None
                else None
            ),

            "stable_revocation": stable_revocation,

            "all_requests_denied": all_requests_denied,

            "publication_deleted": publication_deleted,

            "owner_access_preserved": owner_access,
        }

        print("\n" + "=" * 65)
        print("RESUMEN DE REVOCACION")
        print("=" * 65)

        print(
            json.dumps(
                summary,
                indent=2,
                ensure_ascii=False,
            )
        )

        valid = (
            immediate_normal
            and immediate_bypass
            and stable_revocation
            and all_requests_denied
            and publication_deleted
            and owner_access
        )

        print("\nValidacion estricta:", valid)

    finally:

        # Limpieza limitada a la publicacion de esta prueba.

        if post_id is not None:

            try:

                status, rows = rest(
                    "DELETE",
                    "posts",
                    ta,
                    filters={"id": f"eq.{post_id}"},
                )

                verify_status, verify_rows = select_rows(
                    "posts",
                    ta,
                    id=post_id,
                )

                cleanup_ok = (
                    status in (200, 204)
                    and verify_status == 200
                    and verify_rows == []
                )

            except Exception:

                cleanup_ok = False

        print("Limpieza correcta:", cleanup_ok)

    return 0 if valid and cleanup_ok else 1


if __name__ == "__main__":

    try:

        raise SystemExit(main())

    except Exception as error:

        print(
            "ERROR:",
            type(error).__name__,
            str(error),
        )

        raise SystemExit(1)

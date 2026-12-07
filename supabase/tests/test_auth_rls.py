
"""
UPSGlam - Pruebas de autenticacion y seguridad RLS.

Valida el acceso real a Supabase mediante HTTP.
No utiliza credenciales administrativas.
No imprime contrasenas ni tokens JWT.
"""

import json
import os
import sys
import uuid

from datetime import datetime, timezone
from urllib.request import Request, urlopen
from urllib.error import HTTPError


# =========================================================
# CONFIGURACION
# =========================================================

URL = os.environ["SUPABASE_URL"].rstrip("/")
API_KEY = os.environ["SUPABASE_PUBLISHABLE_KEY"]

EMAIL_A = os.environ["TEST_USER_A_EMAIL"]
PASSWORD_A = os.environ["TEST_USER_A_PASSWORD"]

EMAIL_B = os.environ["TEST_USER_B_EMAIL"]
PASSWORD_B = os.environ["TEST_USER_B_PASSWORD"]

RESULTS = []


# =========================================================
# CLIENTE HTTP
# =========================================================

def http_request(
    method,
    path,
    token=None,
    payload=None,
    extra_headers=None
):
    headers = {
        "apikey": API_KEY,
        "Accept": "application/json",
        "Content-Type": "application/json"
    }

    if token:
        headers["Authorization"] = f"Bearer {token}"

    if extra_headers:
        headers.update(extra_headers)

    body = None

    if payload is not None:
        body = json.dumps(payload).encode("utf-8")

    request = Request(
        URL + path,
        data=body,
        headers=headers,
        method=method
    )

    try:
        with urlopen(request, timeout=30) as response:
            status = response.status
            raw = response.read()

    except HTTPError as error:
        status = error.code
        raw = error.read()

    if raw:
        try:
            data = json.loads(raw.decode("utf-8"))
        except (ValueError, UnicodeError):
            data = None
    else:
        data = None

    return status, data


# =========================================================
# REGISTRO DE RESULTADOS
# =========================================================

def check(code, description, condition, status=None):

    passed = bool(condition)

    result = {
        "test": code,
        "description": description,
        "http_status": status,
        "result": "PASS" if passed else "FAIL"
    }

    RESULTS.append(result)

    print(
        f"[{result['result']}] "
        f"{code} - {description}"
        f" | HTTP: {status}"
    )

    return passed


def login(email, password):

    return http_request(
        "POST",
        "/auth/v1/token?grant_type=password",
        payload={
            "email": email,
            "password": password
        }
    )


def get_profile(token, user_id):

    return http_request(
        "GET",
        "/rest/v1/profiles"
        f"?id=eq.{user_id}"
        "&select=id,display_name",
        token=token
    )


def update_profile(token, user_id, payload):

    return http_request(
        "PATCH",
        f"/rest/v1/profiles?id=eq.{user_id}",
        token=token,
        payload=payload,
        extra_headers={
            "Prefer": "return=representation"
        }
    )


def denied(status, data):

    return (
        status in (401, 403)
        and isinstance(data, dict)
        and data.get("code") == "42501"
    )


# =========================================================
# PRUEBAS
# =========================================================

def run_tests():

    print("=" * 65)
    print("UPSGlam - Autenticacion y seguridad RLS")
    print("=" * 65)

    print(
        "Fecha UTC:",
        datetime.now(timezone.utc).isoformat()
    )

    # -----------------------------------------------------
    # AUTH-01: Inicio de sesion usuario A
    # -----------------------------------------------------

    status_a, session_a = login(EMAIL_A, PASSWORD_A)

    valid_a = (
        status_a == 200
        and isinstance(session_a, dict)
        and bool(session_a.get("access_token"))
        and bool(session_a.get("user", {}).get("id"))
    )

    check(
        "AUTH-01",
        "Inicio de sesion usuario A",
        valid_a,
        status_a
    )

    # -----------------------------------------------------
    # AUTH-02: Inicio de sesion usuario B
    # -----------------------------------------------------

    status_b, session_b = login(EMAIL_B, PASSWORD_B)

    valid_b = (
        status_b == 200
        and isinstance(session_b, dict)
        and bool(session_b.get("access_token"))
        and bool(session_b.get("user", {}).get("id"))
    )

    check(
        "AUTH-02",
        "Inicio de sesion usuario B",
        valid_b,
        status_b
    )

    if not valid_a or not valid_b:
        print("No se pueden continuar las pruebas dependientes.")
        return

    token_a = session_a["access_token"]
    token_b = session_b["access_token"]

    user_a = session_a["user"]["id"]
    user_b = session_b["user"]["id"]

    # -----------------------------------------------------
    # AUTH-03: Contrasena incorrecta
    # -----------------------------------------------------

    status, data = login(
        EMAIL_A,
        uuid.uuid4().hex
    )

    check(
        "AUTH-03",
        "Rechazo de contrasena incorrecta",
        status in (400, 401)
        and isinstance(data, dict)
        and data.get("error_code") == "invalid_credentials",
        status
    )

    # -----------------------------------------------------
    # AUTH-04: Validacion token A
    # -----------------------------------------------------

    status, data = http_request(
        "GET",
        "/auth/v1/user",
        token=token_a
    )

    check(
        "AUTH-04",
        "Token A asociado al usuario correcto",
        status == 200
        and isinstance(data, dict)
        and data.get("id") == user_a,
        status
    )

    # -----------------------------------------------------
    # AUTH-05: Validacion token B
    # -----------------------------------------------------

    status, data = http_request(
        "GET",
        "/auth/v1/user",
        token=token_b
    )

    check(
        "AUTH-05",
        "Token B asociado al usuario correcto",
        status == 200
        and isinstance(data, dict)
        and data.get("id") == user_b,
        status
    )

    # -----------------------------------------------------
    # AUTH-06: Token invalido
    # -----------------------------------------------------

    status, data = http_request(
        "GET",
        "/auth/v1/user",
        token="invalid.jwt.token"
    )

    check(
        "AUTH-06",
        "Rechazo de token invalido",
        status in (401, 403),
        status
    )

    # -----------------------------------------------------
    # AUTH-07: Identidades independientes
    # -----------------------------------------------------

    check(
        "AUTH-07",
        "Usuarios y tokens independientes",
        user_a != user_b and token_a != token_b
    )

    # -----------------------------------------------------
    # RLS-01: Acceso anonimo
    # -----------------------------------------------------

    status, data = http_request(
        "GET",
        "/rest/v1/profiles?select=id"
    )

    check(
        "RLS-01",
        "Consulta anonima de perfiles rechazada",
        denied(status, data),
        status
    )

    # -----------------------------------------------------
    # RLS-02: Consulta autenticada
    # -----------------------------------------------------

    status, data = http_request(
        "GET",
        "/rest/v1/profiles?select=id,display_name",
        token=token_a
    )

    ids = set()

    if isinstance(data, list):
        ids = {
            item.get("id")
            for item in data
        }

    check(
        "RLS-02",
        "Consulta autenticada de perfiles",
        status == 200
        and user_a in ids
        and user_b in ids,
        status
    )

    # Obtener nombres originales para restaurarlos.

    status_a, profile_a = get_profile(token_a, user_a)
    status_b, profile_b = get_profile(token_b, user_b)

    if (
        status_a != 200
        or status_b != 200
        or not isinstance(profile_a, list)
        or not isinstance(profile_b, list)
        or len(profile_a) != 1
        or len(profile_b) != 1
    ):
        raise RuntimeError(
            "No fue posible obtener los perfiles de prueba"
        )

    original_a = profile_a[0]["display_name"]
    original_b = profile_b[0]["display_name"]

    test_name = "Prueba UPSGlam " + uuid.uuid4().hex[:8]

    # -----------------------------------------------------
    # RLS-03: Modificar perfil propio
    # -----------------------------------------------------

    try:

        status, data = update_profile(
            token_a,
            user_a,
            {"display_name": test_name}
        )

        read_status, current = get_profile(token_a, user_a)

        check(
            "RLS-03",
            "Usuario modifica su propio perfil",
            status == 200
            and isinstance(data, list)
            and len(data) == 1
            and read_status == 200
            and isinstance(current, list)
            and len(current) == 1
            and current[0]["display_name"] == test_name,
            status
        )

        # -------------------------------------------------
        # RLS-04: Intentar modificar perfil ajeno
        # -------------------------------------------------

        status, data = update_profile(
            token_a,
            user_b,
            {"display_name": "Cambio no autorizado"}
        )

        read_status, current = get_profile(token_b, user_b)

        blocked = (
            denied(status, data)
            or (status == 200 and data == [])
        )

        unchanged = (
            read_status == 200
            and isinstance(current, list)
            and len(current) == 1
            and current[0]["display_name"] == original_b
        )

        check(
            "RLS-04",
            "Usuario no puede modificar perfil ajeno",
            blocked and unchanged,
            status
        )

    finally:

        # Restaurar los datos originales de prueba.

        for token, user_id, name in (
            (token_a, user_a, original_a),
            (token_b, user_b, original_b)
        ):

            read_status, current = get_profile(token, user_id)

            if (
                read_status != 200
                or not isinstance(current, list)
                or len(current) != 1
            ):
                raise RuntimeError(
                    "No se pudo comprobar la restauracion"
                )

            if current[0]["display_name"] != name:

                restore_status, restored = update_profile(
                    token,
                    user_id,
                    {"display_name": name}
                )

                if (
                    restore_status != 200
                    or not isinstance(restored, list)
                    or len(restored) != 1
                    or restored[0]["display_name"] != name
                ):
                    raise RuntimeError(
                        "No se pudo restaurar el perfil"
                    )

        print("Perfiles originales restaurados: True")

    # -----------------------------------------------------
    # RLS-05: Modificacion de metricas CUDA
    # -----------------------------------------------------

    status, data = http_request(
        "PATCH",
        "/rest/v1/processing_jobs"
        f"?id=eq.{uuid.uuid4()}",
        token=token_a,
        payload={"kernel_ms": 999.0}
    )

    check(
        "RLS-05",
        "Modificacion directa de metricas rechazada",
        denied(status, data),
        status
    )

    # -----------------------------------------------------
    # RLS-06: Insercion directa de imagenes
    # -----------------------------------------------------

    status, data = http_request(
        "POST",
        "/rest/v1/images",
        token=token_a,
        payload={"user_id": user_a}
    )

    check(
        "RLS-06",
        "Insercion directa de imagenes rechazada",
        denied(status, data),
        status
    )

    # -----------------------------------------------------
    # RLS-07: Insercion directa de procesamientos
    # -----------------------------------------------------

    status, data = http_request(
        "POST",
        "/rest/v1/processing_jobs",
        token=token_a,
        payload={"user_id": user_a}
    )

    check(
        "RLS-07",
        "Insercion directa de procesamientos rechazada",
        denied(status, data),
        status
    )

    # -----------------------------------------------------
    # RLS-08: Modificacion del UUID del perfil
    # -----------------------------------------------------

    status, data = update_profile(
        token_a,
        user_a,
        {"id": user_a}
    )

    check(
        "RLS-08",
        "Modificacion del identificador rechazada",
        denied(status, data),
        status
    )


# =========================================================
# RESUMEN FINAL
# =========================================================

def main():

    completed = False

    try:
        run_tests()
        completed = True

    except Exception as error:
        print(
            "Error de ejecucion:",
            type(error).__name__
        )

    passed = sum(
        result["result"] == "PASS"
        for result in RESULTS
    )

    failed = sum(
        result["result"] == "FAIL"
        for result in RESULTS
    )

    valid = (
        completed
        and len(RESULTS) == 15
        and passed == 15
    )

    print("\n" + "=" * 65)
    print("RESUMEN DE PRUEBAS")
    print("=" * 65)

    print(json.dumps(
        RESULTS,
        indent=2,
        ensure_ascii=False
    ))

    print("\nPruebas esperadas: 15")
    print("Pruebas ejecutadas:", len(RESULTS))
    print("Pruebas aprobadas:", passed)
    print("Pruebas fallidas:", failed)
    print("Validacion:", valid)
    print("=" * 65)

    return 0 if valid else 1


if __name__ == "__main__":
    sys.exit(main())


import os
import json
import sys
import uuid

from datetime import datetime, timezone
from urllib.request import Request, urlopen
from urllib.error import HTTPError, URLError


# =========================================================
# UPSGlam - Pruebas de autenticacion del backend Java
# =========================================================

SUPABASE_URL = os.environ["SUPABASE_URL"].rstrip("/")
SUPABASE_KEY = os.environ["SUPABASE_PUBLISHABLE_KEY"]

JAVA_URL = os.getenv(
    "JAVA_BASE_URL",
    "http://host.docker.internal:8080"
).rstrip("/")

TIMEOUT = 40
EXPECTED_TESTS = 14

RESULTS = []


# =========================================================
# CLIENTE HTTP
# =========================================================

def request(method, url, headers=None, payload=None):

    request_headers = {
        "Accept": "application/json"
    }

    if headers:
        request_headers.update(headers)

    data = None

    if payload is not None:

        data = json.dumps(payload).encode("utf-8")

        request_headers["Content-Type"] = (
            "application/json"
        )

    req = Request(
        url=url,
        data=data,
        headers=request_headers,
        method=method
    )

    try:

        with urlopen(req, timeout=TIMEOUT) as response:

            status = response.status
            response_headers = dict(response.headers.items())
            raw = response.read()

    except HTTPError as error:

        status = error.code
        response_headers = dict(error.headers.items())
        raw = error.read()

    body = None

    if raw:

        try:
            body = json.loads(raw.decode("utf-8"))

        except (UnicodeDecodeError, json.JSONDecodeError):
            body = None

    normalized_headers = {
        key.lower(): value
        for key, value in response_headers.items()
    }

    return status, body, normalized_headers


# =========================================================
# REGISTRO DE RESULTADOS
# =========================================================

def check(code, description, passed, detail=None):

    result = {
        "test": code,
        "description": description,
        "result": "PASS" if passed else "FAIL",
        "detail": detail
    }

    RESULTS.append(result)

    print(
        f"[{result['result']}] "
        f"{code} - {description}"
    )

    if detail is not None:

        print(
            json.dumps(
                detail,
                ensure_ascii=False
            )
        )

    return passed


def require(condition, message):

    if not condition:
        raise RuntimeError(message)


# =========================================================
# AUTENTICACION SUPABASE
# =========================================================

def login(label):

    email = os.environ[
        f"TEST_USER_{label}_EMAIL"
    ]

    password = os.environ[
        f"TEST_USER_{label}_PASSWORD"
    ]

    status, body, _ = request(

        "POST",

        SUPABASE_URL +
        "/auth/v1/token?grant_type=password",

        headers={
            "apikey": SUPABASE_KEY
        },

        payload={
            "email": email,
            "password": password
        }
    )

    if status != 200 or not isinstance(body, dict):
        return status, None

    user = body.get("user") or {}
    token = body.get("access_token")
    user_id = user.get("id")

    if not token or not user_id:
        return status, None

    try:
        uuid.UUID(user_id)

    except (ValueError, TypeError):
        return status, None

    return status, {
        "id": user_id,
        "token": token
    }


# =========================================================
# CLIENTE JAVA
# =========================================================

def java_get(path, token=None, extra_headers=None):

    headers = {}

    if token is not None:

        headers["Authorization"] = (
            "Bearer " + token
        )

    if extra_headers:
        headers.update(extra_headers)

    return request(
        "GET",
        JAVA_URL + path,
        headers=headers
    )


def valid_identity(status, body, expected_id):

    return (
        status == 200
        and isinstance(body, dict)
        and body.get("user_id") == expected_id
        and body.get("authenticated") is True
        and body.get("provider") == "supabase"
    )


# =========================================================
# PRUEBAS
# =========================================================

def main():

    print("=" * 65)
    print("UPSGlam - Autenticacion del backend Java")
    print("=" * 65)

    print(
        "Fecha UTC:",
        datetime.now(timezone.utc).isoformat()
    )

    print("Backend:", JAVA_URL)

    try:

        # -------------------------------------------------
        # JAV-AUTH-01: Disponibilidad
        # -------------------------------------------------

        status, body, _ = java_get(
            "/actuator/health"
        )

        passed = check(
            "JAV-AUTH-01",
            "Disponibilidad del backend",
            status == 200
            and isinstance(body, dict)
            and body.get("status") == "UP",
            {
                "http_status": status
            }
        )

        require(
            passed,
            "Backend Java no disponible"
        )

        # -------------------------------------------------
        # JAV-AUTH-02: Login A
        # -------------------------------------------------

        status, user_a = login("A")

        passed = check(
            "JAV-AUTH-02",
            "Autenticacion Supabase usuario A",
            status == 200 and user_a is not None,
            {
                "http_status": status
            }
        )

        require(
            passed,
            "No se pudo autenticar al usuario A"
        )

        # -------------------------------------------------
        # JAV-AUTH-03: Login B
        # -------------------------------------------------

        status, user_b = login("B")

        passed = check(
            "JAV-AUTH-03",
            "Autenticacion Supabase usuario B",
            status == 200 and user_b is not None,
            {
                "http_status": status
            }
        )

        require(
            passed,
            "No se pudo autenticar al usuario B"
        )

        # -------------------------------------------------
        # JAV-AUTH-04: Identidad A
        # -------------------------------------------------

        status, body_a, headers_a = java_get(
            "/api/v1/auth/me",
            user_a["token"]
        )

        check(
            "JAV-AUTH-04",
            "Identidad usuario A en Java",
            valid_identity(
                status,
                body_a,
                user_a["id"]
            ),
            {
                "http_status": status,
                "expected_user_id": user_a["id"],
                "received_user_id": (
                    body_a.get("user_id")
                    if isinstance(body_a, dict)
                    else None
                )
            }
        )

        # -------------------------------------------------
        # JAV-AUTH-05: Identidad B
        # -------------------------------------------------

        status, body_b, _ = java_get(
            "/api/v1/auth/me",
            user_b["token"]
        )

        check(
            "JAV-AUTH-05",
            "Identidad usuario B en Java",
            valid_identity(
                status,
                body_b,
                user_b["id"]
            ),
            {
                "http_status": status,
                "expected_user_id": user_b["id"],
                "received_user_id": (
                    body_b.get("user_id")
                    if isinstance(body_b, dict)
                    else None
                )
            }
        )

        # -------------------------------------------------
        # JAV-AUTH-06: Identidades independientes
        # -------------------------------------------------

        distinct = (
            user_a["id"] != user_b["id"]
            and user_a["token"] != user_b["token"]
            and isinstance(body_a, dict)
            and isinstance(body_b, dict)
            and body_a.get("user_id") == user_a["id"]
            and body_b.get("user_id") == user_b["id"]
            and body_a.get("user_id")
                != body_b.get("user_id")
        )

        check(
            "JAV-AUTH-06",
            "Identidades independientes",
            distinct,
            {
                "different_identities": distinct
            }
        )

        # -------------------------------------------------
        # JAV-AUTH-07: Sin token
        # -------------------------------------------------

        status, _, headers = java_get(
            "/api/v1/auth/me"
        )

        check(
            "JAV-AUTH-07",
            "Rechazo de solicitud sin token",
            status == 401
            and "bearer" in headers.get(
                "www-authenticate", ""
            ).lower(),
            {
                "http_status": status
            }
        )

        # -------------------------------------------------
        # JAV-AUTH-08: Token mal formado
        # -------------------------------------------------

        status, _, _ = java_get(
            "/api/v1/auth/me",
            "token-invalido"
        )

        check(
            "JAV-AUTH-08",
            "Rechazo de token mal formado",
            status == 401,
            {
                "http_status": status
            }
        )

        # -------------------------------------------------
        # JAV-AUTH-09: JWT invalido
        # -------------------------------------------------

        invalid_jwt = (
            "eyJhbGciOiJIUzI1NiJ9."
            "eyJzdWIiOiJ0ZXN0In0."
            "invalidsignature"
        )

        status, _, _ = java_get(
            "/api/v1/auth/me",
            invalid_jwt
        )

        check(
            "JAV-AUTH-09",
            "Rechazo de JWT invalido",
            status == 401,
            {
                "http_status": status
            }
        )

        # -------------------------------------------------
        # JAV-AUTH-10: Actuator usuario A
        # -------------------------------------------------

        status, _, _ = java_get(
            "/actuator/metrics",
            user_a["token"]
        )

        check(
            "JAV-AUTH-10",
            "Acceso administrativo denegado a usuario A",
            status == 403,
            {
                "http_status": status
            }
        )

        # -------------------------------------------------
        # JAV-AUTH-11: Actuator usuario B
        # -------------------------------------------------

        status, _, _ = java_get(
            "/actuator/metrics",
            user_b["token"]
        )

        check(
            "JAV-AUTH-11",
            "Acceso administrativo denegado a usuario B",
            status == 403,
            {
                "http_status": status
            }
        )

        # -------------------------------------------------
        # JAV-AUTH-12: Proteccion de cache
        # -------------------------------------------------

        cache_control = headers_a.get(
            "cache-control",
            ""
        )

        check(
            "JAV-AUTH-12",
            "Proteccion de cache de identidad",
            "no-store" in cache_control.lower(),
            {
                "cache_control": cache_control
            }
        )

        # -------------------------------------------------
        # JAV-AUTH-13: Suplantacion de identidad
        # -------------------------------------------------

        status, body, _ = java_get(

            "/api/v1/auth/me?user_id=" +
            user_b["id"],

            user_a["token"],

            extra_headers={
                "X-User-Id": user_b["id"]
            }
        )

        check(
            "JAV-AUTH-13",
            "Identidad no alterada por parametros externos",
            valid_identity(
                status,
                body,
                user_a["id"]
            ),
            {
                "http_status": status,
                "identity_preserved": (
                    valid_identity(
                        status,
                        body,
                        user_a["id"]
                    )
                )
            }
        )

        # -------------------------------------------------
        # JAV-AUTH-14: Recuperacion
        # -------------------------------------------------

        status, body, _ = java_get(
            "/api/v1/auth/me",
            user_a["token"]
        )

        check(
            "JAV-AUTH-14",
            "Recuperacion despues de solicitudes invalidas",
            valid_identity(
                status,
                body,
                user_a["id"]
            ),
            {
                "http_status": status
            }
        )

    except Exception as error:

        # No imprimir respuestas completas, tokens
        # ni credenciales en los registros.

        print(
            "ERROR:",
            type(error).__name__
        )

        if isinstance(error, RuntimeError):
            print("DETALLE:", str(error))

    # =====================================================
    # RESUMEN
    # =====================================================

    passed = sum(
        item["result"] == "PASS"
        for item in RESULTS
    )

    failed = sum(
        item["result"] == "FAIL"
        for item in RESULTS
    )

    pending = EXPECTED_TESTS - len(RESULTS)

    valid = (
        passed == EXPECTED_TESTS
        and failed == 0
        and pending == 0
    )

    print()
    print("=" * 65)
    print("RESUMEN DE AUTENTICACION JAVA")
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
    print("Pruebas ejecutadas:", len(RESULTS))
    print("Pruebas aprobadas:", passed)
    print("Pruebas fallidas:", failed)
    print("Pruebas pendientes:", pending)
    print("Validacion:", valid)

    print("=" * 65)

    return 0 if valid else 1


if __name__ == "__main__":
    sys.exit(main())

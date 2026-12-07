
import sys
import json

from datetime import datetime, timezone

from test_java_auth import login, java_get


EXPECTED_FILTERS = {
    "mean",
    "sharpen",
    "laplacian",
    "gaussian",
    "sepia",
    "ups"
}


def main():

    results = []

    def check(code, description, passed):

        results.append(bool(passed))

        state = "PASS" if passed else "FAIL"

        print(f"[{state}] {code} - {description}")

    print("=" * 60)
    print("UPSGlam - Integracion Java y filtros GPU")
    print("Fecha UTC:", datetime.now(timezone.utc).isoformat())
    print("=" * 60)

    try:

        status, user_a = login("A")

        check(
            "JAV-GPU-01",
            "Autenticacion usuario A",
            status == 200 and user_a is not None
        )

        status, user_b = login("B")

        check(
            "JAV-GPU-02",
            "Autenticacion usuario B",
            status == 200 and user_b is not None
        )

        if user_a is None or user_b is None:
            raise RuntimeError("Autenticacion requerida")

        status, _, _ = java_get("/api/v1/filters")

        check(
            "JAV-GPU-03",
            "Acceso sin token rechazado",
            status == 401
        )

        status, body_a, headers = java_get(
            "/api/v1/filters",
            user_a["token"]
        )

        check(
            "JAV-GPU-04",
            "Consulta autenticada usuario A",
            status == 200
        )

        valid_body = isinstance(body_a, dict)

        filters = (
            body_a.get("filters", [])
            if valid_body else []
        )

        check(
            "JAV-GPU-05",
            "Cantidad exacta de filtros",
            valid_body
            and body_a.get("total") == 6
            and len(filters) == 6
        )

        ids = {
            item.get("id")
            for item in filters
            if isinstance(item, dict)
        }

        check(
            "JAV-GPU-06",
            "Identificadores CUDA correctos",
            ids == EXPECTED_FILTERS
        )

        check(
            "JAV-GPU-07",
            "Nombres y descripciones completos",
            len(filters) == 6
            and all(
                isinstance(item, dict)
                and bool(item.get("name"))
                and bool(item.get("description"))
                for item in filters
            )
        )

        status, body_b, _ = java_get(
            "/api/v1/filters",
            user_b["token"]
        )

        check(
            "JAV-GPU-08",
            "Consulta autenticada usuario B",
            status == 200
            and valid_body
            and body_b == body_a
        )

        check(
            "JAV-GPU-09",
            "Proteccion de cache",
            "no-store" in headers.get(
                "cache-control", ""
            ).lower()
        )

        status, _, _ = java_get(
            "/api/v1/filters",
            "token-invalido"
        )

        check(
            "JAV-GPU-10",
            "Token invalido rechazado",
            status == 401
        )

        print()
        print("Filtros recibidos desde Java:")

        print(
            json.dumps(
                filters,
                indent=2,
                ensure_ascii=False
            )
        )

    except Exception as error:

        print("ERROR:", type(error).__name__)

    passed = sum(results)
    failed = len(results) - passed
    pending = 10 - len(results)

    valid = (
        passed == 10
        and failed == 0
        and pending == 0
    )

    print()
    print("=" * 60)
    print("RESUMEN")
    print("=" * 60)
    print("Pruebas esperadas:", 10)
    print("Pruebas ejecutadas:", len(results))
    print("Pruebas aprobadas:", passed)
    print("Pruebas fallidas:", failed)
    print("Pruebas pendientes:", pending)
    print("Validacion:", valid)

    return 0 if valid else 1


if __name__ == "__main__":
    sys.exit(main())

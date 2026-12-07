
"""
UPSGlam - Diagnostico de privacidad y cache HTTP.

No modifica publicaciones, imagenes ni procesamientos.
No imprime credenciales ni tokens.
"""

import json
import hashlib
import uuid

from datetime import datetime, timezone
from urllib.request import Request, urlopen
from urllib.error import HTTPError
from urllib.parse import quote

from test_social_rls import (
    SUPABASE_URL,
    PUBLISHABLE_KEY,
    FIXTURE_PATH,
    login,
    select_rows,
)


def download_diagnostic(path, token, bypass_cache=False):

    url = (
        SUPABASE_URL
        + "/storage/v1/object/authenticated/processed/"
        + quote(path, safe="/")
    )

    headers = {
        "apikey": PUBLISHABLE_KEY,
        "Authorization": f"Bearer {token}",
    }

    if bypass_cache:

        url += "?diagnostic=" + uuid.uuid4().hex

        headers.update({
            "Cache-Control": "no-cache, no-store, max-age=0",
            "Pragma": "no-cache",
        })

    req = Request(
        url,
        headers=headers,
        method="GET",
    )

    try:

        with urlopen(req, timeout=30) as response:

            status = response.status
            body = response.read()
            response_headers = response.headers

    except HTTPError as error:

        status = error.code
        body = error.read()
        response_headers = error.headers

    selected_headers = {}

    for name in (
        "Content-Type",
        "Content-Length",
        "Cache-Control",
        "Age",
        "CF-Cache-Status",
        "X-Cache",
        "ETag",
        "Vary",
        "Date",
    ):

        selected_headers[name] = response_headers.get(name)

    result = {
        "http_status": status,
        "cache_bypass_requested": bypass_cache,
        "response_bytes": len(body),
        "sha256": hashlib.sha256(body).hexdigest(),
        "headers": selected_headers,
    }

    if status >= 400:

        result["error_body"] = body.decode(
            "utf-8",
            errors="replace",
        )[:500]

    return result


def main():

    print("=" * 65)
    print("UPSGlam - Diagnostico Storage y cache HTTP")
    print("=" * 65)

    print(
        "Fecha UTC:",
        datetime.now(timezone.utc).isoformat(),
    )

    fixture = json.loads(
        FIXTURE_PATH.read_text(encoding="utf-8")
    )

    a = next(
        item for item in fixture["users"]
        if item["label"] == "A"
    )

    b = next(
        item for item in fixture["users"]
        if item["label"] == "B"
    )

    user_a = login("A")
    user_b = login("B")

    if (
        user_a["id"] != a["user_id"]
        or user_b["id"] != b["user_id"]
        or user_a["id"] == user_b["id"]
    ):

        raise RuntimeError(
            "Identidades de prueba incorrectas"
        )

    status, rows = select_rows(
        "posts",
        user_a["token"],
        job_id=a["job_id"],
    )

    if status != 200 or rows != []:

        raise RuntimeError(
            "El procesamiento A debe estar sin publicar"
        )

    print("Identidades verificadas: True")
    print("Procesamiento A sin publicar: True")

    expected_sha = a["result_sha256"]

    cases = [
        ("DIAG-01", "Usuario B - descarga normal",
         user_b, False),

        ("DIAG-02", "Usuario B - evitar cache",
         user_b, True),

        ("DIAG-03", "Usuario A - descarga normal",
         user_a, False),

        ("DIAG-04", "Usuario A - evitar cache",
         user_a, True),

        ("DIAG-05", "Usuario B - nueva descarga normal",
         user_b, False),

        ("DIAG-06", "Usuario B - nueva solicitud sin cache",
         user_b, True),
    ]

    results = []

    for code, description, user, bypass in cases:

        result = download_diagnostic(
            a["result_path"],
            user["token"],
            bypass_cache=bypass,
        )

        result["test"] = code
        result["description"] = description

        result["matches_original_result"] = (
            result["sha256"] == expected_sha
        )

        if user["id"] == user_a["id"]:

            passed = (
                result["http_status"] == 200
                and result["matches_original_result"]
            )

        else:

            passed = result["http_status"] in (
                400, 401, 403, 404
            )

        result["validation"] = (
            "PASS" if passed else "FAIL"
        )

        results.append(result)

        print("\n" + "-" * 65)

        print(
            json.dumps(
                result,
                indent=2,
                ensure_ascii=False,
            )
        )

    passed = sum(
        item["validation"] == "PASS"
        for item in results
    )

    valid = passed == len(cases)

    print("\n" + "=" * 65)
    print("RESUMEN DEL DIAGNOSTICO")
    print("=" * 65)

    print("Pruebas ejecutadas:", len(cases))
    print("Pruebas aprobadas:", passed)
    print("Pruebas fallidas:", len(cases) - passed)
    print("Validacion:", valid)

    return 0 if valid else 1


if __name__ == "__main__":

    raise SystemExit(main())

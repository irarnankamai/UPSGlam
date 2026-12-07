
"""
UPSGlam - Pruebas funcionales Supabase Realtime.

Version corregida:
- Respeta los permisos INSERT por columnas.
- PostgreSQL genera los identificadores.
- Valida eventos entre dos usuarios autenticados.
- Registra tiempos reales de recepcion.
- Limpieza segura de datos temporales.
- No imprime credenciales ni tokens.
"""

import os
import json
import time
import uuid
import queue
import threading

from pathlib import Path
from datetime import datetime, timezone
from urllib.parse import urlencode
from urllib.request import Request, urlopen
from urllib.error import HTTPError

import websocket


URL = os.environ["SUPABASE_URL"].rstrip("/")
KEY = os.environ["SUPABASE_PUBLISHABLE_KEY"]

FIXTURE = (
    Path(__file__).resolve().parents[1]
    / "seeds"
    / "storage_fixture.json"
)

TIMEOUT = 20
RESULTS = []

SOCIAL_TABLES = {
    "posts",
    "likes",
    "comments",
}


# =========================================================
# FUNCIONES GENERALES
# =========================================================

def require(condition, message):

    if not condition:
        raise RuntimeError(message)


def rest(method, path, token=None, payload=None):

    headers = {
        "apikey": KEY,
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
        URL + path,
        data=data,
        headers=headers,
        method=method,
    )

    try:

        with urlopen(req, timeout=30) as response:

            status = response.status
            body = response.read()

    except HTTPError as error:

        status = error.code
        body = error.read()

    try:

        result = json.loads(body) if body else None

    except ValueError:

        result = None

    return status, result


def login(label):

    status, data = rest(
        "POST",
        "/auth/v1/token?grant_type=password",
        payload={
            "email": os.environ[f"TEST_USER_{label}_EMAIL"],
            "password": os.environ[
                f"TEST_USER_{label}_PASSWORD"
            ],
        },
    )

    require(
        status == 200
        and isinstance(data, dict)
        and "access_token" in data,
        f"Error de autenticacion del usuario {label}",
    )

    return {
        "id": data["user"]["id"],
        "token": data["access_token"],
    }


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

        print(json.dumps(
            detail,
            ensure_ascii=False,
        ))

    return passed


# =========================================================
# CLIENTE WEBSOCKET REALTIME
# =========================================================

class RealtimeClient:

    def __init__(self, label, token):

        self.label = label
        self.token = token

        self.ws = None

        self.events = queue.Queue()
        self.replies = queue.Queue()
        self.errors = queue.Queue()

        self.stop = threading.Event()
        self.send_lock = threading.Lock()

        self.counter = 0

        self.reader = None
        self.heartbeat = None

        self.topic = (
            "realtime:upsglam-test-"
            + label.lower()
            + "-"
            + uuid.uuid4().hex[:12]
        )

    def send(self, topic, event, payload):

        with self.send_lock:

            self.counter += 1

            ref = str(self.counter)

            self.ws.send(json.dumps({
                "topic": topic,
                "event": event,
                "payload": payload,
                "ref": ref,
            }))

            return ref

    def connect(self):

        ws_url = (
            URL.replace("https://", "wss://", 1)
            + "/realtime/v1/websocket?"
            + urlencode({
                "apikey": KEY,
                "vsn": "1.0.0",
            })
        )

        self.ws = websocket.create_connection(
            ws_url,
            timeout=10,
        )

        self.ws.settimeout(1)

        self.reader = threading.Thread(
            target=self.read_loop,
            daemon=True,
        )

        self.reader.start()

        self.heartbeat = threading.Thread(
            target=self.heartbeat_loop,
            daemon=True,
        )

        self.heartbeat.start()

    def read_loop(self):

        while not self.stop.is_set():

            try:

                raw = self.ws.recv()

                if not raw:

                    raise RuntimeError(
                        "Conexion cerrada"
                    )

                message = json.loads(raw)

                event = message.get("event")

                if event == "postgres_changes":

                    data = message.get(
                        "payload", {}
                    ).get("data", {})

                    self.events.put({
                        "received_at": time.monotonic(),
                        "data": data,
                    })

                elif event == "phx_reply":

                    if message.get("topic") != "phoenix":

                        self.replies.put(message)

                elif event in ("phx_error", "phx_close"):

                    raise RuntimeError(
                        f"Evento de conexion: {event}"
                    )

            except websocket.WebSocketTimeoutException:

                continue

            except Exception as error:

                if not self.stop.is_set():

                    self.errors.put(
                        type(error).__name__
                    )

                break

    def heartbeat_loop(self):

        while not self.stop.wait(20):

            try:

                self.send(
                    "phoenix",
                    "heartbeat",
                    {},
                )

            except Exception as error:

                if not self.stop.is_set():

                    self.errors.put(
                        type(error).__name__
                    )

                break

    def subscribe(self):

        ref = self.send(
            self.topic,
            "phx_join",
            {
                "config": {
                    "broadcast": {
                        "ack": False,
                        "self": False,
                    },
                    "presence": {
                        "key": "",
                    },
                    "postgres_changes": [
                        {
                            "event": "*",
                            "schema": "public",
                            "table": table,
                        }
                        for table in sorted(SOCIAL_TABLES)
                    ],
                },
                "access_token": self.token,
            },
        )

        deadline = time.monotonic() + TIMEOUT

        while time.monotonic() < deadline:

            if not self.errors.empty():

                raise RuntimeError(
                    "Error WebSocket: "
                    + self.errors.get()
                )

            try:

                reply = self.replies.get(timeout=1)

            except queue.Empty:

                continue

            if reply.get("ref") != ref:

                continue

            payload = reply.get("payload", {})

            require(
                payload.get("status") == "ok",
                "Suscripcion rechazada",
            )

            subscriptions = payload.get(
                "response", {}
            ).get("postgres_changes", [])

            tables = {
                item.get("table")
                for item in subscriptions
                if item.get("id") is not None
            }

            require(
                tables == SOCIAL_TABLES,
                "Suscripciones incompletas",
            )

            return sorted(tables)

        raise RuntimeError(
            "Timeout de suscripcion"
        )

    def wait_event(
        self,
        table,
        operation,
        expected,
        started,
    ):

        deadline = time.monotonic() + TIMEOUT

        while time.monotonic() < deadline:

            if not self.errors.empty():

                raise RuntimeError(
                    "Error WebSocket: "
                    + self.errors.get()
                )

            try:

                event = self.events.get(timeout=1)

            except queue.Empty:

                continue

            data = event["data"]

            if event["received_at"] < started:

                continue

            if data.get("schema") != "public":

                continue

            if data.get("table") != table:

                continue

            if data.get("type") != operation:

                continue

            record = (
                data.get("old_record", {})
                if operation == "DELETE"
                else data.get("record", {})
            )

            if not all(
                record.get(key) == value
                for key, value in expected.items()
            ):

                continue

            return {
                "receiver": self.label,
                "table": table,
                "operation": operation,
                "record": record,
                "latency_ms": round(
                    (
                        event["received_at"] - started
                    ) * 1000,
                    3,
                ),
            }

        return None

    def close(self):

        self.stop.set()

        if self.ws is not None:

            try:

                self.ws.close(timeout=2)

            except Exception:

                pass

        for thread in (
            self.reader,
            self.heartbeat,
        ):

            if thread is not None:

                thread.join(timeout=2)


# =========================================================
# OPERACIONES REST Y VALIDACION DE EVENTOS
# =========================================================

def mutation(
    method,
    table,
    token,
    payload=None,
    filters="",
):

    started = time.monotonic()

    status, rows = rest(
        method,
        "/rest/v1/" + table + filters,
        token=token,
        payload=payload,
    )

    expected = 201 if method == "POST" else 200

    valid = (
        status == expected
        and isinstance(rows, list)
        and len(rows) == 1
    )

    if not valid:

        print("\nDETALLE DEL ERROR REST:")

        print(json.dumps({
            "method": method,
            "table": table,
            "http_status": status,
            "response": rows,
        }, indent=2, ensure_ascii=False))

    require(
        valid,
        f"Operacion {method} {table}: HTTP {status}",
    )

    return rows[0], started


def event_check(
    code,
    description,
    receiver,
    table,
    operation,
    expected,
    started,
):

    event = receiver.wait_event(
        table,
        operation,
        expected,
        started,
    )

    check(
        code,
        description,
        event is not None,
        event if event is not None else {
            "reason": "Timeout esperando evento",
            "receiver": receiver.label,
            "table": table,
            "operation": operation,
            "expected": expected,
            "timeout_seconds": TIMEOUT,
        },
    )


# =========================================================
# PROGRAMA PRINCIPAL
# =========================================================

def main():

    print("=" * 65)
    print("UPSGlam - Pruebas Supabase Realtime")
    print("Version corregida - UUID generados por PostgreSQL")
    print("=" * 65)

    print(
        "Fecha UTC:",
        datetime.now(timezone.utc).isoformat(),
    )

    fixture = json.loads(
        FIXTURE.read_text(encoding="utf-8")
    )

    users = {
        item["label"]: item
        for item in fixture["users"]
    }

    a = login("A")
    b = login("B")

    require(
        a["id"] == users["A"]["user_id"]
        and b["id"] == users["B"]["user_id"]
        and a["id"] != b["id"],
        "Identidades incorrectas",
    )

    print("Identidades verificadas: True")

    ta = a["token"]
    tb = b["token"]

    job_id = users["A"]["job_id"]

    # Verificar que el procesamiento no tiene
    # una publicacion previa.

    status, rows = rest(
        "GET",
        "/rest/v1/posts?select=id&job_id=eq."
        + job_id,
        token=ta,
    )

    require(
        status == 200 and rows == [],
        "El procesamiento debe estar sin publicar",
    )

    ca = RealtimeClient("A", ta)
    cb = RealtimeClient("B", tb)

    # Los UUID se recuperan de PostgreSQL.
    post_id = None
    comment_id = None

    caption = "Realtime-" + uuid.uuid4().hex

    post_attempted = False
    cleanup_ok = False

    try:

        # -------------------------------------------------
        # RT-01 y RT-02: conexiones WebSocket
        # -------------------------------------------------

        ca.connect()

        check(
            "RT-01",
            "Conexion WebSocket de A",
            ca.ws.connected,
        )

        cb.connect()

        check(
            "RT-02",
            "Conexion WebSocket de B",
            cb.ws.connected,
        )

        # -------------------------------------------------
        # RT-03 y RT-04: suscripciones autenticadas
        # -------------------------------------------------

        tables_a = ca.subscribe()

        check(
            "RT-03",
            "Suscripcion autenticada de A",
            True,
            tables_a,
        )

        tables_b = cb.subscribe()

        check(
            "RT-04",
            "Suscripcion autenticada de B",
            True,
            tables_b,
        )

        # -------------------------------------------------
        # RT-05: crear publicacion
        # No se envia la columna id.
        # -------------------------------------------------

        post_attempted = True

        row, started = mutation(
            "POST",
            "posts",
            ta,
            {
                "user_id": a["id"],
                "job_id": job_id,
                "caption": caption,
            },
        )

        post_id = row["id"]

        require(
            str(uuid.UUID(post_id)) == post_id,
            "UUID de publicacion incorrecto",
        )

        print(
            "Publicacion generada por PostgreSQL:",
            post_id,
        )

        event_check(
            "RT-05",
            "B recibe nueva publicacion de A",
            cb,
            "posts",
            "INSERT",
            {
                "id": post_id,
                "user_id": a["id"],
                "job_id": job_id,
                "caption": caption,
            },
            started,
        )

        # -------------------------------------------------
        # RT-06: actualizar publicacion
        # -------------------------------------------------

        new_caption = caption + "-actualizada"

        row, started = mutation(
            "PATCH",
            "posts",
            ta,
            {"caption": new_caption},
            "?id=eq." + post_id,
        )

        event_check(
            "RT-06",
            "B recibe publicacion actualizada",
            cb,
            "posts",
            "UPDATE",
            {
                "id": post_id,
                "caption": new_caption,
            },
            started,
        )

        # -------------------------------------------------
        # RT-07: crear like
        # -------------------------------------------------

        row, started = mutation(
            "POST",
            "likes",
            tb,
            {
                "post_id": post_id,
                "user_id": b["id"],
            },
        )

        event_check(
            "RT-07",
            "A recibe like de B",
            ca,
            "likes",
            "INSERT",
            {
                "post_id": post_id,
                "user_id": b["id"],
            },
            started,
        )

        # -------------------------------------------------
        # RT-08: eliminar like
        # -------------------------------------------------

        row, started = mutation(
            "DELETE",
            "likes",
            tb,
            filters=(
                "?post_id=eq." + post_id
                + "&user_id=eq." + b["id"]
            ),
        )

        event_check(
            "RT-08",
            "A recibe eliminacion de like",
            ca,
            "likes",
            "DELETE",
            {
                "post_id": post_id,
                "user_id": b["id"],
            },
            started,
        )

        # -------------------------------------------------
        # RT-09: crear comentario
        # No se envia la columna id.
        # -------------------------------------------------

        content = "Comentario de prueba Realtime"

        row, started = mutation(
            "POST",
            "comments",
            tb,
            {
                "post_id": post_id,
                "user_id": b["id"],
                "content": content,
            },
        )

        comment_id = row["id"]

        require(
            str(uuid.UUID(comment_id)) == comment_id,
            "UUID de comentario incorrecto",
        )

        print(
            "Comentario generado por PostgreSQL:",
            comment_id,
        )

        event_check(
            "RT-09",
            "A recibe comentario de B",
            ca,
            "comments",
            "INSERT",
            {
                "id": comment_id,
                "post_id": post_id,
                "user_id": b["id"],
                "content": content,
            },
            started,
        )

        # -------------------------------------------------
        # RT-10: actualizar comentario
        # -------------------------------------------------

        updated_content = content + " actualizado"

        row, started = mutation(
            "PATCH",
            "comments",
            tb,
            {"content": updated_content},
            "?id=eq." + comment_id,
        )

        event_check(
            "RT-10",
            "A recibe comentario actualizado",
            ca,
            "comments",
            "UPDATE",
            {
                "id": comment_id,
                "content": updated_content,
            },
            started,
        )

        # -------------------------------------------------
        # RT-11: eliminar comentario
        # -------------------------------------------------

        row, started = mutation(
            "DELETE",
            "comments",
            tb,
            filters="?id=eq." + comment_id,
        )

        event_check(
            "RT-11",
            "A recibe eliminacion de comentario",
            ca,
            "comments",
            "DELETE",
            {"id": comment_id},
            started,
        )

        # -------------------------------------------------
        # RT-12: eliminar publicacion
        # -------------------------------------------------

        row, started = mutation(
            "DELETE",
            "posts",
            ta,
            filters="?id=eq." + post_id,
        )

        event_check(
            "RT-12",
            "B recibe eliminacion de publicacion",
            cb,
            "posts",
            "DELETE",
            {"id": post_id},
            started,
        )

        # -------------------------------------------------
        # RT-13: alcance de suscripciones sociales
        # -------------------------------------------------

        unexpected = []

        for client in (ca, cb):

            while True:

                try:

                    item = client.events.get_nowait()

                except queue.Empty:

                    break

                table = item["data"].get("table")

                if table not in SOCIAL_TABLES:

                    unexpected.append(table)

        check(
            "RT-13",
            "Suscripciones limitadas a tablas sociales",
            set(tables_a) == SOCIAL_TABLES
            and set(tables_b) == SOCIAL_TABLES
            and not unexpected
            and ca.errors.empty()
            and cb.errors.empty(),
            {
                "tables_A": tables_a,
                "tables_B": tables_b,
                "unexpected": unexpected,
                "scope": "subscription_scope",
            },
        )

    finally:

        # -------------------------------------------------
        # RT-14: limpieza segura y conservacion
        # -------------------------------------------------

        ca.close()
        cb.close()

        try:

            social_clean = True

            # Si el POST se ejecuto pero la respuesta
            # no llego, recuperar solo la publicacion
            # identificada por el marcador de esta prueba.

            if post_id is None and post_attempted:

                filters = urlencode({
                    "select": "id",
                    "user_id": "eq." + a["id"],
                    "job_id": "eq." + job_id,
                    "caption": "eq." + caption,
                })

                status, rows = rest(
                    "GET",
                    "/rest/v1/posts?" + filters,
                    token=ta,
                )

                if status == 200 and isinstance(rows, list):

                    if len(rows) == 1:

                        post_id = rows[0]["id"]

                    elif len(rows) > 1:

                        social_clean = False

                else:

                    social_clean = False

            if post_id is not None:

                # Eliminar exclusivamente la publicacion
                # creada durante esta prueba.
                # Likes y comentarios asociados se
                # eliminan mediante ON DELETE CASCADE.

                status, rows = rest(
                    "DELETE",
                    "/rest/v1/posts?id=eq." + post_id
                    + "&user_id=eq." + a["id"],
                    token=ta,
                )

                social_clean = (
                    social_clean
                    and status in (200, 204)
                )

                for table, field in (
                    ("posts", "id"),
                    ("likes", "post_id"),
                    ("comments", "post_id"),
                ):

                    status, rows = rest(
                        "GET",
                        "/rest/v1/" + table
                        + "?select=*&"
                        + field + "=eq." + post_id,
                        token=ta,
                    )

                    social_clean = (
                        social_clean
                        and status == 200
                        and rows == []
                    )

            # Verificar que el procesamiento de A
            # vuelve a estar sin publicar.

            status, rows = rest(
                "GET",
                "/rest/v1/posts?select=id&job_id=eq."
                + job_id,
                token=ta,
            )

            social_clean = (
                social_clean
                and status == 200
                and rows == []
            )

            # Comprobar que los registros originales
            # de ambos usuarios se conservan.

            conserved = True

            for label, user in (
                ("A", a),
                ("B", b),
            ):

                for table, field in (
                    ("images", "image_id"),
                    ("processing_jobs", "job_id"),
                ):

                    status, rows = rest(
                        "GET",
                        "/rest/v1/" + table
                        + "?select=id,user_id&id=eq."
                        + users[label][field],
                        token=user["token"],
                    )

                    conserved = (
                        conserved
                        and status == 200
                        and isinstance(rows, list)
                        and len(rows) == 1
                        and rows[0]["id"]
                        == users[label][field]
                        and rows[0]["user_id"]
                        == user["id"]
                    )

            cleanup_ok = social_clean and conserved

            check(
                "RT-14",
                "Limpieza y conservacion de registros",
                cleanup_ok,
                {
                    "social_clean": social_clean,
                    "records_preserved": conserved,
                },
            )

        except Exception as error:

            check(
                "RT-14",
                "Limpieza y conservacion de registros",
                False,
                {
                    "error_type": type(error).__name__,
                },
            )

    return cleanup_ok


# =========================================================
# EJECUCION Y RESUMEN FINAL
# =========================================================

if __name__ == "__main__":

    completed = False

    try:

        completed = main()

    except Exception as error:

        print(
            "ERROR:",
            type(error).__name__,
            str(error),
        )

    passed = sum(
        item["result"] == "PASS"
        for item in RESULTS
    )

    failed = len(RESULTS) - passed

    pending = max(
        0,
        14 - len(RESULTS),
    )

    valid = (
        completed
        and len(RESULTS) == 14
        and failed == 0
    )

    print("\n" + "=" * 65)
    print("RESUMEN DE PRUEBAS REALTIME")
    print("=" * 65)

    print(json.dumps(
        RESULTS,
        indent=2,
        ensure_ascii=False,
    ))

    print("\nPruebas esperadas: 14")
    print("Pruebas ejecutadas:", len(RESULTS))
    print("Pruebas aprobadas:", passed)
    print("Pruebas fallidas:", failed)
    print("Pruebas pendientes:", pending)
    print("Validacion:", valid)
    print("=" * 65)

    raise SystemExit(
        0 if valid else 1
    )

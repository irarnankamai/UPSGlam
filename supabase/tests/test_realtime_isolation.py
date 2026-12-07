"""
UPSGlam - Prueba negativa de aislamiento Realtime.

Verifica la ausencia de eventos de profiles mediante
una suscripcion general al esquema public.

Incluye controles positivos antes y despues,
restauracion de datos y conservacion de registros.
"""

import json
import time
import uuid
import queue
import traceback

from datetime import datetime, timezone

from test_realtime import (
    RealtimeClient,
    login,
    rest,
    require,
    mutation,
    check,
    RESULTS,
    FIXTURE,
)


OBSERVATION_SECONDS = 10


def report_error(label, error):
    """Registrar ubicacion sin imprimir tokens ni datos de excepciones."""
    print(label + ":", type(error).__name__)
    for frame in traceback.extract_tb(error.__traceback__):
        print("Ubicacion:", frame.filename, "linea:", frame.lineno,
              "funcion:", frame.name)


# =========================================================
# SUSCRIPCION GENERAL AL ESQUEMA PUBLIC
# =========================================================


class IsolationClient(RealtimeClient):

    def __init__(self, label, token):

        super().__init__(label, token)

        self.system_messages = queue.Queue()

    def read_loop(self):

        import websocket

        while not self.stop.is_set():

            try:

                raw = self.ws.recv()

                if not raw:

                    raise RuntimeError("Conexion cerrada")

                message = json.loads(raw)

                event = message.get("event")
                payload = message.get("payload", {})

                if event == "postgres_changes":

                    data = payload.get("data", {})

                    print(
                        "[EVENTO REALTIME]",
                        json.dumps({
                            "schema": data.get("schema"),
                            "table": data.get("table"),
                            "operation": data.get("type"),
                        }),
                    )

                    self.events.put({
                        "received_at": time.monotonic(),
                        "data": data,
                    })

                elif event == "phx_reply":

                    if message.get("topic") != "phoenix":

                        self.replies.put(message)

                elif event == "system":

                    diagnostic = {
                        "status": payload.get("status"),
                        "extension": payload.get("extension"),
                    }

                    print(
                        "[SYSTEM]",
                        json.dumps(diagnostic),
                    )

                    self.system_messages.put(payload)

                elif event in ("phx_error", "phx_close"):

                    raise RuntimeError(
                        "Evento de conexion: " + event
                    )

            except websocket.WebSocketTimeoutException:

                continue

            except Exception as error:

                if not self.stop.is_set():

                    self.errors.put(type(error).__name__)

                break

    def subscribe_public(self):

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
                        }
                    ],
                },
                "access_token": self.token,
            },
        )

        deadline = time.monotonic() + 30

        subscriptions = None

        while time.monotonic() < deadline:

            require(
                self.errors.empty(),
                "Error de conexion WebSocket",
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
                "Suscripcion general rechazada",
            )

            subscriptions = payload.get(
                "response", {}
            ).get("postgres_changes", [])

            require(
                any(
                    item.get("schema") == "public"
                    and item.get("event") == "*"
                    and item.get("table") in (None, "*", "")
                    and item.get("id") is not None
                    for item in subscriptions
                ),
                "Suscripcion general no confirmada",
            )

            break

        require(
            subscriptions is not None,
            "Timeout esperando phx_reply",
        )

        # Esperar confirmacion adicional del sistema.

        deadline = time.monotonic() + 30

        while time.monotonic() < deadline:

            require(
                self.errors.empty(),
                "Error WebSocket durante suscripcion",
            )

            try:

                system = self.system_messages.get(timeout=1)

            except queue.Empty:

                continue

            if system.get("extension") != "postgres_changes":

                continue

            require(
                system.get("status") == "ok",
                "Realtime informo un error de suscripcion",
            )

            print(
                "Suscripcion PostgreSQL confirmada: True"
            )

            return subscriptions

        raise RuntimeError(
            "Timeout esperando confirmacion system "
            "de postgres_changes"
        )



# =========================================================
# OBSERVACION DE EVENTOS
# =========================================================

def observe_private_events(client, started):

    deadline = (
        time.monotonic()
        + OBSERVATION_SECONDS
    )

    private_tables = {
        "profiles",
        "images",
        "processing_jobs",
    }

    unexpected = []
    observed = 0

    while time.monotonic() < deadline:

        require(
            client.errors.empty(),
            "Conexion interrumpida durante observacion",
        )

        remaining = deadline - time.monotonic()

        if remaining <= 0:

            break

        try:

            event = client.events.get(
                timeout=min(1, remaining)
            )

        except queue.Empty:

            continue

        if event["received_at"] < started:

            continue

        data = event["data"]

        observed += 1

        if (
            data.get("schema") == "public"
            and data.get("table") in private_tables
        ):

            unexpected.append({
                "table": data.get("table"),
                "operation": data.get("type"),
            })

    require(
        client.errors.empty(),
        "Conexion WebSocket no disponible",
    )

    return {
        "observation_seconds": OBSERVATION_SECONDS,
        "observed_events": observed,
        "unexpected_private_events": unexpected,
    }


# =========================================================
# VERIFICACION DE REGISTROS
# =========================================================

def verify_records(users, sessions):

    for label in ("A", "B"):

        user = sessions[label]

        for table, field in (
            ("images", "image_id"),
            ("processing_jobs", "job_id"),
        ):

            record_id = users[label][field]

            status, rows = rest(
                "GET",
                "/rest/v1/" + table
                + "?select=id,user_id&id=eq."
                + record_id,
                token=user["token"],
            )

            if not (
                status == 200
                and isinstance(rows, list)
                and len(rows) == 1
                and rows[0]["id"] == record_id
                and rows[0]["user_id"] == user["id"]
            ):

                return False

    return True


# =========================================================
# PROGRAMA PRINCIPAL
# =========================================================

def main():

    print("=" * 65)
    print("UPSGlam - Aislamiento de eventos Realtime")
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

    identities_ok = (
        a["id"] == users["A"]["user_id"]
        and b["id"] == users["B"]["user_id"]
        and a["id"] != b["id"]
    )

    check(
        "ISO-01",
        "Autenticacion de dos usuarios",
        identities_ok,
    )

    require(
        identities_ok,
        "Identidades incorrectas",
    )

    ta = a["token"]
    tb = b["token"]

    job_id = users["A"]["job_id"]

    marker = uuid.uuid4().hex

    caption = "Isolation-" + marker

    temporary_name = "Isolation-" + marker[:20]

    post_id = None
    post_attempted = False
    profile_attempted = False

    client = IsolationClient("B", tb)

    # Obtener el nombre original del usuario A.

    status, rows = rest(
        "GET",
        "/rest/v1/profiles"
        + "?select=id,display_name&id=eq."
        + a["id"],
        token=ta,
    )

    require(
        status == 200
        and isinstance(rows, list)
        and len(rows) == 1,
        "No se pudo consultar el perfil original",
    )

    original_name = rows[0]["display_name"]

    # Comprobar que el trabajo no esta publicado.

    status, rows = rest(
        "GET",
        "/rest/v1/posts?select=id&job_id=eq."
        + job_id,
        token=ta,
    )

    require(
        status == 200 and rows == [],
        "El procesamiento ya tiene una publicacion",
    )

    try:

        # ISO-02: conexion WebSocket.

        client.connect()

        check(
            "ISO-02",
            "Conexion WebSocket autenticada",
            client.ws.connected,
        )

        # ISO-03: suscripcion general.

        subscriptions = client.subscribe_public()

        check(
            "ISO-03",
            "Suscripcion general al esquema public",
            True,
            subscriptions,
        )

        # ISO-04: control positivo inicial.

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

        event = client.wait_event(
            "posts",
            "INSERT",
            {
                "id": post_id,
                "caption": caption,
            },
            started,
        )

        check(
            "ISO-04",
            "Control positivo inicial: INSERT posts",
            event is not None,
            event if event is not None else {
                "reason": "Timeout esperando evento INSERT",
                "table": "posts",
                "post_id": post_id,
                "expected_caption": caption,
                "websocket_connected": client.ws.connected,
                "connection_errors": not client.errors.empty(),
            },
        )

        require(
            event is not None,
            "Control positivo inicial fallido",
        )

        # ISO-05: modificar temporalmente profiles.

        profile_attempted = True

        row, started = mutation(
            "PATCH",
            "profiles",
            ta,
            {
                "display_name": temporary_name,
            },
            "?id=eq." + a["id"],
        )

        # Verificar desde el usuario B que el cambio
        # realmente existe en la base de datos.

        status, rows = rest(
            "GET",
            "/rest/v1/profiles"
            + "?select=id,display_name&id=eq."
            + a["id"],
            token=tb,
        )

        profile_changed = (
            row.get("display_name") == temporary_name
            and status == 200
            and isinstance(rows, list)
            and len(rows) == 1
            and rows[0]["display_name"] == temporary_name
        )

        check(
            "ISO-05",
            "Modificacion temporal de profiles",
            profile_changed,
        )

        require(
            profile_changed,
            "No se confirmo la modificacion",
        )

        # ISO-06: observar eventos privados.

        observation = observe_private_events(
            client,
            started,
        )

        check(
            "ISO-06",
            "Ausencia de eventos de tablas privadas",
            not observation[
                "unexpected_private_events"
            ],
            observation,
        )

        # ISO-07: control positivo posterior.

        new_caption = caption + "-updated"

        row, started = mutation(
            "PATCH",
            "posts",
            ta,
            {
                "caption": new_caption,
            },
            "?id=eq." + post_id,
        )

        event = client.wait_event(
            "posts",
            "UPDATE",
            {
                "id": post_id,
                "caption": new_caption,
            },
            started,
        )

        check(
            "ISO-07",
            "Control positivo posterior: UPDATE posts",
            event is not None,
            event,
        )

    finally:

        try:
            client.close()
        except Exception as error:
            report_error("Error cerrando WebSocket", error)

        # ISO-08: restauracion y limpieza.

        restored = not profile_attempted
        social_clean = False

        try:

            if profile_attempted:

                status, rows = rest(
                    "PATCH",
                    "/rest/v1/profiles?id=eq."
                    + a["id"],
                    token=ta,
                    payload={
                        "display_name": original_name,
                    },
                )

                require(status == 200, "Error HTTP al restaurar perfil")

                status, rows = rest(
                    "GET",
                    "/rest/v1/profiles"
                    + "?select=id,display_name&id=eq."
                    + a["id"],
                    token=ta,
                )

                restored = (
                    status == 200
                    and isinstance(rows, list)
                    and len(rows) == 1
                    and rows[0]["display_name"]
                    == original_name
                )

        except Exception as error:

            restored = False
            report_error("Error restaurando perfil", error)

        try:

            # Recuperar la publicacion temporal
            # si el POST se realizo sin respuesta.

            if post_id is None and post_attempted:

                status, rows = rest(
                    "GET",
                    "/rest/v1/posts?select=id"
                    + "&job_id=eq." + job_id
                    + "&user_id=eq." + a["id"]
                    + "&caption=eq." + caption,
                    token=ta,
                )

                if (
                    status == 200
                    and isinstance(rows, list)
                    and len(rows) == 1
                ):

                    post_id = rows[0]["id"]

            if post_id is not None:

                status, rows = rest(
                    "DELETE",
                    "/rest/v1/posts?id=eq."
                    + post_id
                    + "&user_id=eq." + a["id"]
                    + "&job_id=eq." + job_id,
                    token=ta,
                )
                require(status in (200, 204), "Error HTTP al eliminar publicacion")

            status, rows = rest(
                "GET",
                "/rest/v1/posts?select=id&job_id=eq."
                + job_id,
                token=ta,
            )

            social_clean = (
                status == 200 and rows == []
            )

        except Exception as error:

            social_clean = False
            report_error("Error limpiando publicacion", error)

        check(
            "ISO-08",
            "Restauracion del perfil y limpieza",
            restored and social_clean,
            {
                "profile_restored": restored,
                "social_clean": social_clean,
            },
        )

        # ISO-09: conservacion de registros.

        conserved = False

        try:

            conserved = verify_records(
                users,
                {"A": a, "B": b},
            )

        except Exception as error:

            report_error("Error verificando registros", error)

        check(
            "ISO-09",
            "Conservacion de imagenes y procesamientos",
            conserved,
            {
                "records_preserved": conserved,
            },
        )


# =========================================================
# RESUMEN FINAL
# =========================================================

if __name__ == "__main__":

    completed = False

    try:

        main()

        completed = True

    except Exception as error:

        report_error("ERROR", error)

    passed = sum(
        item["result"] == "PASS"
        for item in RESULTS
    )

    failed = len(RESULTS) - passed

    pending = max(
        0,
        9 - len(RESULTS),
    )

    valid = (
        completed
        and len(RESULTS) == 9
        and failed == 0
    )

    print("\n" + "=" * 65)
    print("RESUMEN DE AISLAMIENTO REALTIME")
    print("=" * 65)

    print(json.dumps(
        RESULTS,
        indent=2,
        ensure_ascii=False,
    ))

    print("\nPruebas esperadas: 9")
    print("Pruebas ejecutadas:", len(RESULTS))
    print("Pruebas aprobadas:", passed)
    print("Pruebas fallidas:", failed)
    print("Pruebas pendientes:", pending)
    print("Validacion:", valid)
    print("=" * 65)

    raise SystemExit(
        0 if valid else 1
    )

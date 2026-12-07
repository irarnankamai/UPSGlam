
from starlette.responses import JSONResponse

from app.core.config import MAX_FILE_BYTES


MAX_REQUEST_BYTES = (
    MAX_FILE_BYTES + 1024 * 1024
)


class RequestTooLarge(Exception):
    pass


class RequestSizeMiddleware:

    def __init__(self, app):

        self.app = app

    async def __call__(
        self,
        scope,
        receive,
        send
    ):

        if (
            scope["type"] != "http"
            or scope["method"] != "POST"
            or scope["path"] != "/api/v1/process"
        ):

            await self.app(
                scope,
                receive,
                send
            )

            return

        headers = dict(scope["headers"])

        content_length = headers.get(
            b"content-length"
        )

        if content_length is not None:

            try:

                size = int(content_length)

                if size < 0:
                    raise ValueError()

            except ValueError:

                response = JSONResponse(
                    status_code=400,
                    content={
                        "detail": "Content-Length invalido"
                    }
                )

                await response(
                    scope,
                    receive,
                    send
                )

                return

            if size > MAX_REQUEST_BYTES:

                response = JSONResponse(
                    status_code=413,
                    content={
                        "detail": "Solicitud demasiado grande"
                    }
                )

                await response(
                    scope,
                    receive,
                    send
                )

                return

        received = 0

        async def limited_receive():

            nonlocal received

            message = await receive()

            if message["type"] == "http.request":

                received += len(
                    message.get("body", b"")
                )

                if received > MAX_REQUEST_BYTES:

                    raise RequestTooLarge()

            return message

        await self.app(
            scope,
            limited_receive,
            send
        )

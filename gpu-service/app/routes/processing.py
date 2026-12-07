
import secrets

from uuid import UUID

from fastapi import (
    APIRouter,
    Request,
    UploadFile,
    File,
    Form,
    Header,
    HTTPException
)

from starlette.concurrency import run_in_threadpool

from app.core.config import (
    API_PREFIX,
    INTERNAL_API_KEY,
    MAX_FILE_BYTES,
    MAX_IN_FLIGHT_REQUESTS
)

from app.core.exceptions import ProcessingError

from app.core.logging_config import logger

from app.models.schemas import ProcessingResponse

from app.services.processing_service import process_image


router = APIRouter(
    prefix=API_PREFIX,
    tags=["Image Processing"]
)


@router.post(
    "/process",
    response_model=ProcessingResponse,
    response_model_exclude_none=True
)
async def process(
    request: Request,

    image: UploadFile = File(...),

    filter: str = Form(...),

    request_id: UUID = Form(...),

    user_id: UUID = Form(...),

    opacity: float | None = Form(None),

    logo_width: float | None = Form(None),

    x_internal_api_key: str | None = Header(None)
):

    event = {
        "request_id": str(request_id),
        "user_id": str(user_id),
        "filter": filter
    }

    admitted = False

    try:

        if (
            not INTERNAL_API_KEY
            or not x_internal_api_key
            or not secrets.compare_digest(
                x_internal_api_key,
                INTERNAL_API_KEY
            )
        ):

            raise ProcessingError(
                401,
                "UNAUTHORIZED",
                "Credencial interna invalida"
            )

        if not request.app.state.ready:

            raise ProcessingError(
                503,
                "GPU_NOT_READY",
                "Servicio GPU no disponible"
            )

        if (
            request.app.state.in_flight
            >= MAX_IN_FLIGHT_REQUESTS
        ):

            raise ProcessingError(
                429,
                "SERVICE_BUSY",
                "Capacidad de procesamiento agotada"
            )

        request.app.state.in_flight += 1

        admitted = True

        data = await image.read(
            MAX_FILE_BYTES + 1
        )

        if len(data) > MAX_FILE_BYTES:

            raise ProcessingError(
                413,
                "FILE_TOO_LARGE",
                "La imagen supera los 20 MB"
            )

        result = await run_in_threadpool(
            process_image,
            request.app.state.engine,
            data,
            filter,
            request_id,
            user_id,
            opacity,
            logo_width
        )

        logger.info(
            "Image processing completed",
            extra={
                "event_data": {
                    **event,
                    **result["metrics"],
                    "output_bytes":
                        result["output_bytes"],
                    "sha256":
                        result["sha256"]
                }
            }
        )

        return result

    except ProcessingError as exc:

        logger.warning(
            "Image processing rejected",
            extra={
                "event_data": {
                    **event,
                    "status": "REJECTED",
                    "error_code": exc.code,
                    "http_status": exc.status_code
                }
            }
        )

        raise HTTPException(
            status_code=exc.status_code,
            detail={
                "code": exc.code,
                "message": exc.message,
                "request_id": str(request_id)
            }
        ) from exc

    except Exception as exc:

        logger.exception(
            "Image processing failed",
            extra={
                "event_data": {
                    **event,
                    "status": "FAILED",
                    "error_code":
                        "PROCESSING_ERROR"
                }
            }
        )

        raise HTTPException(
            status_code=500,
            detail={
                "code": "PROCESSING_ERROR",
                "message":
                    "Error interno de procesamiento",
                "request_id": str(request_id)
            }
        ) from exc

    finally:

        if admitted:

            request.app.state.in_flight -= 1

        await image.close()

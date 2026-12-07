
from contextlib import asynccontextmanager

from fastapi import FastAPI

from fastapi import Request
from fastapi.responses import JSONResponse

from app.routes.processing import router as processing_router

from app.core.request_limits import (
    RequestSizeMiddleware,
    RequestTooLarge
)

from app.core.config import (
    APP_NAME,
    APP_VERSION,
    API_PREFIX
)

from app.core.cuda_engine import CudaEngine

from app.core.logging_config import logger


@asynccontextmanager
async def lifespan(app: FastAPI):

    logger.info(
        "Starting UPSGlam GPU Service"
    )

    engine = CudaEngine()

    try:

        gpu_info = engine.device_info()

        app.state.engine = engine
        app.state.gpu_info = gpu_info
        app.state.ready = True
        app.state.in_flight = 0

        logger.info(
            "CUDA engine initialized",
            extra={
                "event_data": gpu_info
            }
        )

        yield

    finally:

        app.state.ready = False

        logger.info(
            "Closing CUDA engine"
        )

        engine.close()

        logger.info(
            "UPSGlam GPU Service stopped"
        )


app = FastAPI(
    title=APP_NAME,

    version=APP_VERSION,

    description=(
        "Servicio REST de procesamiento paralelo "
        "de imagenes mediante CUDA y PyCUDA."
    ),

    lifespan=lifespan,

    docs_url="/docs",

    redoc_url="/redoc"
)


@app.get("/")
async def root():

    return {
        "application": "UPSGlam",
        "service": "gpu-service",
        "version": APP_VERSION,
        "documentation": "/docs"
    }


@app.get("/health")
async def health():

    return {
        "status": "UP",
        "service": "gpu-service",
        "version": APP_VERSION,
        "gpu_ready": app.state.ready
    }


@app.get(f"{API_PREFIX}/gpu/info")
async def gpu_info():

    return app.state.gpu_info


@app.get(f"{API_PREFIX}/filters")
async def filters():

    return {
        "total": 6,
        "filters": [
            {
                "id": "mean",
                "name": "Media",
                "description": "Suavizado uniforme"
            },
            {
                "id": "sharpen",
                "name": "Nitidez",
                "description": "Realce de detalles"
            },
            {
                "id": "laplacian",
                "name": "Laplaciano",
                "description": "Deteccion de bordes"
            },
            {
                "id": "gaussian",
                "name": "Gaussiano",
                "description": "Suavizado ponderado"
            },
            {
                "id": "sepia",
                "name": "Sepia",
                "description": "Transformacion de color"
            },
            {
                "id": "ups",
                "name": "Institucional UPS",
                "description": "Composicion alfa institucional"
            }
        ]
    }

app.include_router(processing_router)

app.add_middleware(RequestSizeMiddleware)


@app.exception_handler(RequestTooLarge)
async def request_too_large_handler(
    request: Request,
    exc: RequestTooLarge
):

    return JSONResponse(
        status_code=413,
        content={
            "detail": {
                "code": "REQUEST_TOO_LARGE",
                "message": "Solicitud demasiado grande"
            }
        }
    )
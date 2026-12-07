
import base64
import hashlib
import math

from time import perf_counter

from app.core.cuda_engine import FILTERS

from app.core.config import (
    LOGO_PATH,
    DEFAULT_OPACITY,
    DEFAULT_LOGO_WIDTH
)

from app.core.exceptions import ProcessingError

from app.services.image_service import (
    decode_image,
    prepare_logo,
    encode_png
)


def process_image(
    engine,
    data,
    filter_name,
    request_id,
    user_id,
    opacity=None,
    logo_width=None
):

    if filter_name not in FILTERS:

        raise ProcessingError(
            422,
            "INVALID_FILTER",
            "Filtro no permitido"
        )

    if filter_name != "ups":

        if (
            opacity is not None
            or logo_width is not None
        ):

            raise ProcessingError(
                400,
                "INVALID_PARAMETERS",
                "Parametros exclusivos del filtro UPS"
            )

    start = perf_counter()

    image = decode_image(data)

    height, width, _ = image.shape

    if filter_name == "ups":

        opacity = (
            DEFAULT_OPACITY
            if opacity is None
            else opacity
        )

        logo_width = (
            DEFAULT_LOGO_WIDTH
            if logo_width is None
            else logo_width
        )

        if (
            not math.isfinite(opacity)
            or not 0 <= opacity <= 1
        ):

            raise ProcessingError(
                422,
                "INVALID_OPACITY",
                "La opacidad debe estar entre 0 y 1"
            )

        if (
            not math.isfinite(logo_width)
            or not 0.05 <= logo_width <= 0.50
        ):

            raise ProcessingError(
                422,
                "INVALID_LOGO_WIDTH",
                "El ancho relativo debe estar entre 0.05 y 0.50"
            )

        logo = prepare_logo(
            LOGO_PATH,
            width,
            height,
            relative_width=logo_width
        )

        logo_height, actual_logo_width, _ = (
            logo.shape
        )

        margin = max(
            1,
            int(min(width, height) * 0.02)
        )

        offset_x = max(
            0,
            width - actual_logo_width - margin
        )

        offset_y = max(
            0,
            height - logo_height - margin
        )

        result, metrics = engine.process(
            image,
            filter_name,
            logo=logo,
            offset_x=offset_x,
            offset_y=offset_y,
            opacity=opacity
        )

    else:

        result, metrics = engine.process(
            image,
            filter_name
        )

    output = encode_png(
        result,
        filter_name
    )

    encoded = base64.b64encode(
        output
    ).decode("ascii")

    metrics["processing_ms"] = (
        perf_counter() - start
    ) * 1000

    return {
        "request_id": str(request_id),

        "user_id": str(user_id),

        "status": "SUCCESS",

        "filter": filter_name,

        "content_type": "image/png",

        "image_base64": encoded,

        "output_bytes": len(output),

        "sha256": hashlib.sha256(
            output
        ).hexdigest(),

        "metrics": metrics
    }


from pathlib import Path

import numpy as np
from PIL import Image, ImageOps

from app.core.cuda_engine import (
    MAX_WIDTH,
    MAX_HEIGHT
)


ALLOWED_FORMATS = {"JPEG", "PNG"}

MAX_FILE_BYTES = 20 * 1024 * 1024


def load_image(path, mode="RGB"):
    """Carga y valida una imagen."""

    path = Path(path)

    if not path.is_file():
        raise FileNotFoundError(
            f"Imagen no encontrada: {path}"
        )

    if path.stat().st_size > MAX_FILE_BYTES:
        raise ValueError(
            "La imagen supera los 20 MB"
        )

    if mode not in ("RGB", "RGBA"):
        raise ValueError(
            "Modo de imagen no permitido"
        )

    with Image.open(path) as image:

        if image.format not in ALLOWED_FORMATS:
            raise ValueError(
                "Solo se permiten JPEG y PNG"
            )

        width, height = image.size

        if not (
            1 <= width <= MAX_WIDTH
            and 1 <= height <= MAX_HEIGHT
        ):
            raise ValueError(
                "Dimensiones de imagen no permitidas"
            )

        image = ImageOps.exif_transpose(image)

        image = image.convert(mode)

        return np.array(
            image,
            dtype=np.float32
        )


def prepare_logo(
    logo_path,
    image_width,
    image_height,
    relative_width=0.25
):
    """Prepara el recurso RGBA institucional."""

    if not 0 < relative_width <= 1:
        raise ValueError(
            "Ancho relativo no permitido"
        )

    logo = load_image(
        logo_path,
        mode="RGBA"
    )

    logo_image = Image.fromarray(
        logo.astype(np.uint8)
    )

    max_width = max(
        1,
        int(image_width * relative_width)
    )

    max_height = max(
        1,
        int(image_height * 0.30)
    )

    logo_image.thumbnail(
        (max_width, max_height),
        Image.Resampling.LANCZOS
    )

    return np.array(
        logo_image,
        dtype=np.float32
    )


def prepare_output(image, filter_name):
    """Convierte el resultado numerico a RGB."""

    if not np.all(np.isfinite(image)):
        raise ValueError(
            "Resultado con valores no finitos"
        )

    if filter_name == "laplacian":

        # Representacion visual de bordes.
        image = np.abs(image)

    image = np.clip(
        image,
        0,
        255
    )

    image = np.rint(image).astype(
        np.uint8
    )

    return image


def save_image(image, path, filter_name):
    """Exporta el resultado como PNG."""

    path = Path(path)

    path.parent.mkdir(
        parents=True,
        exist_ok=True
    )

    output = prepare_output(
        image,
        filter_name
    )

    Image.fromarray(output).save(
        path,
        format="PNG"
    )

    return path


from io import BytesIO

from PIL import UnidentifiedImageError

from app.core.exceptions import ProcessingError


def decode_image(data: bytes):

    if not data:

        raise ProcessingError(
            400,
            "EMPTY_IMAGE",
            "El archivo esta vacio"
        )

    if len(data) > MAX_FILE_BYTES:

        raise ProcessingError(
            413,
            "FILE_TOO_LARGE",
            "La imagen supera los 20 MB"
        )

    try:

        with Image.open(BytesIO(data)) as image:

            if image.format not in ALLOWED_FORMATS:

                raise ProcessingError(
                    415,
                    "UNSUPPORTED_FORMAT",
                    "Solo se permiten JPEG y PNG"
                )

            width, height = image.size

            if not (
                1 <= width <= MAX_WIDTH
                and 1 <= height <= MAX_HEIGHT
            ):

                raise ProcessingError(
                    422,
                    "INVALID_DIMENSIONS",
                    "Dimensiones de imagen no permitidas"
                )

            if getattr(image, "n_frames", 1) != 1:

                raise ProcessingError(
                    415,
                    "ANIMATED_IMAGE",
                    "No se permiten imagenes animadas"
                )

            image = ImageOps.exif_transpose(image)

            image = image.convert("RGB")

            image.load()

            return np.array(
                image,
                dtype=np.float32
            )

    except ProcessingError:

        raise

    except Image.DecompressionBombError as exc:

        raise ProcessingError(
            422,
            "INVALID_DIMENSIONS",
            "Dimensiones de imagen excesivas"
        ) from exc

    except (
        UnidentifiedImageError,
        OSError,
        SyntaxError,
        ValueError
    ) as exc:

        raise ProcessingError(
            400,
            "INVALID_IMAGE",
            "Imagen invalida o danada"
        ) from exc


def encode_png(image, filter_name):

    output = prepare_output(
        image,
        filter_name
    )

    buffer = BytesIO()

    Image.fromarray(output).save(
        buffer,
        format="PNG"
    )

    return buffer.getvalue()

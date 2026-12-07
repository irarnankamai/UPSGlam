
from pathlib import Path
from time import perf_counter
import hashlib
import json
import csv
import sys

import numpy as np
from PIL import Image


ROOT = Path(__file__).resolve().parents[1]

sys.path.insert(0, str(ROOT))

from app.core.cuda_engine import (
    CudaEngine,
    FILTERS
)

from app.services.image_service import (
    load_image,
    prepare_logo,
    prepare_output,
    save_image
)


INPUT = ROOT / "assets" / "input" / "original.jpg"

LOGO = (
    ROOT
    / "assets"
    / "institutional"
    / "logo_ups.png"
)

OUTPUT = ROOT / "assets" / "output"


def sha256_file(path):

    return hashlib.sha256(
        path.read_bytes()
    ).hexdigest()


def main():

    print("=" * 60)
    print("UPSGlam - Procesamiento de imagenes reales")
    print("=" * 60)

    OUTPUT.mkdir(
        parents=True,
        exist_ok=True
    )

    image = load_image(INPUT)

    height, width, _ = image.shape

    logo = prepare_logo(
        LOGO,
        width,
        height
    )

    logo_height, logo_width, _ = logo.shape

    margin = max(
        1,
        int(min(width, height) * 0.02)
    )

    offset_x = max(
        0,
        width - logo_width - margin
    )

    offset_y = max(
        0,
        height - logo_height - margin
    )

    opacity = 0.85

    print("Imagen:", INPUT.name)
    print("Ancho:", width)
    print("Alto:", height)
    print("Logo:", LOGO.name)
    print("Dimensiones logo:",
          logo_width, "x", logo_height)

    print("SHA256 original:", sha256_file(INPUT))
    print("SHA256 logo:", sha256_file(LOGO))

    save_image(
        image,
        OUTPUT / "00_original.png",
        "original"
    )

    records = []

    with CudaEngine() as engine:

        print("\nInformacion GPU:")

        print(json.dumps(
            engine.device_info(),
            indent=2
        ))

        # Calentamiento separado.
        engine.process(
            image[:16, :16],
            "mean"
        )

        print("\nCalentamiento CUDA completado")

        for index, name in enumerate(
            FILTERS,
            start=1
        ):

            start = perf_counter()

            if name == "ups":

                result, metrics = engine.process(
                    image,
                    name,
                    logo=logo,
                    offset_x=offset_x,
                    offset_y=offset_y,
                    opacity=opacity
                )

            else:

                result, metrics = engine.process(
                    image,
                    name
                )

            processing_ms = (
                perf_counter() - start
            ) * 1000

            output_path = (
                OUTPUT
                / f"{index:02d}_{name}.png"
            )

            save_image(
                result,
                output_path,
                name
            )

            expected_pixels = prepare_output(
                result,
                name
            )

            with Image.open(output_path) as saved:

                saved_pixels = np.array(
                    saved.convert("RGB")
                )

                valid = (
                    saved.size == (width, height)
                    and saved.format == "PNG"
                    and np.array_equal(
                        saved_pixels,
                        expected_pixels
                    )
                )

            metrics.update({
                "processing_ms": processing_ms,
                "output_file": output_path.name,
                "output_bytes":
                    output_path.stat().st_size,
                "sha256":
                    sha256_file(output_path),
                "output_min":
                    float(np.min(result)),
                "output_max":
                    float(np.max(result)),
                "file_validation":
                    "PASS" if valid else "FAIL"
            })

            if name == "ups":

                yy, xx = np.indices(
                    (height, width)
                )

                inside = (
                    (xx >= offset_x)
                    & (xx < offset_x + logo_width)
                    & (yy >= offset_y)
                    & (yy < offset_y + logo_height)
                )

                outside_preserved = bool(
                    np.array_equal(
                        result[~inside],
                        image[~inside]
                    )
                )

                alpha = (
                    logo[:, :, 3:4].astype(
                        np.float64
                    ) / 255.0
                ) * opacity

                region = image[
                    offset_y:offset_y + logo_height,
                    offset_x:offset_x + logo_width
                ]

                expected_region = (
                    (1.0 - alpha) * region
                    + alpha * logo[:, :, :3]
                )

                actual_region = result[
                    offset_y:offset_y + logo_height,
                    offset_x:offset_x + logo_width
                ]

                max_error = float(
                    np.max(
                        np.abs(
                            actual_region
                            - expected_region
                        )
                    )
                )

                valid = (
                    valid
                    and outside_preserved
                    and max_error <= 1e-4
                )

                metrics.update({
                    "outside_region_preserved":
                        outside_preserved,
                    "overlay_max_error":
                        max_error,
                    "overlay_validation":
                        "PASS" if valid else "FAIL"
                })

            records.append(metrics)

            print("\nFiltro:", name)

            print(json.dumps(
                metrics,
                indent=2
            ))

            if not valid:

                raise RuntimeError(
                    f"Validacion fallida: {name}"
                )

    json_path = OUTPUT / "metrics.json"

    json_path.write_text(
        json.dumps(
            records,
            indent=2
        ),
        encoding="utf-8"
    )

    csv_path = OUTPUT / "metrics.csv"

    fields = [
        "filter",
        "width",
        "height",
        "block",
        "grid",
        "total_threads",
        "kernel_ms",
        "processing_ms",
        "status",
        "output_file",
        "output_bytes",
        "output_min",
        "output_max",
        "file_validation",
        "outside_region_preserved",
        "overlay_max_error",
        "overlay_validation",
        "sha256"
    ]

    with csv_path.open(
        "w",
        newline="",
        encoding="utf-8"
    ) as file:

        writer = csv.DictWriter(
            file,
            fieldnames=fields,
            extrasaction="ignore"
        )

        writer.writeheader()
        writer.writerows(records)

    print("\n" + "=" * 60)
    print("Filtros procesados:", len(records))
    print("Validacion: True")
    print("Imagenes generadas: 7")
    print("Metricas JSON:", json_path.name)
    print("Metricas CSV:", csv_path.name)
    print("=" * 60)


if __name__ == "__main__":
    main()

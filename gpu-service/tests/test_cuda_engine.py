
from pathlib import Path
from concurrent.futures import ThreadPoolExecutor
import sys
import json

import numpy as np


ROOT = Path(__file__).resolve().parents[1]

sys.path.insert(0, str(ROOT))

from app.core.cuda_engine import (
    CudaEngine,
    FILTERS
)


TOLERANCE = 1e-4


def main():

    print("=" * 60)
    print("UPSGlam - Validacion del motor CUDA")
    print("=" * 60)

    image = np.full(
        (33, 35, 3),
        100,
        dtype=np.float32
    )

    logo = np.array([[
        [255, 200, 0, 255]
    ]], dtype=np.float32)

    expected_ups = image.copy()

    expected_ups[7, 5] = [
        177.5,
        150,
        50
    ]

    expected_sepia = np.empty_like(image)

    expected_sepia[:, :, :] = [
        135.1,
        120.3,
        93.7
    ]

    expected = {
        "mean": image,
        "sharpen": image,
        "laplacian": np.zeros_like(image),
        "gaussian": image,
        "sepia": expected_sepia,
        "ups": expected_ups
    }

    passed = 0
    total = 0

    with CudaEngine() as engine:

        print("\nInformacion GPU:")

        print(json.dumps(
            engine.device_info(),
            indent=2
        ))

        print("\nVALIDACION DE LOS SEIS FILTROS")

        for name in FILTERS:

            if name == "ups":

                output, metrics = engine.process(
                    image,
                    name,
                    logo=logo,
                    offset_x=5,
                    offset_y=7,
                    opacity=0.5
                )

            else:

                output, metrics = engine.process(
                    image,
                    name
                )

            error = float(
                np.max(
                    np.abs(output - expected[name])
                )
            )

            valid = bool(
                np.allclose(
                    output,
                    expected[name],
                    atol=TOLERANCE,
                    rtol=0
                )
                and output.shape == image.shape
                and metrics["total_threads"] == 2304
                and metrics["kernel_ms"] >= 0
                and metrics["status"] == "SUCCESS"
            )

            metrics.update({
                "max_error": error,
                "validation":
                    "PASS" if valid else "FAIL"
            })

            print(json.dumps(
                metrics,
                indent=2
            ))

            total += 1
            passed += int(valid)

        print("\nVALIDACION DE ENTRADAS INVALIDAS")

        invalid_cases = [
            (
                "filtro_inexistente",
                lambda: engine.process(
                    image, "invalid"
                )
            ),
            (
                "imagen_vacia",
                lambda: engine.process(
                    np.empty((0, 0, 3)),
                    "mean"
                )
            ),
            (
                "canales_incorrectos",
                lambda: engine.process(
                    np.zeros((3, 3, 4)),
                    "mean"
                )
            ),
            (
                "intensidad_invalida",
                lambda: engine.process(
                    np.full((3, 3, 3), 300),
                    "mean"
                )
            ),
            (
                "valor_nan",
                lambda: engine.process(
                    np.full((3, 3, 3), np.nan),
                    "mean"
                )
            ),
            (
                "ups_sin_logo",
                lambda: engine.process(
                    image, "ups"
                )
            ),
            (
                "opacidad_invalida",
                lambda: engine.process(
                    image,
                    "ups",
                    logo=logo,
                    opacity=1.5
                )
            ),
            (
                "coordenada_decimal",
                lambda: engine.process(
                    image,
                    "ups",
                    logo=logo,
                    offset_x=1.5
                )
            ),
            (
                "dimension_excesiva",
                lambda: engine.process(
                    np.zeros(
                        (1, 4097, 3),
                        dtype=np.float32
                    ),
                    "mean"
                )
            ),
            (
                "parametro_no_permitido",
                lambda: engine.process(
                    image,
                    "mean",
                    opacity=0.5
                )
            )
        ]

        for name, operation in invalid_cases:

            total += 1

            try:

                operation()

            except ValueError as exc:

                passed += 1

                print(json.dumps({
                    "test": name,
                    "status": "PASS",
                    "rejected": True,
                    "message": str(exc)
                }))

            else:

                print(json.dumps({
                    "test": name,
                    "status": "FAIL",
                    "rejected": False
                }))

        print("\nVALIDACION DE CONCURRENCIA")

        def worker(value):

            data = np.full(
                (33, 35, 3),
                value,
                dtype=np.float32
            )

            output, metrics = engine.process(
                data,
                "mean"
            )

            return bool(
                np.allclose(
                    output,
                    data,
                    atol=TOLERANCE,
                    rtol=0
                )
                and metrics["status"] == "SUCCESS"
            )

        with ThreadPoolExecutor(
            max_workers=4
        ) as executor:

            results = list(
                executor.map(
                    worker,
                    [10, 50, 100, 200]
                )
            )

        for index, valid in enumerate(results):

            total += 1
            passed += int(valid)

            print(json.dumps({
                "test": f"concurrent_{index + 1}",
                "status":
                    "PASS" if valid else "FAIL"
            }))

        print("\nVALIDACION DE RECUPERACION")

        output, metrics = engine.process(
            image,
            "mean"
        )

        recovered = bool(
            np.allclose(
                output,
                image,
                atol=TOLERANCE,
                rtol=0
            )
        )

        total += 1
        passed += int(recovered)

        print(json.dumps({
            "test": "recovery_after_rejections",
            "status":
                "PASS" if recovered else "FAIL"
        }))

    print("\nVALIDACION DEL CIERRE")

    total += 1

    try:

        engine.process(image, "mean")

    except RuntimeError:

        passed += 1

        print("Motor cerrado correctamente: PASS")

    else:

        print("Motor cerrado correctamente: FAIL")

    print("\n" + "=" * 60)

    print(f"Pruebas aprobadas: {passed}/{total}")

    print("Validacion:", passed == total)

    print("=" * 60)

    if passed != total:
        raise SystemExit(1)


if __name__ == "__main__":
    main()


from pathlib import Path
import json

import numpy as np
import pycuda.driver as cuda
import pycuda.autoinit
from pycuda.compiler import SourceModule

from test_mean import mean_gpu
from test_sharpen_laplacian import convolution_cpu


ROOT = Path(__file__).resolve().parents[1]
TOLERANCE = 1e-4

GAUSSIAN_MASK = np.array([
    [1, 2, 1],
    [2, 4, 2],
    [1, 2, 1]
], dtype=np.float32) / 16.0

SEPIA_MATRIX = np.array([
    [0.393, 0.769, 0.189],
    [0.349, 0.686, 0.168],
    [0.272, 0.534, 0.131]
], dtype=np.float64)


def gaussian_cpu(image):

    return convolution_cpu(
        image,
        GAUSSIAN_MASK
    )


def sepia_cpu(image):

    result = (
        image.astype(np.float64)
        @ SEPIA_MATRIX.T
    )

    return result.astype(np.float32)


def load_kernel(filter_name):

    path = ROOT / "kernels" / f"{filter_name}.cu"

    source = path.read_text(encoding="utf-8")

    module = SourceModule(
        source,
        no_extern_c=True,
        options=["-O2"]
    )

    kernel = module.get_function(
        f"{filter_name}_filter"
    )

    return module, kernel


def main():

    print("=" * 60)
    print("UPSGlam - Validacion Gaussiano y Sepia")
    print("=" * 60)

    device = cuda.Context.get_device()

    print("GPU:", device.name())
    print("Compute Capability:", device.compute_capability())
    print("CUDA:", cuda.get_version())

    rng = np.random.default_rng(42)

    base = np.array([
        [10, 20, 30],
        [40, 50, 60],
        [70, 80, 90]
    ], dtype=np.float32)

    image = np.stack([
        base,
        base + 10,
        base + 20
    ], axis=-1)

    gaussian_expected = np.array([
        [20.0, 27.5, 35.0],
        [42.5, 50.0, 57.5],
        [65.0, 72.5, 80.0]
    ], dtype=np.float32)

    gaussian_expected_rgb = np.stack([
        gaussian_expected,
        gaussian_expected + 10,
        gaussian_expected + 20
    ], axis=-1)

    impulse = np.zeros(
        (3, 3, 3),
        dtype=np.float32
    )

    impulse[1, 1, :] = [255, 100, 50]

    constant = np.full(
        (17, 19, 3),
        100,
        dtype=np.float32
    )

    random_image = rng.integers(
        0, 256,
        size=(33, 35, 3)
    ).astype(np.float32)

    single_pixel = np.array(
        [[[10, 100, 200]]],
        dtype=np.float32
    )

    sepia_known = np.array([[
        [100, 150, 200]
    ]], dtype=np.float32)

    sepia_expected = np.array([[
        [192.45, 171.40, 133.50]
    ]], dtype=np.float32)

    white = np.full(
        (3, 3, 3),
        255,
        dtype=np.float32
    )

    white_expected = np.empty_like(white)
    white_expected[:, :, :] = [
        344.505,
        306.765,
        238.935
    ]

    black = np.zeros(
        (3, 3, 3),
        dtype=np.float32
    )

    primary_colors = np.array([[
        [255, 0, 0],
        [0, 255, 0],
        [0, 0, 255]
    ]], dtype=np.float32)

    primary_expected = np.array([[
        [100.215, 88.995, 69.360],
        [196.095, 174.930, 136.170],
        [48.195, 42.840, 33.405]
    ]], dtype=np.float32)

    gaussian_cases = [
        (
            "matriz_conocida_3x3",
            image,
            gaussian_expected_rgb
        ),
        (
            "imagen_constante",
            constant,
            constant
        ),
        (
            "imagen_aleatoria",
            random_image,
            None
        ),
        (
            "pixel_unico",
            single_pixel,
            single_pixel
        ),
        (
            "impulso_central",
            impulse,
            GAUSSIAN_MASK[:, :, None]
            * impulse[1, 1, :]
        )
    ]

    sepia_cases = [
        (
            "pixel_rgb_conocido",
            sepia_known,
            sepia_expected
        ),
        (
            "imagen_blanca",
            white,
            white_expected
        ),
        (
            "imagen_negra",
            black,
            black
        ),
        (
            "colores_primarios",
            primary_colors,
            primary_expected
        ),
        (
            "imagen_aleatoria",
            random_image,
            None
        )
    ]

    filters = {
        "gaussian": (
            gaussian_cpu,
            gaussian_cases
        ),
        "sepia": (
            sepia_cpu,
            sepia_cases
        )
    }

    total_tests = 0
    total_passed = 0

    for filter_name, config in filters.items():

        cpu_function, cases = config

        print("\n" + "=" * 60)
        print("FILTRO:", filter_name.upper())

        module, kernel = load_kernel(filter_name)

        passed = 0

        for name, data, expected in cases:

            cpu = cpu_function(data)

            gpu, metrics = mean_gpu(
                data,
                kernel
            )

            max_error = float(
                np.max(np.abs(cpu - gpu))
            )

            valid = bool(
                np.allclose(
                    cpu,
                    gpu,
                    atol=TOLERANCE,
                    rtol=0
                )
            )

            if expected is not None:

                valid = valid and bool(
                    np.allclose(
                        gpu,
                        expected,
                        atol=TOLERANCE,
                        rtol=0
                    )
                )

            metrics.update({
                "filter": filter_name,
                "test": name,
                "max_error": max_error,
                "tolerance": TOLERANCE,
                "output_min": float(np.min(gpu)),
                "output_max": float(np.max(gpu)),
                "status": "PASS" if valid else "FAIL"
            })

            print("\nPrueba:", name)

            if name in (
                "matriz_conocida_3x3",
                "pixel_rgb_conocido",
                "colores_primarios",
                "impulso_central"
            ):

                print("Entrada RGB:")
                print(data)

                print("Resultado CPU:")
                print(cpu)

                print("Resultado GPU:")
                print(gpu)

                if expected is not None:
                    print("Resultado esperado:")
                    print(expected)

            print(json.dumps(metrics, indent=2))

            total_tests += 1

            if valid:
                passed += 1
                total_passed += 1

        print(
            f"\n{filter_name.upper()}: "
            f"{passed}/{len(cases)} pruebas aprobadas"
        )

    print("\n" + "=" * 60)

    print(
        f"Pruebas aprobadas: "
        f"{total_passed}/{total_tests}"
    )

    print(
        "Validacion:",
        total_passed == total_tests
    )

    print("=" * 60)

    if total_passed != total_tests:
        raise SystemExit(1)


if __name__ == "__main__":
    main()

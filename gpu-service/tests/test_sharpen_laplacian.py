
from pathlib import Path
import json

import numpy as np
import pycuda.driver as cuda
import pycuda.autoinit
from pycuda.compiler import SourceModule

from test_mean import mean_gpu


ROOT = Path(__file__).resolve().parents[1]
TOLERANCE = 1e-4

MASKS = {
    "sharpen": np.array([
        [0, -1, 0],
        [-1, 5, -1],
        [0, -1, 0]
    ], dtype=np.float32),

    "laplacian": np.array([
        [0, -1, 0],
        [-1, 4, -1],
        [0, -1, 0]
    ], dtype=np.float32)
}


def convolution_cpu(image, mask):
    """Referencia CPU independiente del kernel CUDA."""

    height, width, _ = image.shape

    padded = np.pad(
        image,
        ((1, 1), (1, 1), (0, 0)),
        mode="edge"
    )

    output = np.zeros_like(
        image,
        dtype=np.float32
    )

    for dy in range(3):
        for dx in range(3):

            output += (
                padded[
                    dy:dy + height,
                    dx:dx + width,
                    :
                ] * mask[dy, dx]
            )

    return output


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
    print("UPSGlam - Validacion Nitidez y Laplaciano")
    print("=" * 60)

    device = cuda.Context.get_device()

    print("GPU:", device.name())
    print("Compute Capability:", device.compute_capability())
    print("CUDA:", cuda.get_version())

    base = np.array([
        [10, 20, 30],
        [40, 50, 60],
        [70, 80, 90]
    ], dtype=np.float32)

    image = np.stack(
        [base, base + 10, base + 20],
        axis=-1
    )

    expected_sharpen = np.array([
        [-30, -10, 10],
        [30, 50, 70],
        [90, 110, 130]
    ], dtype=np.float32)

    expected_laplacian = np.array([
        [-40, -30, -20],
        [-10, 0, 10],
        [20, 30, 40]
    ], dtype=np.float32)

    known_results = {
        "sharpen": np.stack([
            expected_sharpen,
            expected_sharpen + 10,
            expected_sharpen + 20
        ], axis=-1),

        "laplacian": np.stack([
            expected_laplacian,
            expected_laplacian,
            expected_laplacian
        ], axis=-1)
    }

    rng = np.random.default_rng(42)

    impulse = np.zeros(
        (3, 3, 3),
        dtype=np.float32
    )

    impulse[1, 1, :] = [255, 100, 50]

    cases = [
        (
            "matriz_conocida_3x3",
            image
        ),
        (
            "imagen_constante",
            np.full(
                (17, 19, 3),
                100,
                dtype=np.float32
            )
        ),
        (
            "imagen_aleatoria",
            rng.integers(
                0, 256,
                size=(33, 35, 3)
            ).astype(np.float32)
        ),
        (
            "pixel_unico",
            np.array(
                [[[10, 100, 200]]],
                dtype=np.float32
            )
        ),
        (
            "impulso_central",
            impulse
        )
    ]

    total_passed = 0
    total_tests = 0

    for filter_name, mask in MASKS.items():

        print("\n" + "=" * 60)
        print("FILTRO:", filter_name.upper())
        print("Mascara:")
        print(mask)

        module, kernel = load_kernel(filter_name)

        passed = 0

        for name, data in cases:

            cpu = convolution_cpu(data, mask)

            # Reutilizacion temporal del ejecutor GPU.
            gpu, metrics = mean_gpu(data, kernel)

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

            if name == "matriz_conocida_3x3":

                valid = valid and bool(
                    np.allclose(
                        gpu,
                        known_results[filter_name],
                        atol=TOLERANCE,
                        rtol=0
                    )
                )

            if name in (
                "imagen_constante",
                "pixel_unico"
            ):

                expected = (
                    data
                    if filter_name == "sharpen"
                    else np.zeros_like(data)
                )

                valid = valid and bool(
                    np.allclose(
                        gpu,
                        expected,
                        atol=TOLERANCE,
                        rtol=0
                    )
                )

            if name == "impulso_central":

                expected = (
                    mask[:, :, None]
                    * data[1, 1, :]
                )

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
                "impulso_central"
            ):

                print("Entrada canal R:")
                print(data[:, :, 0])

                print("Resultado CPU canal R:")
                print(cpu[:, :, 0])

                print("Resultado GPU canal R:")
                print(gpu[:, :, 0])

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

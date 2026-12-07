
from pathlib import Path
import json

import numpy as np
import pycuda.driver as cuda
import pycuda.autoinit
from pycuda.compiler import SourceModule


ROOT = Path(__file__).resolve().parents[1]
KERNEL_PATH = ROOT / "kernels" / "mean.cu"

TOLERANCE = 1e-4
BLOCK = (16, 16, 1)


def mean_cpu(image):
    """Referencia CPU para validacion numerica."""

    height, width, channels = image.shape
    output = np.zeros_like(image, dtype=np.float32)

    for y in range(height):
        for x in range(width):
            for c in range(channels):

                total = 0.0

                for dy in range(-1, 2):
                    for dx in range(-1, 2):

                        nx = max(0, min(x + dx, width - 1))
                        ny = max(0, min(y + dy, height - 1))

                        total += float(image[ny, nx, c])

                output[y, x, c] = total / 9.0

    return output


def mean_gpu(image, kernel):
    """Ejecuta el kernel CUDA y registra sus metricas."""

    image = np.ascontiguousarray(image, dtype=np.float32)

    height, width, _ = image.shape
    output = np.empty_like(image)

    grid = (
        (width + BLOCK[0] - 1) // BLOCK[0],
        (height + BLOCK[1] - 1) // BLOCK[1],
        1
    )

    input_gpu = cuda.mem_alloc(image.nbytes)
    output_gpu = cuda.mem_alloc(output.nbytes)

    try:
        cuda.memcpy_htod(input_gpu, image)

        start = cuda.Event()
        end = cuda.Event()

        start.record()

        kernel(
            input_gpu,
            output_gpu,
            np.int32(width),
            np.int32(height),
            block=BLOCK,
            grid=grid
        )

        end.record()
        end.synchronize()

        kernel_ms = start.time_till(end)

        cuda.memcpy_dtoh(output, output_gpu)

        metrics = {
            "filter": "mean",
            "width": width,
            "height": height,
            "block": list(BLOCK),
            "grid": list(grid),
            "total_threads": (
                grid[0] * grid[1] * grid[2]
                * BLOCK[0] * BLOCK[1] * BLOCK[2]
            ),
            "kernel_ms": float(kernel_ms)
        }

        return output, metrics

    finally:
        input_gpu.free()
        output_gpu.free()


def main():

    print("=" * 60)
    print("UPSGlam - Validacion del filtro Media")
    print("=" * 60)

    device = cuda.Context.get_device()

    print("GPU:", device.name())
    print("Compute Capability:", device.compute_capability())
    print("CUDA:", cuda.get_version())

    source = KERNEL_PATH.read_text(encoding="utf-8")

    module = SourceModule(
        source,
        no_extern_c=True,
        options=["-O2"]
    )

    kernel = module.get_function("mean_filter")

    base = np.array([
        [10, 20, 30],
        [40, 50, 60],
        [70, 80, 90]
    ], dtype=np.float32)

    image = np.stack(
        [base, base + 10, base + 20],
        axis=-1
    )

    expected = np.array([
        [23.333333, 30.0, 36.666667],
        [43.333333, 50.0, 56.666667],
        [63.333333, 70.0, 76.666667]
    ], dtype=np.float32)

    expected_rgb = np.stack(
        [expected, expected + 10, expected + 20],
        axis=-1
    )

    rng = np.random.default_rng(42)

    cases = [
        ("matriz_conocida_3x3", image, expected_rgb),
        (
            "imagen_constante",
            np.full((17, 19, 3), 100, dtype=np.float32),
            None
        ),
        (
            "imagen_aleatoria",
            rng.integers(
                0, 256, size=(33, 35, 3)
            ).astype(np.float32),
            None
        ),
        (
            "pixel_unico",
            np.array([[[10, 100, 200]]], dtype=np.float32),
            None
        )
    ]

    passed = 0

    for name, data, known_result in cases:

        cpu = mean_cpu(data)
        gpu, metrics = mean_gpu(data, kernel)

        max_error = float(np.max(np.abs(cpu - gpu)))

        valid = bool(
            np.allclose(
                cpu,
                gpu,
                atol=TOLERANCE,
                rtol=0
            )
        )

        if known_result is not None:
            valid = valid and bool(
                np.allclose(
                    gpu,
                    known_result,
                    atol=TOLERANCE,
                    rtol=0
                )
            )

        metrics.update({
            "test": name,
            "max_error": max_error,
            "tolerance": TOLERANCE,
            "status": "PASS" if valid else "FAIL"
        })

        print("\nPrueba:", name)

        if name == "matriz_conocida_3x3":
            print("Entrada canal R:")
            print(data[:, :, 0])

            print("Resultado CPU canal R:")
            print(cpu[:, :, 0])

            print("Resultado GPU canal R:")
            print(gpu[:, :, 0])

        print(json.dumps(metrics, indent=2))

        if valid:
            passed += 1

    print("\n" + "=" * 60)
    print(f"Pruebas aprobadas: {passed}/{len(cases)}")
    print("Validacion:", passed == len(cases))
    print("=" * 60)

    if passed != len(cases):
        raise SystemExit(1)


if __name__ == "__main__":
    main()

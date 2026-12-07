
from pathlib import Path
import json

import numpy as np
import pycuda.driver as cuda
import pycuda.autoinit
from pycuda.compiler import SourceModule


ROOT = Path(__file__).resolve().parents[1]

TOLERANCE = 1e-4
BLOCK = (16, 16, 1)


def ups_cpu(image, logo, offset_x, offset_y, opacity):
    """Referencia CPU independiente para validacion."""

    output = image.copy()

    height, width, _ = image.shape
    logo_height, logo_width, _ = logo.shape

    for y in range(height):
        for x in range(width):

            lx = x - offset_x
            ly = y - offset_y

            if (
                0 <= lx < logo_width
                and 0 <= ly < logo_height
            ):

                alpha = (
                    float(logo[ly, lx, 3])
                    / 255.0
                ) * opacity

                original = image[y, x].astype(
                    np.float64
                )

                overlay = logo[ly, lx, :3].astype(
                    np.float64
                )

                output[y, x] = (
                    (1.0 - alpha) * original
                    + alpha * overlay
                )

    return output


def ups_gpu(
    image,
    logo,
    offset_x,
    offset_y,
    opacity,
    kernel
):
    """Ejecuta la composicion institucional en GPU."""

    image = np.ascontiguousarray(
        image,
        dtype=np.float32
    )

    logo = np.ascontiguousarray(
        logo,
        dtype=np.float32
    )

    height, width, _ = image.shape

    logo_height, logo_width, _ = logo.shape

    output = np.empty_like(image)

    grid = (
        (width + BLOCK[0] - 1) // BLOCK[0],
        (height + BLOCK[1] - 1) // BLOCK[1],
        1
    )

    allocations = []

    try:

        input_gpu = cuda.mem_alloc(image.nbytes)
        allocations.append(input_gpu)

        output_gpu = cuda.mem_alloc(output.nbytes)
        allocations.append(output_gpu)

        logo_gpu = cuda.mem_alloc(logo.nbytes)
        allocations.append(logo_gpu)

        cuda.memcpy_htod(input_gpu, image)
        cuda.memcpy_htod(logo_gpu, logo)

        start = cuda.Event()
        end = cuda.Event()

        start.record()

        kernel(
            input_gpu,
            output_gpu,
            logo_gpu,
            np.int32(width),
            np.int32(height),
            np.int32(logo_width),
            np.int32(logo_height),
            np.int32(offset_x),
            np.int32(offset_y),
            np.float32(opacity),
            block=BLOCK,
            grid=grid
        )

        end.record()
        end.synchronize()

        kernel_ms = start.time_till(end)

        cuda.memcpy_dtoh(output, output_gpu)

        metrics = {
            "filter": "ups",
            "width": width,
            "height": height,
            "logo_width": logo_width,
            "logo_height": logo_height,
            "offset_x": offset_x,
            "offset_y": offset_y,
            "opacity": opacity,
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

        for allocation in reversed(allocations):
            allocation.free()


def main():

    print("=" * 60)
    print("UPSGlam - Validacion Institucional UPS")
    print("=" * 60)

    device = cuda.Context.get_device()

    print("GPU:", device.name())
    print("Compute Capability:", device.compute_capability())
    print("CUDA:", cuda.get_version())

    source = (
        ROOT / "kernels" / "ups.cu"
    ).read_text(encoding="utf-8")

    module = SourceModule(
        source,
        no_extern_c=True,
        options=["-O2"]
    )

    kernel = module.get_function("ups_filter")

    image = np.empty(
        (3, 3, 3),
        dtype=np.float32
    )

    image[:, :, :] = [100, 150, 200]

    logo = np.array([[
        [255, 200, 0, 255]
    ]], dtype=np.float32)

    transparent_logo = logo.copy()
    transparent_logo[:, :, 3] = 0

    expected_opaque = image.copy()
    expected_opaque[1, 1] = [255, 200, 0]

    expected_half = image.copy()
    expected_half[1, 1] = [177.5, 175, 100]

    partial_logo = np.array([[
        [255, 200, 0, 128]
    ]], dtype=np.float32)

    expected_partial = image.copy()

    expected_partial[1, 1] = [
        177.8039215686,
        175.0980392157,
        99.6078431373
    ]

    logo_2x2 = np.empty(
        (2, 2, 4),
        dtype=np.float32
    )

    logo_2x2[:, :, :] = [255, 200, 0, 255]

    expected_border = image.copy()
    expected_border[2, 2] = [255, 200, 0]

    expected_negative = image.copy()
    expected_negative[0, 0] = [255, 200, 0]

    rng = np.random.default_rng(42)

    random_image = rng.integers(
        0, 256,
        size=(33, 35, 3)
    ).astype(np.float32)

    random_logo = rng.integers(
        0, 256,
        size=(7, 9, 4)
    ).astype(np.float32)

    cases = [
        (
            "logo_opaco",
            image, logo,
            1, 1, 1.0,
            expected_opaque
        ),
        (
            "opacidad_50",
            image, logo,
            1, 1, 0.5,
            expected_half
        ),
        (
            "opacidad_cero",
            image, logo,
            1, 1, 0.0,
            image
        ),
        (
            "logo_transparente",
            image, transparent_logo,
            1, 1, 1.0,
            image
        ),
        (
            "alfa_parcial",
            image, partial_logo,
            1, 1, 1.0,
            expected_partial
        ),
        (
            "logo_en_borde",
            image, logo_2x2,
            2, 2, 1.0,
            expected_border
        ),
        (
            "coordenadas_negativas",
            image, logo_2x2,
            -1, -1, 1.0,
            expected_negative
        ),
        (
            "logo_fuera_de_imagen",
            image, logo,
            10, 10, 1.0,
            image
        ),
        (
            "imagen_aleatoria",
            random_image, random_logo,
            5, 7, 0.65,
            None
        )
    ]

    passed = 0

    for case in cases:

        (
            name,
            data,
            overlay,
            offset_x,
            offset_y,
            opacity,
            expected
        ) = case

        cpu = ups_cpu(
            data,
            overlay,
            offset_x,
            offset_y,
            opacity
        )

        gpu, metrics = ups_gpu(
            data,
            overlay,
            offset_x,
            offset_y,
            opacity,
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

        # Verificar que la region exterior
        # al logotipo no se modifica.

        height, width, _ = data.shape

        logo_height, logo_width, _ = overlay.shape

        yy, xx = np.indices((height, width))

        inside = (
            (xx >= offset_x)
            & (xx < offset_x + logo_width)
            & (yy >= offset_y)
            & (yy < offset_y + logo_height)
        )

        outside_preserved = bool(
            np.array_equal(
                gpu[~inside],
                data[~inside]
            )
        )

        valid = valid and outside_preserved

        metrics.update({
            "test": name,
            "max_error": max_error,
            "tolerance": TOLERANCE,
            "outside_region_preserved":
                outside_preserved,
            "output_min": float(np.min(gpu)),
            "output_max": float(np.max(gpu)),
            "status": "PASS" if valid else "FAIL"
        })

        print("\nPrueba:", name)

        if name in (
            "logo_opaco",
            "opacidad_50",
            "alfa_parcial"
        ):

            print("Pixel original:")
            print(data[1, 1])

            print("Pixel logo RGBA:")
            print(overlay[0, 0])

            print("Resultado CPU:")
            print(cpu[1, 1])

            print("Resultado GPU:")
            print(gpu[1, 1])

            print("Resultado esperado:")
            print(expected[1, 1])

        print(json.dumps(metrics, indent=2))

        if valid:
            passed += 1

    print("\n" + "=" * 60)

    print(
        f"Pruebas aprobadas: "
        f"{passed}/{len(cases)}"
    )

    print(
        "Validacion:",
        passed == len(cases)
    )

    print("=" * 60)

    if passed != len(cases):
        raise SystemExit(1)


if __name__ == "__main__":
    main()

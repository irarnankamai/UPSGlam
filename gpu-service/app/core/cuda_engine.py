
from pathlib import Path
from threading import Lock
import math

import numpy as np
import pycuda.driver as cuda
from pycuda.compiler import SourceModule


ROOT = Path(__file__).resolve().parents[2]
KERNEL_DIR = ROOT / "kernels"

BLOCK = (16, 16, 1)

MAX_WIDTH = 4096
MAX_HEIGHT = 4096

FILTERS = (
    "mean",
    "sharpen",
    "laplacian",
    "gaussian",
    "sepia",
    "ups"
)


class CudaEngine:

    def __init__(self, device_id=0):

        self._lock = Lock()
        self._closed = False
        self._modules = {}
        self._kernels = {}

        cuda.init()

        if cuda.Device.count() == 0:
            raise RuntimeError(
                "No se encontro una GPU CUDA"
            )

        self.device = cuda.Device(device_id)

        self.context = (
            self.device.retain_primary_context()
        )

        try:

            self.context.push()

            try:
                self._compile_kernels()

            finally:
                cuda.Context.pop()

        except Exception:

            self._kernels.clear()
            self._modules.clear()
            self.context.detach()
            self._closed = True
            raise

    def _compile_kernels(self):

        for name in FILTERS:

            path = KERNEL_DIR / f"{name}.cu"

            if not path.is_file():
                raise FileNotFoundError(
                    f"Kernel no encontrado: {path}"
                )

            source = path.read_text(
                encoding="utf-8"
            )

            module = SourceModule(
                source,
                no_extern_c=True,
                options=["-O2"]
            )

            kernel = module.get_function(
                f"{name}_filter"
            )

            self._modules[name] = module
            self._kernels[name] = kernel

    def device_info(self):

        return {
            "gpu": self.device.name(),
            "compute_capability": list(
                self.device.compute_capability()
            ),
            "cuda_version": list(
                cuda.get_version()
            ),
            "memory_bytes": int(
                self.device.total_memory()
            ),
            "filters": list(FILTERS)
        }

    @staticmethod
    def _validate_image(image, channels):

        if not isinstance(image, np.ndarray):
            raise ValueError(
                "La imagen debe ser un arreglo NumPy"
            )

        if (
            image.ndim != 3
            or image.shape[2] != channels
        ):
            raise ValueError(
                f"Se requieren {channels} canales"
            )

        height, width, _ = image.shape

        if not (
            1 <= width <= MAX_WIDTH
            and 1 <= height <= MAX_HEIGHT
        ):
            raise ValueError(
                "Dimensiones de imagen no permitidas"
            )

        if image.dtype.kind not in "uif":
            raise ValueError(
                "Tipo numerico no permitido"
            )

        if not np.all(np.isfinite(image)):
            raise ValueError(
                "La imagen contiene valores no finitos"
            )

        if np.min(image) < 0 or np.max(image) > 255:
            raise ValueError(
                "Intensidades fuera del rango 0-255"
            )

        return np.ascontiguousarray(
            image,
            dtype=np.float32
        )

    def process(
        self,
        image,
        filter_name,
        *,
        logo=None,
        offset_x=0,
        offset_y=0,
        opacity=1.0
    ):

        if filter_name not in FILTERS:
            raise ValueError(
                f"Filtro no permitido: {filter_name}"
            )

        image = self._validate_image(image, 3)

        if filter_name == "ups":

            if logo is None:
                raise ValueError(
                    "El filtro UPS requiere un logo RGBA"
                )

            logo = self._validate_image(logo, 4)

            if (
                not isinstance(
                    offset_x, (int, np.integer)
                )
                or isinstance(offset_x, bool)
                or not isinstance(
                    offset_y, (int, np.integer)
                )
                or isinstance(offset_y, bool)
            ):
                raise ValueError(
                    "Las coordenadas deben ser enteras"
                )

            if (
                abs(offset_x) > MAX_WIDTH
                or abs(offset_y) > MAX_HEIGHT
            ):
                raise ValueError(
                    "Coordenadas fuera del limite"
                )

            if (
                not isinstance(
                    opacity,
                    (int, float, np.integer, np.floating)
                )
                or isinstance(opacity, bool)
                or not math.isfinite(opacity)
                or not 0 <= opacity <= 1
            ):
                raise ValueError(
                    "La opacidad debe estar entre 0 y 1"
                )

        elif (
            logo is not None
            or offset_x != 0
            or offset_y != 0
            or opacity != 1.0
        ):
            raise ValueError(
                "Parametros exclusivos del filtro UPS"
            )

        with self._lock:

            if self._closed:
                raise RuntimeError(
                    "El motor CUDA esta cerrado"
                )

            self.context.push()

            try:

                return self._execute(
                    image,
                    filter_name,
                    logo,
                    offset_x,
                    offset_y,
                    opacity
                )

            finally:
                cuda.Context.pop()

    def _execute(
        self,
        image,
        filter_name,
        logo,
        offset_x,
        offset_y,
        opacity
    ):

        height, width, _ = image.shape

        output = np.empty_like(image)

        grid = (
            (width + BLOCK[0] - 1) // BLOCK[0],
            (height + BLOCK[1] - 1) // BLOCK[1],
            1
        )

        allocations = []

        try:

            input_gpu = cuda.mem_alloc(
                image.nbytes
            )
            allocations.append(input_gpu)

            output_gpu = cuda.mem_alloc(
                output.nbytes
            )
            allocations.append(output_gpu)

            cuda.memcpy_htod(input_gpu, image)

            kernel = self._kernels[filter_name]

            if filter_name == "ups":

                logo_height, logo_width, _ = (
                    logo.shape
                )

                logo_gpu = cuda.mem_alloc(
                    logo.nbytes
                )
                allocations.append(logo_gpu)

                cuda.memcpy_htod(logo_gpu, logo)

                args = (
                    input_gpu,
                    output_gpu,
                    logo_gpu,
                    np.int32(width),
                    np.int32(height),
                    np.int32(logo_width),
                    np.int32(logo_height),
                    np.int32(offset_x),
                    np.int32(offset_y),
                    np.float32(opacity)
                )

            else:

                args = (
                    input_gpu,
                    output_gpu,
                    np.int32(width),
                    np.int32(height)
                )

            start = cuda.Event()
            end = cuda.Event()

            start.record()

            kernel(
                *args,
                block=BLOCK,
                grid=grid
            )

            end.record()
            end.synchronize()

            kernel_ms = float(
                start.time_till(end)
            )

            cuda.memcpy_dtoh(
                output,
                output_gpu
            )

            metrics = {
                "filter": filter_name,
                "width": width,
                "height": height,
                "block": list(BLOCK),
                "grid": list(grid),
                "total_threads": (
                    math.prod(BLOCK)
                    * math.prod(grid)
                ),
                "kernel_ms": kernel_ms,
                "status": "SUCCESS"
            }

            if filter_name == "ups":

                metrics.update({
                    "logo_width": logo_width,
                    "logo_height": logo_height,
                    "offset_x": int(offset_x),
                    "offset_y": int(offset_y),
                    "opacity": float(opacity)
                })

            return output, metrics

        finally:

            for allocation in reversed(allocations):
                allocation.free()

    def close(self):

        with self._lock:

            if self._closed:
                return

            self.context.push()

            try:

                cuda.Context.synchronize()

                self._kernels.clear()
                self._modules.clear()

            finally:

                cuda.Context.pop()
                self.context.detach()
                self._closed = True

    def __enter__(self):

        return self

    def __exit__(
        self,
        exc_type,
        exc_value,
        traceback
    ):

        self.close()

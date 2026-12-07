
from typing import Literal
from uuid import UUID

from pydantic import BaseModel, Field


class CudaMetrics(BaseModel):

    filter: str

    width: int
    height: int

    block: list[int]
    grid: list[int]

    total_threads: int

    kernel_ms: float = Field(ge=0)

    processing_ms: float = Field(ge=0)

    status: Literal["SUCCESS"]

    logo_width: int | None = None
    logo_height: int | None = None

    offset_x: int | None = None
    offset_y: int | None = None

    opacity: float | None = None


class ProcessingResponse(BaseModel):

    request_id: UUID

    user_id: UUID

    status: Literal["SUCCESS"]

    filter: str

    content_type: Literal["image/png"]

    image_base64: str

    output_bytes: int

    sha256: str

    metrics: CudaMetrics

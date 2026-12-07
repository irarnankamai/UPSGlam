
import os
from pathlib import Path


# Directorio principal del servicio.
BASE_DIR = Path(__file__).resolve().parents[2]

# Informacion de la aplicacion.
APP_NAME = "UPSGlam GPU Service"
APP_VERSION = "1.2.0"
API_PREFIX = "/api/v1"

# Configuracion del servidor.
HOST = "0.0.0.0"
PORT = 8000

# Limites de procesamiento.
MAX_FILE_BYTES = 20 * 1024 * 1024

# Limite de solicitudes admitidas simultaneamente.
MAX_IN_FLIGHT_REQUESTS = int(
    os.getenv("MAX_IN_FLIGHT_REQUESTS", "4")
)

if MAX_IN_FLIGHT_REQUESTS < 1:
    raise ValueError(
        "MAX_IN_FLIGHT_REQUESTS debe ser mayor que cero"
    )

# Formatos de imagen permitidos.
ALLOWED_FORMATS = {"JPEG", "PNG"}

# Recurso institucional.
LOGO_PATH = (
    BASE_DIR
    / "assets"
    / "institutional"
    / "logo_ups.png"
)

# Parametros predeterminados del filtro UPS.
DEFAULT_OPACITY = 0.85
DEFAULT_LOGO_WIDTH = 0.25

# Configuracion de seguridad interna.
INTERNAL_API_KEY = os.getenv(
    "INTERNAL_API_KEY",
    ""
)

# Nivel de registro.
LOG_LEVEL = os.getenv(
    "LOG_LEVEL",
    "INFO"
).upper()

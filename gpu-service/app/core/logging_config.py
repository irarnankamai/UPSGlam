
import json
import logging
import sys

from datetime import datetime, timezone

from app.core.config import LOG_LEVEL


class JsonFormatter(logging.Formatter):

    def format(self, record):

        data = {
            "timestamp": datetime.fromtimestamp(
                record.created,
                tz=timezone.utc
            ).isoformat(),

            "level": record.levelname,

            "logger": record.name,

            "message": record.getMessage()
        }

        event_data = getattr(
            record,
            "event_data",
            None
        )

        if isinstance(event_data, dict):
            data["data"] = event_data

        if record.exc_info:
            data["exception"] = (
                self.formatException(
                    record.exc_info
                )
            )

        return json.dumps(
            data,
            ensure_ascii=False,
            default=str
        )


def configure_logging():

    logger = logging.getLogger("upsglam")

    logger.setLevel(LOG_LEVEL)

    logger.handlers.clear()

    handler = logging.StreamHandler(
        sys.stdout
    )

    handler.setFormatter(
        JsonFormatter()
    )

    logger.addHandler(handler)

    logger.propagate = False

    return logger


logger = configure_logging()


from pathlib import Path
from io import BytesIO

import base64
import hashlib
import json
import sys

from PIL import Image


ROOT = Path(__file__).resolve().parents[1]

OUTPUT = ROOT / "assets" / "output"


def main():

    filter_name = (
        sys.argv[1]
        if len(sys.argv) > 1
        else "gaussian"
    )

    response_path = (
        OUTPUT / f"rest_{filter_name}.json"
    )

    response = json.loads(
        response_path.read_text(
            encoding="utf-8"
        )
    )

    if response.get("status") != "SUCCESS":

        print(json.dumps(
            response,
            indent=2
        ))

        raise SystemExit(1)

    image_data = base64.b64decode(
        response["image_base64"],
        validate=True
    )

    actual_hash = hashlib.sha256(
        image_data
    ).hexdigest()

    metrics = response["metrics"]

    with Image.open(
        BytesIO(image_data)
    ) as image:

        image.load()

        width, height = image.size

        valid_format = image.format == "PNG"

    reference_path = (
        OUTPUT / f"rest_{filter_name}.png"
    )

    reference_path.write_bytes(
        image_data
    )

    valid = all([
        response["filter"] == filter_name,

        metrics["filter"] == filter_name,

        response["sha256"] == actual_hash,

        response["output_bytes"] == len(image_data),

        width == metrics["width"],

        height == metrics["height"],

        valid_format,

        metrics["status"] == "SUCCESS",

        metrics["kernel_ms"] >= 0
    ])

    summary = {
        key: value
        for key, value in response.items()
        if key != "image_base64"
    }

    print("=" * 60)

    print("UPSGlam - Validacion REST")

    print("=" * 60)

    print(json.dumps(
        summary,
        indent=2
    ))

    print("Imagen generada:", reference_path.name)

    print("SHA256 correcto:",
          actual_hash == response["sha256"])

    print("Validacion:", valid)

    if not valid:

        raise SystemExit(1)


if __name__ == "__main__":

    main()

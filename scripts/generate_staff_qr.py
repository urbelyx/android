from pathlib import Path

import qrcode
from qrcode.image.svg import SvgPathImage

PUBLIC_URL = "https://edge.sky-guide.ru/"
OUTPUT = Path(__file__).resolve().parents[1] / "ops/staff-site/qr.svg"

qr = qrcode.QRCode(error_correction=qrcode.constants.ERROR_CORRECT_M, box_size=8, border=4)
qr.add_data(PUBLIC_URL)
qr.make(fit=True)
qr.make_image(
    image_factory=SvgPathImage,
    fill_color="#332823",
    back_color="#ffffff",
).save(OUTPUT)

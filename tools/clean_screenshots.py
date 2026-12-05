#!/usr/bin/env python3
"""Clean the README screenshots: crop the desktop chrome, mask the LAN address."""
import shutil
from pathlib import Path

import numpy as np
import qrcode
from PIL import Image, ImageDraw, ImageFont

ROOT = Path(__file__).resolve().parents[1] if "__file__" in globals() else Path.cwd()
IMG = ROOT / "img"
DEMO = "http://192.168.1.50:8488"

QR_BOX = (1177, 583, 1605, 1011)      # module area in sc_2, full res
QR_PITCH = (QR_BOX[2] - QR_BOX[0]) / 25.0
PILL = (1066, 1300, 1718, 1396)       # rounded address pill in sc_2
PILL_TEXT_LEFT = 1106
PILL_TEXT_BOTTOM = 1376

URL_BAND = (1225, 1300, 1545, 1336)   # address line inside the settings dialog
URL_LEFT = 1238
URL_BOTTOM = 1327

# Phone captures (Pixel 7). Same idea, smaller type.
PHONE_CROP = (116, 225, 808, 1692)
PHONE_ADDRESS_BAND = (244, 253, 452, 292)
PHONE_ADDRESS_LEFT = 248
PHONE_ADDRESS_BOTTOM = 286
PHONE_DIALOG_BAND = (140, 1430, 392, 1460)
PHONE_DIALOG_LEFT = 145
PHONE_DIALOG_BOTTOM = 1452


def mask_qr(image: Image.Image) -> None:
    """Paint a fresh QR for the demo address on the same grid."""
    code = qrcode.QRCode(error_correction=qrcode.constants.ERROR_CORRECT_L, border=0)
    code.add_data(DEMO)
    code.make(fit=True)
    matrix = code.get_matrix()
    draw = ImageDraw.Draw(image)
    left, top, right, bottom = QR_BOX
    draw.rectangle((left, top, right, bottom), fill="white")
    for row, cells in enumerate(matrix):
        for col, dark in enumerate(cells):
            if not dark:
                continue
            x = round(left + col * QR_PITCH)
            y = round(top + row * QR_PITCH)
            draw.rectangle((x, y, round(x + QR_PITCH), round(y + QR_PITCH)), fill="black")


def mask_pill(image: Image.Image) -> None:
    """Repaint the pill and write the demo address in the same orange."""
    draw = ImageDraw.Draw(image)
    draw.rounded_rectangle(PILL, radius=16, fill=(51, 43, 35))
    font = fit_font("Menlo.ttc", DEMO, width=PILL[2] - PILL_TEXT_LEFT - 60, height=52)
    box = draw.textbbox((0, 0), DEMO, font=font)
    draw.text(
        (PILL_TEXT_LEFT, PILL_TEXT_BOTTOM - box[3]),
        DEMO,
        font=font,
        fill=(237, 166, 95),
    )


def mask_dialog_url(image: Image.Image) -> None:
    """Swap the address line in the settings dialog for the demo one."""
    draw = ImageDraw.Draw(image)
    background = image.getpixel((URL_BAND[0] - 20, URL_BAND[1] + 18))
    draw.rectangle(URL_BAND, fill=background)
    font = fit_font("SFNS.ttf", DEMO, width=275, height=26)
    box = draw.textbbox((0, 0), DEMO, font=font)
    draw.text((URL_LEFT, URL_BOTTOM - box[3]), DEMO, font=font, fill=(140, 144, 153))


def mask_phone_address(image: Image.Image) -> None:
    """Swap the address in the phone browser bar, keep the warning triangle."""
    draw = ImageDraw.Draw(image)
    draw.rectangle(PHONE_ADDRESS_BAND, fill=(55, 31, 6))
    font = fit_font("SFNS.ttf", DEMO, width=196, height=30)
    box = draw.textbbox((0, 0), DEMO, font=font)
    draw.text((PHONE_ADDRESS_LEFT, PHONE_ADDRESS_BOTTOM - box[3]), DEMO,
              font=font, fill=(200, 162, 127))


def mask_phone_dialog(image: Image.Image) -> None:
    """Swap the address line in the phone settings sheet."""
    draw = ImageDraw.Draw(image)
    background = image.getpixel((PHONE_DIALOG_BAND[2] + 20, PHONE_DIALOG_BAND[1] + 10))
    draw.rectangle(PHONE_DIALOG_BAND, fill=background)
    font = fit_font("SFNS.ttf", DEMO, width=237, height=26)
    box = draw.textbbox((0, 0), DEMO, font=font)
    draw.text((PHONE_DIALOG_LEFT, PHONE_DIALOG_BOTTOM - box[3]), DEMO,
              font=font, fill=(150, 150, 150))


def fit_font(name: str, text: str, width: int, height: int) -> ImageFont.FreeTypeFont:
    """Largest size whose rendered text fits the width and the height."""
    path = f"/System/Library/Fonts/{name}"
    size = height
    while size > 8:
        font = ImageFont.truetype(path, size)
        box = ImageFont.FreeTypeFont.getbbox(font, text)
        if box[2] - box[0] <= width and box[3] - box[1] <= height:
            return font
        size -= 1
    return ImageFont.truetype(path, 10)


def export(source: Path, target: Path, crop: tuple) -> None:
    image = Image.open(source).convert("RGB")
    if source.name == "sc_2.png":
        mask_qr(image)
        mask_pill(image)
    if source.name == "sc_4.png":
        mask_dialog_url(image)
    if source.name in ("sc1.png", "sc2.png"):
        mask_phone_address(image)
    if source.name == "sc2.png":
        mask_phone_dialog(image)
    image = image.crop(crop)
    width = 460 if "phone-" in target.name else 1600
    image = image.resize((width, round(image.height * width / image.width)), Image.LANCZOS)
    image.save(target, "WEBP", quality=85, method=6)
    print(f"{target.name}: {target.stat().st_size // 1024} KB, {image.size}")


def main() -> None:
    trash = ROOT / ".trash" / "img-originals"
    trash.mkdir(parents=True, exist_ok=True)
    jobs = [
        ("sc_1.png", "home.webp", (112, 140, 2671, 1579)),
        ("sc_2.png", "transfer.webp", (112, 140, 2671, 1579)),
        ("sc_3.png", "phone.webp", (132, 235, 3114, 1742)),
        ("sc_4.png", "settings.webp", (132, 235, 3114, 1742)),
        ("sc1.png", "phone-home.webp", PHONE_CROP),
        ("sc2.png", "phone-timer.webp", PHONE_CROP),
    ]
    for source, target, crop in jobs:
        origin = IMG / source
        if not origin.exists():
            origin = trash / source
        export(origin, IMG / target, crop)
    for source, _, _ in jobs:
        origin = IMG / source
        if origin.exists():
            shutil.move(str(origin), str(trash / source))
    print("originals are in .trash/img-originals")


if __name__ == "__main__":
    main()

"""Crea copias Android optimizadas; nunca modifica los originales.

Requiere Pillow. Ejecutar: python tools/prepare_brand_assets.py --source <carpeta>
"""
import argparse
import hashlib
import json
from collections import deque
from pathlib import Path

from PIL import Image


ROOT = Path(__file__).resolve().parents[1]
SOURCES = {
    "pillbox_pro": "PillBox Pro blanco con carrusel azul.png",
    "brand_tecsup": "TECSUO_LOGO-removebg-preview.png",
    "brand_dispensalud": "LOGO DISOENSALID.png",
}


def remove_outer_background(image):
    """Quita solo el azul conectado al borde, sin vaciar huecos internos del logo."""
    pixels = image.load()
    background = pixels[0, 0][:3]
    visited = set()
    pending = deque([(x, y) for x in range(image.width) for y in (0, image.height - 1)] +
                    [(x, y) for y in range(image.height) for x in (0, image.width - 1)])
    while pending:
        x, y = pending.popleft()
        if (x, y) in visited or not (0 <= x < image.width and 0 <= y < image.height):
            continue
        visited.add((x, y))
        color = pixels[x, y]
        if max(abs(color[i] - background[i]) for i in range(3)) > 24:
            continue
        pixels[x, y] = (*color[:3], 0)
        pending.extend(((x - 1, y), (x + 1, y), (x, y - 1), (x, y + 1)))
    return image


def tecsup_dark_variant(image):
    """Variante para fondo oscuro: solo letras neutras oscuras pasan a blanco.

    El símbolo azul, el lema azul, las zonas blancas y el alfa se conservan.
    """
    pixels = image.load()
    for y in range(min(160, image.height)):
        for x in range(180, image.width):
            r, g, b, a = pixels[x, y]
            if max(r, g, b) - min(r, g, b) < 24 and max(r, g, b) < 110:
                pixels[x, y] = (247, 249, 252, a)
    return image


def prepare(source: Path):
    output = ROOT / "app/src/main/res/drawable-nodpi"
    output.mkdir(parents=True, exist_ok=True)
    report = {}
    images = {}
    for resource, filename in SOURCES.items():
        original = source / filename
        original_bytes = original.read_bytes()
        with Image.open(original) as opened:
            image = opened.convert("RGBA")
        size = image.size
        alpha = image.getchannel("A")
        # Las dos imágenes transparentes tienen ruido de alfa <=8 en áreas vacías.
        # El margen adicional conserva los bordes suaves, el texto y el producto completo.
        bounds = (0, 0, *size)
        if resource != "brand_dispensalud":
            visible = alpha.point(lambda value: 255 if value > 8 else 0).getbbox()
            padding = 24 if resource == "pillbox_pro" else 12
            bounds = (max(0, visible[0] - padding), max(0, visible[1] - padding),
                      min(size[0], visible[2] + padding), min(size[1], visible[3] + padding))
            image = image.crop(bounds)
        if max(image.size) > 896:
            image.thumbnail((896, 896), Image.Resampling.LANCZOS)
        if resource == "brand_dispensalud":
            image = remove_outer_background(image)
        elif resource == "brand_tecsup":
            image = tecsup_dark_variant(image)
        destination = output / f"{resource}.webp"
        image.save(destination, "WEBP", lossless=True, method=6, exact=True)
        images[resource] = image
        report[resource] = {
            "original_name": filename,
            "original_size": size,
            "original_bytes": len(original_bytes),
            "original_sha256": hashlib.sha256(original_bytes).hexdigest(),
            "original_alpha": alpha.getextrema(),
            "crop_bounds": bounds,
            "output": str(destination.relative_to(ROOT)).replace("\\", "/"),
            "output_size": image.size,
            "output_bytes": destination.stat().st_size,
            "presentation": "Transparencia exterior; variante nocturna sin placa" if resource.startswith("brand_") else "Producto original",
        }
        assert original.read_bytes() == original_bytes, "El original no debe cambiar"

    mark = images["brand_dispensalud"]
    # Canvas del splash de Android 12+: todo el rectángulo del logo queda dentro
    # del círculo seguro. No se deforma ni se usa el recorte circular como imagen.
    splash = Image.new("RGBA", (864, 864), (0, 0, 0, 0))
    splash.alpha_composite(mark, ((864 - mark.width) // 2, (864 - mark.height) // 2))
    splash.save(output / "brand_splash_icon.png", optimize=True)

    # Área de marca nativa 200x80 dp a 3x, ahora sin placa rectangular.
    partner = images["brand_tecsup"].copy()
    partner.thumbnail((480, 150), Image.Resampling.LANCZOS)
    branding = Image.new("RGBA", (600, 240), (0, 0, 0, 0))
    branding.alpha_composite(partner, ((600 - partner.width) // 2, (240 - partner.height) // 2))
    branding.save(output / "brand_splash_tecsup.png", optimize=True)

    foreground = Image.new("RGBA", (432, 432), (0, 0, 0, 0))
    small_mark = mark.copy()
    small_mark.thumbnail((190, 190), Image.Resampling.LANCZOS)
    foreground.alpha_composite(small_mark, ((432 - small_mark.width) // 2, (432 - small_mark.height) // 2))
    foreground.save(output / "brand_launcher_foreground.png", optimize=True)
    for density, pixels in {"mdpi": 48, "hdpi": 72, "xhdpi": 96, "xxhdpi": 144, "xxxhdpi": 192}.items():
        icon = Image.new("RGBA", (pixels, pixels), "#0E233A")
        fitted = mark.copy()
        fitted.thumbnail((round(pixels * .7), round(pixels * .7)), Image.Resampling.LANCZOS)
        icon.alpha_composite(fitted, ((pixels - fitted.width) // 2, (pixels - fitted.height) // 2))
        folder = ROOT / f"app/src/main/res/mipmap-{density}"
        for name in ("ic_launcher", "ic_launcher_round"):
            icon.save(folder / f"{name}.webp", lossless=True, method=6)

    (ROOT / "design/brand_assets.json").write_text(json.dumps(report, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(json.dumps(report, ensure_ascii=False, indent=2))


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--source", type=Path, required=True)
    prepare(parser.parse_args().source)

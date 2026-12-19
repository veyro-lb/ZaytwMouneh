from pathlib import Path
from PIL import Image, ImageOps
root = Path(__file__).resolve().parent.parent
source = root / "public/favicon.jpg"
out = root / "android/app/src/main/res/drawable-nodpi"
out.mkdir(parents=True, exist_ok=True)
with Image.open(source) as img:
    logo = ImageOps.contain(ImageOps.exif_transpose(img).convert("RGB"), (448, 448), Image.Resampling.LANCZOS)
canvas = Image.new("RGB", (512, 512), "#f8f3e9")
canvas.paste(logo, ((512-logo.width)//2, (512-logo.height)//2))
canvas.save(out / "app_icon.png")

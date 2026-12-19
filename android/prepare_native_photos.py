from pathlib import Path
from PIL import Image, ImageOps
import json
root=Path(__file__).resolve().parent.parent
pub=root/"public"
out=root/"android/app/src/main/assets/native"
thumb=out/"thumbs"
thumb.mkdir(parents=True,exist_ok=True)
data=json.loads((out/"catalogue.json").read_text())
count=0
for p in data["items"]:
    if not p["asset"]: continue
    source=(pub/p["asset"]).resolve()
    if not source.is_relative_to(pub.resolve()) or not source.is_file(): continue
    try:
        with Image.open(source) as im:
            image=ImageOps.contain(ImageOps.exif_transpose(im).convert("RGBA"),(480,480),Image.Resampling.LANCZOS)
            canvas=Image.new("RGB",(480,480),"#f5f2e9")
            canvas.paste(image,((480-image.width)//2,(480-image.height)//2),image)
            canvas.save(thumb/(p["id"]+".webp"),"WEBP",quality=86,method=4)
            count+=1
    except (OSError,ValueError):
        print("Artwork skipped:",p["id"])
hero=pub/"assets/hero-village/village-pantry-mobile.webp"
with Image.open(hero) as im:
    image=ImageOps.fit(ImageOps.exif_transpose(im).convert("RGB"),(720,400),Image.Resampling.LANCZOS,centering=(0.5,0.50))
    image.save(out/"hero.webp","WEBP",quality=86,method=4)
if count<100: raise RuntimeError("Too few available catalogue thumbnails")
print("Optimized",count,"native thumbnails; hero bytes:",(out/"hero.webp").stat().st_size)

# Editorial imagery comes from the shop's own existing website artwork.
for name,asset in {
    "story-shop.webp":"assets/store-gallery/shop-interior-small.webp",
    "story-shelves.webp":"assets/store-gallery/inside-store-card.webp",
    "story-olives.webp":"assets/store-gallery/olive-jars-card.webp",
    "gift-hero.webp":"assets/gifts/gift-wrapped-olive-oil-example.webp",
    "recipe-hero.webp":"assets/decor/mouneh-recipes-olive-blossom.webp",
}.items():
    source=pub/asset
    if not source.is_file():
        print("Editorial artwork unavailable:",asset)
        continue
    with Image.open(source) as im:
        image=ImageOps.fit(ImageOps.exif_transpose(im).convert("RGB"),(720,420),Image.Resampling.LANCZOS,centering=(0.5,0.5))
        image.save(out/name,"WEBP",quality=78,method=4)

# Use the website's own variant artwork. WebP supports older Android devices.
shots=json.loads((out/"size-photos.json").read_text())
for variant,path in shots.items():
    source=(pub/path).resolve()
    if not source.is_relative_to(pub.resolve()): raise ValueError("Invalid photo")
    if source.suffix == ".avif":
        from PIL import features
        if not features.check("avif"):
            import subprocess, io
            source=io.BytesIO(subprocess.check_output(["convert", str(source), "png:-"]))
    with Image.open(source) as im:
        image=ImageOps.exif_transpose(im).convert("RGBA")
        image.thumbnail((1080,1350),Image.Resampling.LANCZOS)
        image.save(thumb/(variant+".webp"),"WEBP",quality=90,method=4)
print("Prepared size-specific photos",len(shots))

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
            image=ImageOps.contain(ImageOps.exif_transpose(im).convert("RGBA"),(520,520),Image.Resampling.LANCZOS)
            canvas=Image.new("RGB",(520,520),"#f5f2e9")
            canvas.paste(image,((520-image.width)//2,(520-image.height)//2),image)
            canvas.save(thumb/(p["id"]+".webp"),"WEBP",quality=84,method=4)
            count+=1
    except (OSError,ValueError):
        print("Artwork skipped:",p["id"])
hero=pub/"assets/hero-village/village-pantry-mobile.webp"
with Image.open(hero) as im:
    image=ImageOps.fit(ImageOps.exif_transpose(im).convert("RGB"),(1080,600),Image.Resampling.LANCZOS,centering=(0.5,0.50))
    image.save(out/"hero.webp","WEBP",quality=85,method=4)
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
        image=ImageOps.fit(ImageOps.exif_transpose(im).convert("RGB"),(1080,630),Image.Resampling.LANCZOS,centering=(0.5,0.5))
        image.save(out/name,"WEBP",quality=84,method=4)

# Prefer original detail and keep the complete catalog's bundled photo budget bounded.
# Re-encode unusually large photos first, preserving resolution and aspect ratio.
budget=15*1024*1024
files=sorted(thumb.glob("*.webp"),key=lambda x:x.stat().st_size,reverse=True)
total=sum(f.stat().st_size for f in files)
for quality in (78,72,66):
    if total<=budget: break
    for f in files:
        if total<=budget: break
        if f.stat().st_size<32000: continue
        before=f.stat().st_size
        with Image.open(f) as src:
            pixels=src.convert("RGB")
        pixels.save(f,"WEBP",quality=quality,method=5)
        total+=f.stat().st_size-before
print("Bundled catalogue artwork bytes:",total)

from pathlib import Path
from PIL import Image, ImageOps
import json
root=Path(__file__).resolve().parent.parent
pub=root/"public"
out=root/"android/app/src/main/assets/native"
thumb=out/"thumbs"
thumb.mkdir(parents=True,exist_ok=True)
detail=out/"detail"
detail.mkdir(parents=True,exist_ok=True)
THUMB_SIZE=960
DETAIL_SIZE=2048
# Keep the previous detail threshold and full zoom resolution; only adjust WebP encoding.
DETAIL_THRESHOLD=1080
THUMB_QUALITY=86
DETAIL_QUALITY=90
data=json.loads((out/"catalogue.json").read_text())
count=0
for p in data["items"]:
    if not p["asset"]: continue
    source=(pub/p["asset"]).resolve()
    if not source.is_relative_to(pub.resolve()) or not source.is_file(): continue
    try:
        with Image.open(source) as im:
            original=ImageOps.exif_transpose(im).convert("RGBA")
            # Preserve native detail without enlarging smaller originals.
            edge=min(THUMB_SIZE,max(original.size))
            image=original.copy()
            image.thumbnail((edge,edge),Image.Resampling.LANCZOS)
            canvas=Image.new("RGB",(edge,edge),"#f5f2e9")
            canvas.paste(image,((edge-image.width)//2,(edge-image.height)//2),image)
            canvas.save(thumb/(p["id"]+".webp"),"WEBP",quality=THUMB_QUALITY,method=4)
            # Preserve extra detail only when present in the verified original.
            if max(original.size)>DETAIL_THRESHOLD or p["id"]=="extra-virgin-olive-oil":
                original.thumbnail((DETAIL_SIZE,DETAIL_SIZE),Image.Resampling.LANCZOS)
                original.save(detail/(p["id"]+".webp"),"WEBP",quality=DETAIL_QUALITY,method=4)
            count+=1
    except (OSError,ValueError):
        print("Artwork skipped:",p["id"])
hero=pub/"assets/hero-village/village-pantry-mobile.webp"
with Image.open(hero) as im:
    source=ImageOps.exif_transpose(im).convert("RGB")
    width=min(1600,source.width,max(1,int(source.height*1.8)))
    image=ImageOps.fit(source,(width,max(1,round(width/1.8))),Image.Resampling.LANCZOS,centering=(0.5,0.50))
    image.save(out/"hero.webp","WEBP",quality=92,method=4)
if count<100: raise RuntimeError("Too few available catalogue thumbnails")
print("Optimized",count,"native thumbnails; hero bytes:",(out/"hero.webp").stat().st_size)

# Editorial imagery comes from the shop's own existing website artwork.
for name,asset in {
    "story-shop.webp":"assets/store-gallery/shop-interior.webp",
    "story-shelves.webp":"assets/store-gallery/inside-store.jpg",
    "story-olives.webp":"assets/store-gallery/olive-jars.jpg",
    "gift-hero.webp":"assets/gifts/gift-wrapped-olive-oil-example.webp",
    "store-sign.webp":"assets/store-gallery/store-sign.jpg",
    "business-range.webp":"assets/store-gallery/bottles-and-shelves.jpg",
    "craft-jars.webp":"assets/store-gallery/homemade-jars.jpg",
    "recipe-hero.webp":"assets/decor/mouneh-recipes-olive-blossom.webp",
}.items():
    source=pub/asset
    if not source.is_file():
        print("Editorial artwork unavailable:",asset)
        continue
    with Image.open(source) as im:
        image=ImageOps.exif_transpose(im).convert("RGB")
        image.thumbnail((2048,1800),Image.Resampling.LANCZOS)
        image.save(out/name,"WEBP",quality=92,method=4)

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
        image.thumbnail((2048,2048),Image.Resampling.LANCZOS)
        image.save(detail/(variant+".webp"),"WEBP",quality=DETAIL_QUALITY,method=4)
        image.thumbnail((THUMB_SIZE,THUMB_SIZE),Image.Resampling.LANCZOS)
        image.save(thumb/(variant+".webp"),"WEBP",quality=THUMB_QUALITY,method=4)
print("Prepared size-specific photos",len(shots))
for directory in (thumb,detail):
    images=list(directory.glob("*.webp"))
    print(f"Bundled {directory.name}: {len(images)} images, {sum(p.stat().st_size for p in images):,} bytes")

# Package the same type families as the website, including redistribution terms.
from urllib.request import urlopen
from urllib.parse import quote
from time import sleep
base="https://raw.githubusercontent.com/google/fonts/ba5b6e57f9ba58c967fbe54dafb5eaa12fcc77c9/ofl/"
directory=out/"fonts"
directory.mkdir(exist_ok=True)
for family,filename,local in [
    ("dmsans","DMSans[opsz,wght].ttf","body"),
    ("playfairdisplay","PlayfairDisplay[wght].ttf","display"),
    ("tajawal","Tajawal-Regular.ttf","arabic"),
    ("tajawal","Tajawal-Bold.ttf","arabic-bold")
]:
    for resource,dest in [(filename,local+".ttf"),("OFL.txt",local+"-OFL.txt")]:
        for attempt in range(3):
            try:
                with urlopen(base+family+"/"+quote(resource),timeout=25) as source:
                    data=source.read()
                if dest.endswith(".ttf") and data[:4]!=bytes([0,1,0,0]): raise ValueError(resource)
                (directory/dest).write_bytes(data)
                break
            except OSError:
                if attempt==2: raise
                sleep(2)

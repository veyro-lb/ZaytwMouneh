"""Extract first-party content into Android assets. Never execute website scripts."""
from pathlib import Path
from html.parser import HTMLParser
import json,re
root=Path(__file__).resolve().parent.parent
pub=root/"public"
out=root/"android/app/src/main/assets/native"
docs=out/"docs"
docs.mkdir(parents=True,exist_ok=True)
class NativeText(HTMLParser):
    def __init__(self,lang):
        super().__init__(convert_charrefs=True); self.lang=lang; self.stack=[]; self.parts=[]; self.main=False
    def handle_starttag(self,tag,attrs):
        a=dict(attrs); classes=a.get("class","").split()
        if tag=="main": self.main=True
        skip=(not self.main or (self.stack and self.stack[-1][1]) or tag in ("script","style","svg","form","button","select","nav","template") or ("hidden" in a and not (tag=="article" and a.get("lang")==self.lang)) or any(c.startswith("only-") and c!="only-"+self.lang for c in classes) or (tag=="article" and a.get("lang") in ("en","ar","fr") and a.get("lang")!=self.lang))
        if tag not in ("br","img","input","hr","meta","link","source","area","wbr","embed","param","col"): self.stack.append((tag,skip))
        if not skip and tag in ("h1","h2","h3","h4","p","li","br","section","article","tr"): self.parts.append("\n")
    def handle_endtag(self,tag):
        if self.main and self.stack and not self.stack[-1][1] and tag in ("h1","h2","h3","h4","p","li","section","article","tr"): self.parts.append("\n")
        for i in range(len(self.stack)-1,-1,-1):
            if self.stack[i][0]==tag: del self.stack[i:];break
        if tag=="main": self.main=False
    def handle_data(self,d):
        if self.main and self.stack and not self.stack[-1][1]: self.parts.append(re.sub(r"\s+"," ",d))
    def result(self):
        return "\n\n".join(line.strip() for line in "".join(self.parts).splitlines() if line.strip())
for slug in ("terms","privacy","account-deletion","about","contact","returns","recipes","wholesale","gift"):
    source=(pub/(slug+".html")).read_text()
    # Only parse main markup; omit non-main site chrome and scripts.
    main=re.search(r"<main\b.*?</main>",source,re.S|re.I)
    assert main,slug
    for lang in ("en","ar","fr"):
        # The static legal source has English/Arabic; retain authoritative English when no French source exists.
        actual=lang if lang!="fr" or slug=="account-deletion" else "en"
        p=NativeText(actual);p.feed(main.group(0));content=p.result()
        if lang=="fr" and actual=="en":content="Texte original en anglais (traduction française non disponible dans cette version).\n\n"+content
        assert len(content)>100,(slug,lang)
        (docs/(slug+"-"+lang+".txt")).write_text(content)
def literal(file,marker):
    text=(pub/file).read_text();m=re.search(marker,text);assert m,file
    return json.JSONDecoder().raw_decode(text[m.end():].lstrip())[0]
photos=literal("product-photos.js",r"const map\s*=\s*")
(out/"photo-map.json").write_text(json.dumps({k:v["url"] for k,v in photos.items() if isinstance(v,dict) and "url" in v},ensure_ascii=False))
recipes=literal("recipe-library-v1.js",r"window\.ZWM_RECIPE_LIBRARY\s*=\s*")
fr=literal("recipe-library-fr-v1.js",r"window\.ZWM_RECIPE_FR\s*=\s*")
for r in recipes:r.update(fr.get(r["id"],{}))
assert len(recipes)>=25
(out/"recipes.json").write_text(json.dumps(recipes,ensure_ascii=False))
print("Prepared",len(photos),"photo references and",len(recipes),"native recipes; English/Arabic legal text and available French translations.")

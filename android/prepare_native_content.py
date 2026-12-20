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

# Build semantic document blocks rather than presenting the site as one long text label.
# Every nondecorative text node is retained; navigation and invisible alternatives are excluded.
class Blocks(HTMLParser):
    ignored={"script","style","svg","form","button","select","nav","template"}
    void={"br","img","input","hr","meta","link","source","area","wbr","embed","param","col"}
    breaks={"h1":"title","h2":"heading","h3":"subheading","h4":"subheading","p":"paragraph","li":"bullet","dt":"subheading","dd":"paragraph","article":"paragraph","section":"paragraph","aside":"paragraph","tr":"paragraph"}
    def __init__(self,lang):
        super().__init__(convert_charrefs=True)
        self.lang=lang;self.stack=[];self.parts=[];self.blocks=[];self.kind="paragraph"
    def flush(self):
        value=re.sub(r"\s+"," ","".join(self.parts)).strip();self.parts=[]
        if value and value not in ("✦","ZW") and not re.fullmatch(r"[0-9]{2}",value):
            self.blocks.append({"kind":self.kind,"text":value})
    def handle_starttag(self,tag,attrs):
        a=dict(attrs);classes=a.get("class","").split()
        inherited=bool(self.stack and self.stack[-1][1])
        mismatch=a.get("lang") in ("en","ar","fr") and a.get("lang")!=self.lang
        skip=inherited or tag in self.ignored or mismatch or (a.get("aria-hidden")=="true") or ("hidden" in a and not (tag=="article" and a.get("lang")==self.lang)) or any(c.startswith("only-") and c!="only-"+self.lang for c in classes)
        # Preserve link text in legal paragraphs, but omit links that are website navigation only.
        if tag=="a" and not any(t in ("p","li","dd","h1","h2","h3","h4") and not sk for t,sk,_ in self.stack): skip=True
        old=self.kind
        skip=skip or bool({"eyebrow","legal-number","is-head"} & set(classes))
        inline=any(t in ("p","li","h1","h2","h3","h4","dt","dd") for t,_,_ in self.stack)
        if not skip:
            if tag in self.breaks:self.flush();self.kind=self.breaks[tag]
            elif "legal-callout" in classes:
                self.flush();self.kind="summary"
            elif "data-label" in a:
                self.flush()
                self.kind="rowTitle" if tag=="strong" else "cell"
                self.parts.append(a["data-label"]+" · ")
            elif tag in ("strong","small") and not inline:
                in_date=any(t=="aside" for t,_,_ in self.stack)
                if in_date and tag=="strong":
                    self.kind="meta";self.parts.append(" ")
                else:
                    self.flush()
                    self.kind="meta" if in_date else ("summary" if old=="summary" else "subheading")
            elif tag=="br":self.parts.append(" ")
        if tag not in self.void:self.stack.append((tag,skip,old))
    def handle_endtag(self,tag):
        for i in range(len(self.stack)-1,-1,-1):
            if self.stack[i][0]==tag:
                _,skip,old=self.stack[i]
                if not skip and (tag in self.breaks or old!=self.kind or (tag=="strong" and old=="summary")):self.flush();self.kind=old
                del self.stack[i:];break
    def handle_data(self,d):
        if not self.stack or not self.stack[-1][1]:self.parts.append(d)
    def result(self):
        self.flush();return self.blocks

for slug in ("terms","privacy","account-deletion"):
    source=(pub/(slug+".html")).read_text()
    main=re.search(r"<main\b.*?</main>",source,re.S|re.I).group(0)
    for lang in ("en","ar","fr"):
        actual=lang if lang!="fr" or slug=="account-deletion" else "en"
        parser=Blocks(actual);parser.feed(main);blocks=parser.result()
        if actual!=lang:blocks.insert(0,{"kind":"notice","text":"Texte original en anglais (traduction française non disponible dans cette version)."})
        assert sum(len(x["text"]) for x in blocks)>500,(slug,lang)
        (docs/(slug+"-"+lang+".json")).write_text(json.dumps(blocks,ensure_ascii=False))

# The About page contains an explicitly authored story in all three languages.
about=(pub/"about.html").read_text()
story={}
for lang in ("en","ar","fr"):
    match=re.search(r'<div class="zwm-story-copy zwm-story-copy--'+lang+r'"[^>]*>(.*?)<p class="zwm-story-paragraph zwm-story-ending">(.*?)</p>',about,re.S)
    assert match,lang
    fragment=match.group(0)+"</div>"
    # Use the authored title and body only. The app supplies the navigation and photographs.
    heading=re.search(r'<h2[^>]*>(.*?)</h2>',fragment,re.S).group(1)
    paragraphs=re.findall(r'<p class="zwm-story-paragraph[^"]*"[^>]*>(.*?)</p>',fragment,re.S)
    def plain(src):
        parser=Blocks(lang);parser.feed("<p>"+src+"</p>");return " ".join(x["text"] for x in parser.result())
    story[lang]={"title":plain(heading),"paragraphs":[plain(x) for x in paragraphs]}
    assert len(story[lang]["paragraphs"])>=4,lang
(out/"story.json").write_text(json.dumps(story,ensure_ascii=False))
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

areas=literal("lebanon-areas.js",r"window\.ZWM_LEBANON_AREAS\s*=\s*")
assert len(areas)>1000 and all(a.get("id") and a.get("en") for a in areas)
(out/"areas.json").write_text(json.dumps(areas,ensure_ascii=False))
(out/"areas-source.txt").write_text((pub/"lebanon-areas.js").read_text().split("window.ZWM")[0]+"\nhttps://creativecommons.org/licenses/by/4.0/")
for r in recipes:
    assert len(r["ingredientsFr"])==len(r["ingredients"]),r["id"]
    for lang in ("En","Ar","Fr"):
        for key in ("steps","title","allergens","tip","storage"):
            assert r.get(key+lang), (r["id"],key,lang)

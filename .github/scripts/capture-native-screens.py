"""Capture the already-built Android app. No account login, order, payment or enquiry submission."""
import json, re, subprocess, time
from pathlib import Path
from xml.etree import ElementTree as ET
out=Path("screenshots");out.mkdir(exist_ok=True)
captures=[]
def adb(*args,check=True,timeout=35):
    return subprocess.run(["adb",*args],stdout=subprocess.PIPE,stderr=subprocess.PIPE,check=check,timeout=timeout).stdout
def dump():
    for _ in range(3):
        try:
            adb("shell","uiautomator","dump","/sdcard/zwm-ui.xml",timeout=25)
            return ET.fromstring(adb("shell","cat","/sdcard/zwm-ui.xml",timeout=8))
        except Exception:
            time.sleep(1)
    return ET.Element("hierarchy")
def nodes():
    return list(dump().iter("node"))
def desc(n):
    return n.attrib.get("content-desc","")
def txt(n):
    return n.attrib.get("text","")
def label(n):
    return desc(n) or txt(n)
def tap_xy(x,y):
    adb("shell","input","tap",str(x),str(y));time.sleep(.8)
def click_node(n):
    bounds=list(map(int,re.findall(r"\d+",n.attrib.get("bounds",""))))
    if len(bounds)!=4:return False
    x,y,X,Y=bounds
    if X<=x or Y<=y:return False
    tap_xy((x+X)//2,(y+Y)//2);return True
def tap(wanted,contains=False,attempts=3):
    wanted=wanted.casefold()
    for _ in range(attempts):
        ns=nodes()
        hit=[n for n in ns if n.attrib.get("enabled")!="false" and (any(wanted in v.casefold() for v in [txt(n),desc(n)]) if contains else any(wanted==v.casefold() for v in [txt(n),desc(n)]))]
        if hit:
            hit.sort(key=lambda n:n.attrib.get("clickable")!="true")
            if click_node(hit[0]):return True
        time.sleep(.7)
    return False
def visible(wanted):
    return any(wanted.casefold() in label(n).casefold() or wanted.casefold() in txt(n).casefold() for n in nodes())
def wait_for(wanted,limit=25):
    end=time.monotonic()+limit
    while time.monotonic()<end:
        if visible(wanted):return True
        time.sleep(1)
    return False
def swipe(up=True):
    adb("shell","input","swipe","360","1260" if up else "430","360","460" if up else "1250","400");time.sleep(.6)
def scroll_tap(wanted,limit=6,contains=False):
    for _ in range(limit):
        if tap(wanted,contains,1):return True
        swipe()
    return False
def screenshot(name,expected=None):
    if expected and not visible(expected):
        print("Skipped:",name,"expected",expected,flush=True);return False
    time.sleep(.5)
    f=out/(name+".png");f.write_bytes(adb("exec-out","screencap","-p",timeout=15))
    if f.stat().st_size < 15000:
        f.unlink();return False
    captures.append({"file":f.name,"screen":name,"visible_labels":[label(n)[:150] for n in nodes() if label(n)][:100]})
    (out/"capture-notes.json").write_text(json.dumps(captures,indent=2,ensure_ascii=False))
    print("Captured",name,flush=True);return True
def back():
    adb("shell","input","keyevent","4");time.sleep(.6)
def restart():
    adb("shell","am","force-stop","com.zaytwmouneh.app.debug")
    adb("shell","am","start","-n","com.zaytwmouneh.app.debug/com.zaytwmouneh.app.NativeShopActivity");time.sleep(4)
    wait_for("Shop the pantry")
def menu_route(name):
    restart()
    if not tap("Open menu"):return False
    return scroll_tap(name,5)
# Actual home and drawer.
restart()
wait_for("Shop the pantry",25)
time.sleep(6)
screenshot("01-home","Shop the pantry")
swipe();screenshot("02-home-collections","Zayt w Mouneh")
swipe();screenshot("03-home-products","Zayt w Mouneh")
if tap("Open menu"):
    screenshot("04-navigation","Shop all products")
    back()
# Catalogue, size choice, detail, basket, checkout, without sending request.
if tap("Shop"):
    wait_for("Shop the pantry",15);time.sleep(5)
    screenshot("05-shop","Shop the pantry")
    # Find any size choice displaying a dropdown glyph. The choice can be accessed without selecting.
    ns=nodes()
    sizes=[n for n in ns if "▾" in txt(n)]
    if sizes and click_node(sizes[0]):
        if screenshot("06-size-picker","Choose size"):back()
    # Use an actual product card title or image position, then check details.
    if visible("Shop the pantry"):
        tap_xy(173,480)
        wait_for("Product details",20)
        time.sleep(4)
        screenshot("07-product","Product details")
        if visible("Choose your size"):
            swipe();screenshot("08-product-sizes","Choose your size")
            if tap("Add to basket",contains=True):
                time.sleep(1)
                if tap("View basket"):
                    wait_for("Your basket",15);time.sleep(3)
                    screenshot("09-basket","Your basket")
                    if tap("Continue to checkout"):
                        wait_for("Review your items",25);time.sleep(2)
                        if screenshot("10-checkout-review","Review your items"):
                            swipe();screenshot("11-checkout-delivery","Delivery")
                            swipe();screenshot("12-checkout-contact","Contact details")
                            swipe();screenshot("13-checkout-payment","Payment method")
# Points and account sign-in. No credentials or actual login.
restart()
if tap("Points"):
    time.sleep(5);screenshot("14-points","Mouneh Points")
if tap("Account"):
    time.sleep(5);screenshot("15-account","My account")
    if tap("Sign in"):
        wait_for("Welcome back",12)
        screenshot("16-sign-in","Welcome back")
        swipe();screenshot("17-sign-in-fields","Sign in")
# Native gifts and wholesale. No submission.
if menu_route("Gift boxes"):
    wait_for("A thoughtful gift",25);time.sleep(2)
    screenshot("18-gifts","Gift boxes")
    if scroll_tap("Build your own gift",8):
        wait_for("Make it personal",25);screenshot("19-gift-builder","Make it personal")
        swipe();screenshot("20-gift-preferences","Personalize your gift")
        swipe();screenshot("21-gift-message","Gift message")
if menu_route("Wholesale & business"):
    wait_for("Your business",25);screenshot("22-wholesale","Wholesale & business")
    swipe();screenshot("23-wholesale-business-form","Your business")
    swipe();screenshot("24-wholesale-products","Products and quantities")
    swipe();screenshot("25-wholesale-planning","Purchasing plan")
    swipe();screenshot("26-wholesale-contact","Requirements & contact")
# Story and recipes
if menu_route("Our story"):
    wait_for("Our heritage",12);screenshot("27-story","Our story")
if menu_route("Recipes"):
    wait_for("Cook from the pantry",12);screenshot("28-recipes","Recipes")
# App home localization screenshots.
restart()
if tap("EN"):
    if tap("العربية"):
        time.sleep(2);screenshot("29-home-arabic","زيت ومونة")
        if tap("AR"):
            if tap("Français"):
                time.sleep(2);screenshot("30-home-french","Zayt w Mouneh")
print("Captured",len(captures),"screens; no purchases were submitted.",flush=True)
if not captures: raise RuntimeError("No screenshots captured")

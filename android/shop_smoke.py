"""Read-only smoke tests on a fresh emulator. No customer or payment data."""
import subprocess as sp, time, re, pathlib, xml.etree.ElementTree as ET
out=pathlib.Path('smoke')
out.mkdir(exist_ok=True)
pkg='com.zaytwmouneh.app.debug'
def adb(*args):
    return sp.check_output(['adb',*map(str,args)],timeout=35)
def shell(*args):return adb('shell',*args).decode()
def snap(name):
    time.sleep(1)
    (out/(name+'.png')).write_bytes(adb('exec-out','screencap','-p'))
def find(label,tap=True):
    for _ in range(5):
        time.sleep(1)
        shell('uiautomator','dump','/sdcard/ui.xml')
        root=ET.fromstring(shell('cat','/sdcard/ui.xml'))
        if any(n.get('text')=="Pixel Launcher isn't responding" for n in root.iter('node')):
            wait=next(n for n in root.iter('node') if n.get('text')=='Close app')
            x,y,u,v=map(int,re.findall(r'\d+',wait.get('bounds')))
            shell('input','tap',(x+u)//2,(y+v)//2)
            time.sleep(3)
            shell('am','start','-W','-n',pkg+'/com.zaytwmouneh.app.NativeShopActivity')
            time.sleep(4)
            continue
        if label in ('Privacy policy','Terms of service') and not any(n.get('text')==label for n in root.iter('node')):
            shell('input','swipe',230,1310,230,350,600)
            continue
        if label=='EN' and not any(label in (n.get('text'),n.get('content-desc')) for n in root.iter('node')):
            shell('input','keyevent',4)
        for n in root.iter('node'):
            if label in (n.get('text'),n.get('content-desc')) or (label.startswith('+  Add to cart ') and n.get('content-desc','').startswith(label)):
                x,y,u,v=map(int,re.findall(r'\d+',n.get('bounds')))
                if tap:shell('input','tap',(x+u)//2,(y+v)//2)
                return
    raise AssertionError(label+' missing: '+str([n.get('text') for n in root.iter('node') if n.get('text')][:25]))
def start(w,h):
    if f'{w}x{h}' not in shell('wm','size'):
        shell('wm','size',f'{w}x{h}')
        shell('wm','density','320')
        time.sleep(10)
    shell('am','force-stop',pkg)
    shell('am','start','-W','-n',pkg+'/com.zaytwmouneh.app.NativeShopActivity')
    time.sleep(9)
try:
    start(780,1688)
    snap('home')
    find('Shop')
    for attempt in range(3):
        try:
            find('+  Add to cart',False)
            break
        except AssertionError:
            find('Refresh prices')
            time.sleep(6)
    snap('shop')
    # Use the visible Add row to locate the left card even on GridView builds
    # where the selected first child is absent from the accessibility dump.
    find('+  Add to cart',False)
    def left_button(symbol,side=0):
        shell('uiautomator','dump','/sdcard/ui.xml')
        tree=ET.fromstring(shell('cat','/sdcard/ui.xml'))
        hits=[list(map(int,re.findall(r'\d+',n.get('bounds')))) for n in tree.iter('node') if n.get('text')==symbol]
        if hits:
            x,y,u,v=min(hits,key=lambda r:(r[1],r[0]))
            if x<390 or not side:
                shell('input','tap',(x+u)//2 if x<390 else 780-(x+u)//2,(y+v)//2)
                return (y+v)//2
        shell('input','tap',200+side*110,button_y)
        return button_y
    button_y=left_button('+  Add to cart')
    print('Tap height',button_y)
    snap('first-add')
    find('View basket  (1)   ·   $12.00',False)
    left_button('+',1)
    find('View basket  (2)   ·   $24.00',False)
    snap('two-units')
    left_button('−',-1)
    find('View basket  (1)   ·   $12.00',False)
    left_button('−',-1)
    find('+  Add to cart',False)
    left_button('+  Add to cart')
    find('View basket  (1)   ·   $12.00')
    time.sleep(4)
    snap('basket')
    find('Continue to checkout')
    time.sleep(5)
    snap('checkout')
    start(780,1688)
    find('Shop')
    find('Filters & sorting')
    snap('filters')
    shell('input','keyevent',4)
    shell('input','tap',195,822)
    find('Zoom',False)
    snap('product')
    find('Zoom')
    snap('zoom')
    find('Close')
    find('Back')
    find('Open menu')
    find('Shopping lists',False)
    snap('menu')
    shell('input','swipe',280,1360,280,315,480)
    find('Terms of service',False)
    snap('support')
    find('Terms of service')
    snap('terms')
    find('A+')
    snap('reading')
    find('Contents')
    snap('contents')
    shell('input','keyevent',4)
    find('Back')
    find('Open menu')
    find('Shopping lists',False)
    shell('input','swipe',280,1360,280,315,480)
    find('Privacy policy')
    snap('privacy')
    find('Contents')
    snap('privacy-index')
    shell('input','keyevent',4)
    start(780,1688)
    find('Account')
    time.sleep(3)
    snap('account')
    find('Points')
    time.sleep(3)
    snap('points')
    find('Search')
    time.sleep(1)
    shell('input','text','zaatar')
    find('zaatar',False)
    shell('input','keyevent',66)
    snap('search')

    find('EN')
    find('العربية')
    find('الرئيسية')
    snap('arabic')
    find('افتح القائمة')
    find('قوائم التسوق',False)
    snap('menu-ar')
    shell('input','keyevent',4)
    find('AR')
    find('Français')
    find('Accueil',False)
    snap('french')
    start(1920,1080)
    find('Boutique')
    snap('wide')
    find('Ouvrir le menu')
    find('Listes de courses',False)
    snap('menu-wide')
    shell('input','keyevent',4)
    find('Compte',False)
    assert 'FATAL EXCEPTION' not in shell('logcat','-b','crash','-d')
finally:
    snap('last')
    print(shell('logcat','-b','crash','-d')[-2200:])

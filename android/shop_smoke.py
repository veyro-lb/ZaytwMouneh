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
        if label=='EN' and not any(label in (n.get('text'),n.get('content-desc')) for n in root.iter('node')):
            shell('input','keyevent',4)
        for n in root.iter('node'):
            if label in (n.get('text'),n.get('content-desc')) or (label.startswith('+  Add to cart ') and n.get('content-desc','').startswith(label)):
                x,y,u,v=map(int,re.findall(r'\d+',n.get('bounds')))
                if tap:shell('input','tap',(x+u)//2,(y+v)//2)
                return
    raise AssertionError(label+' missing: '+str([n.get('text') for n in root.iter('node') if n.get('text')][:25]))
def start(w,h):
    shell('am','force-stop',pkg)
    shell('wm','size',f'{w}x{h}')
    shell('wm','density','320')
    shell('am','start','-W','-n',pkg+'/com.zaytwmouneh.app.NativeShopActivity')
    time.sleep(9)
try:
    start(780,1688)
    snap('home')
    find('Shop')
    snap('shop')
    find('+  Add to cart Extra Virgin Olive Oil')
    find('Increase Extra Virgin Olive Oil')
    find('2',False)
    snap('two-units')
    find('Decrease Extra Virgin Olive Oil')
    find('Decrease Extra Virgin Olive Oil')
    find('+  Add to cart Extra Virgin Olive Oil',False)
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
    find('AR')
    find('Français')
    find('Accueil',False)
    snap('french')
    start(1920,1080)
    find('Boutique')
    snap('wide')
    find('Compte',False)
    assert 'FATAL EXCEPTION' not in shell('logcat','-b','crash','-d')
finally:
    snap('last')
    print(shell('logcat','-b','crash','-d')[-2200:])

"""Read-only smoke tests on a fresh emulator. No customer or payment data."""
import subprocess as sp, time, re, pathlib, sys, xml.etree.ElementTree as ET
mode=sys.argv[1] if len(sys.argv)>1 else "all"
assert mode in ("all","commerce","account")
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
            if label in (n.get('text'),n.get('content-desc')) or (label == '+  Add to basket' and n.get('content-desc','').startswith(('+  Add to basket ', 'Add to basket · '))):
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
    timings=shell('am','start','-W','-a','android.intent.action.MAIN','-c','android.intent.category.LAUNCHER','-n',pkg+'/com.zaytwmouneh.app.NativeShopActivity')
    print('Cold launcher start:',timings.strip(),flush=True)
    assert 'Status: ok' in timings, timings
    time.sleep(5)
    # The launcher must survive each restart; a dead emulator cannot be counted as a pass.
    assert pkg in shell('dumpsys','activity','activities'), 'Activity not present after launcher start'
try:
    if mode in ("all","commerce"):
        start(780,1688)
        snap('home')
        # The homepage's View all is a dedicated, scrollable, illustrated browser.
        find('View all')
        find('All categories',False)
        snap('categories')
        find('Olive Oil')
        find('Filters & sorting · Active filters · Olive Oil',False)
        shell('input','keyevent',4)
        find('All categories',False)
        shell('input','swipe',390,1270,390,420,550)
        snap('categories-scrolled')
        find('Back')
        find('View all',False)
        print('Verified category browser, filtered shop and back navigation')
        shell('input','swipe',390,330,390,1240,550)
        for step in range(4):
            shell('input','swipe',400,1250,400,375,650)
            snap('home-'+str(step))
        start(780,1688)
        find('Shop')
        for attempt in range(3):
            try:
                find('+  Add to basket',False)
                break
            except AssertionError:
                try:
                    find('Refresh prices')
                except AssertionError:
                    # Live catalogue may have loaded while the UI was being inspected.
                    pass
                time.sleep(6)
        snap('shop')
        # Use the visible Add row to locate the left card even on GridView builds
        # where the selected first child is absent from the accessibility dump.
        find('+  Add to basket',False)
        def left_button(symbol,side=0):
            shell('uiautomator','dump','/sdcard/ui.xml')
            tree=ET.fromstring(shell('cat','/sdcard/ui.xml'))
            hits=[list(map(int,re.findall(r'\d+',n.get('bounds')))) for n in tree.iter('node') if n.get('text')==symbol or (symbol=='+  Add to basket' and n.get('content-desc','').startswith(('+  Add to basket ', 'Add to basket · ')))]
            if hits:
                x,y,u,v=min(hits,key=lambda r:(r[1],r[0]))
                if x<390 or not side:
                    shell('input','tap',(x+u)//2 if x<390 else 780-(x+u)//2,(y+v)//2)
                    return (y+v)//2
            shell('input','tap',200+side*110,button_y)
            return button_y
        button_y=left_button('+  Add to basket')
        print('Tap height',button_y)
        snap('first-add')
        find('View basket  (1)   ·   $12.00',False)
        left_button('+',1)
        find('View basket  (2)   ·   $24.00',False)
        snap('two-units')
        left_button('−',-1)
        find('View basket  (1)   ·   $12.00',False)
        left_button('−',-1)
        find('+  Add to basket',False)
        left_button('+  Add to basket')
        find('View basket  (1)   ·   $12.00')
        time.sleep(4)
        find('24%',False)
        snap('basket')
        find('Continue to checkout')
        time.sleep(5)
        find('Contact',False)
        snap('checkout')
        for attempt in range(5):
            shell('uiautomator','dump','/sdcard/ui.xml')
            nodes=list(ET.fromstring(shell('cat','/sdcard/ui.xml')).iter('node'))
            label=next((i for i,n in enumerate(nodes) if n.get('text')=='City / village'),None)
            field=next((n for n in nodes[label+1:] if n.get('class')=='android.widget.EditText'),None) if label is not None else None
            if field is not None and int(re.findall(r'\d+',field.get('bounds'))[3])<1150:break
            shell('input','swipe',380,1160,380,680,500)
            time.sleep(.6)
        assert field is not None, 'City input missing'
        x,y,u,v=map(int,re.findall(r'\d+',field.get('bounds')))
        shell('input','tap',(x+u)//2,(y+v)//2)
        shell('input','text','Sibline')
        time.sleep(1)
        shell('input','keyevent',111)
        find('Sibline',False)
        find('Estimated total',False)
        shell('uiautomator','dump','/sdcard/ui.xml')
        labels=[node.get('text','') for node in ET.fromstring(shell('cat','/sdcard/ui.xml')).iter('node')]
        assert {'Subtotal', '$12.00', 'Delivery estimate', '$4–$6', 'Fee confirmed before dispatch.', 'Estimated total', '$16.00–$18.00'} <= set(labels), labels
        assert '$15.00' not in labels, labels
        print('Verified subtotal, delivery range, dispatch confirmation and estimated total range')
        snap('delivery')
        # Inspect only payment controls. Never tap review or place an order.
        for attempt in range(9):
            shell('uiautomator','dump','/sdcard/ui.xml')
            root=ET.fromstring(shell('cat','/sdcard/ui.xml'))
            radios=[n for n in root.iter('node') if n.get('class')=='android.widget.RadioButton']
            if radios and all(n.get('text') for n in radios):
                if all(int(re.findall(r'\d+',n.get('bounds'))[3])<1280 for n in radios):break
            shell('input','swipe',380,1190,380,650,480)
            time.sleep(.6)
        assert radios and sum(n.get('checked')=='true' for n in radios)==1
        snap('payment')
        if len(radios)==2:
            for target in sorted(radios,key=lambda n:n.get('checked')):
                x,y,u,v=map(int,re.findall(r'\d+',target.get('bounds')))
                shell('input','tap',(x+u)//2,(y+v)//2)
                shell('uiautomator','dump','/sdcard/ui.xml')
                tree=ET.fromstring(shell('cat','/sdcard/ui.xml'))
                assert [n.get('text') for n in tree.iter('node') if n.get('class')=='android.widget.RadioButton' and n.get('checked')=='true']==[target.get('text')]
                snap('payment-'+target.get('checked'))
        start(780,1688)
        find('View basket  (1)   ·   $12.00')
        find('Continue to checkout')
        time.sleep(6)
        find('Estimated total',False)
        snap('restored')
        # A restored scroll position may already be below the progress bar.
        seen=set()
        for step in range(10):
            shell('uiautomator','dump','/sdcard/ui.xml')
            visible={n.get('text') for n in ET.fromstring(shell('cat','/sdcard/ui.xml')).iter('node')}
            if '24%' in visible and '24%' not in seen:snap('restored-progress')
            seen.update(visible)
            if {'Sibline','24%'}<=seen:break
            shell('input','swipe',390,480,390,930,600)
            time.sleep(.5)
        assert {'Sibline','24%'}<=seen,'Restored city or progress missing'
        snap('restored-city')
        start(780,1688)
        find('Open menu')
        find('Recipes')
        snap('cookbook')
        find('Mujadara with Caramelized Onions')
        snap('recipe')
        find('Shop ingredients')
        time.sleep(5)
        snap('ingredients')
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
        find('Contents',False)
        snap('privacy')
        find('Contents')
        snap('privacy-index')
        shell('input','keyevent',4)
    if mode in ("all","account"):
        start(780,1688)
        find('Account')
        time.sleep(3)
        snap('account')
        find('Points')
        time.sleep(3)
        find('Mouneh Wallet',False)
        find('+20 points',False)
        snap('points')
        # Search is in the navigation menu, not a global button on Points.
        find('Open menu')
        find('Search')
        time.sleep(1)
        find('Find a product')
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
    # Do not mask the original assertion or timeout if the runner itself becomes unresponsive.
    for name,cmd in [
        ("device-state",("get-state",)),
        ("crash",("logcat","-b","crash","-d")),
        ("startup",("logcat","-d","-s","ZWMStartup:I","ActivityTaskManager:I","AndroidRuntime:E")),
    ]:
        try:
            (out/(name+".txt")).write_bytes(sp.check_output(["adb",*cmd],timeout=8))
        except (sp.SubprocessError,OSError) as exc:
            print(name,"diagnostic unavailable:",type(exc).__name__,flush=True)
    try:snap('last')
    except (sp.SubprocessError,OSError) as exc:print("Screenshot unavailable:",type(exc).__name__,flush=True)

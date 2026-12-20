import sys,subprocess,re,xml.etree.ElementTree as ET
def dump():
    subprocess.run("adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; adb pull /sdcard/u.xml /tmp/u.xml >/dev/null 2>&1",shell=True)
    try: return ET.parse('/tmp/u.xml').getroot()
    except Exception: return None
def nodes(root):
    for n in root.iter('node'):
        t=(n.get('text') or '')+' | '+(n.get('content-desc') or '')
        m=re.match(r'\[(\d+),(\d+)\]\[(\d+),(\d+)\]',n.get('bounds') or '')
        if m: yield t,[int(x) for x in m.groups()],n
def find(q):
    r=dump()
    if r is None: return None
    for t,b,n in nodes(r):
        if q.lower() in t.lower(): return b
    return None
def texts():
    r=dump()
    return [t for t,b,n in nodes(r) if t.strip(' |')] if r is not None else []
if __name__=='__main__':
    cmd=sys.argv[1]
    if cmd=='tap':
        b=find(sys.argv[2])
        if b: subprocess.run(['adb','shell','input','tap',str((b[0]+b[2])//2),str((b[1]+b[3])//2)]); print('tapped',sys.argv[2])
        else: print('notfound',sys.argv[2]); sys.exit(1)
    elif cmd=='has':
        sys.exit(0 if find(sys.argv[2]) else 1)
    elif cmd=='texts':
        print('\n'.join(texts()))

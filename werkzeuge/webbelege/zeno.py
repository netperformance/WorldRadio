import json,re,urllib.request,gzip,unicodedata,time
from concurrent.futures import ThreadPoolExecutor
UA={'User-Agent':'StationCountryCheck/1.0'}
def get(u):
    d=urllib.request.urlopen(urllib.request.Request(u,headers=UA),timeout=25).read()
    return (gzip.decompress(d) if d[:2]==b'\x1f\x8b' else d).decode('utf8','replace')
slugs=set()
for i in range(1,5): slugs|=set(re.findall(r'<loc>https://zeno\.fm/radio/([^/<]+)/?</loc>',get(f'https://zeno.fm/sitemap-stations-{i}.xml')))
print(len(slugs),flush=True)
g=json.load(open('../lauf/daten/gesammelt.json'))['sender']
def sl(n):
    n=unicodedata.normalize('NFKD',n.casefold());n=''.join(c for c in n if not unicodedata.combining(c))
    return re.sub(r'[^a-z0-9]+','-',n).strip('-')
A={}
for k,s in g.items():
    ids=[m[1] for u in s['urls'] if (m:=re.search(r'zeno\.fm/(?:radio/)?(\w{10,})',u))]
    if not ids: continue
    m=re.search(r'zeno\.fm/radio/([^/?]+)',s['homepage'])
    c=[m[1]] if m else []
    b=sl(s['name']); c+=[x for x in (b,b+'-fm','radio-'+b,b.removesuffix('-fm'),b.removeprefix('radio-')) if x in slugs]
    for x in dict.fromkeys(c): A.setdefault(x,[]).append(k)
print(len(A),flush=True)
def h(x):
    try:
        t=get(f'https://zeno.fm/radio/{x}/')
        c=re.findall(r'[?&;](?:amp;)?country=([^"&]+)',t)
        return x,{'land':c[:2],'ids':sorted(set(re.findall(r'\b[a-z0-9]{10,14}uv\b',t)))[:60]}
    except Exception as e: return x,{'fehler':repr(e)[:50]}
r={};t0=time.time()
with ThreadPoolExecutor(5) as p:
    for i,(x,y) in enumerate(p.map(h,A)):
        r[x]=y
        if i%200==199: json.dump({'a':A,'r':r},open('zeno.json','w')); print(i,time.time()-t0,x,y if i%600<200 else '',flush=True)
json.dump({'a':A,'r':r},open('zeno.json','w'));print('fertig',len(r))

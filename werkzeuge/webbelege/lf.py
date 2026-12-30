import json,re,urllib.request
from concurrent.futures import ThreadPoolExecutor
g=json.load(open('../lauf/daten/gesammelt.json'))['sender']
N={}
for k,s in g.items():
    for u in [*s['urls'],s['homepage']]:
        m=re.match(r'https?://([\w-]+)\.stream\.laut\.fm',u) or re.match(r'https?://(?:www\.|stream\.)?laut\.fm/([\w-]+)',u)
        if m: N.setdefault(m[1].lower(),[]).append(k)
print(len(N))
def h(n):
    try:
        d=json.load(urllib.request.urlopen(urllib.request.Request('https://api.laut.fm/station/'+n,headers={'User-Agent':'StationCountryCheck/1.0'}),timeout=15))
        return n,{x:d.get(x) for x in('location','lat','lng','display_name','description')}|{'web':(d.get('third_parties')or{}).get('website',{}).get('url')}
    except Exception as e: return n,{'fehler':repr(e)[:60]}
with ThreadPoolExecutor(6) as p: r=dict(p.map(h,list(N)))
json.dump(r,open('lautfm.json','w'),ensure_ascii=False)
print(sum(1 for x in r.values() if x.get('location')),sum(1 for x in r.values() if x.get('lat')),sum('fehler' in x for x in r.values()))
from collections import Counter
print(Counter(x.get('location') for x in r.values()).most_common(30)); print(Counter(x.get('fehler') for x in r.values()).most_common(4))

import json,gzip,pickle,re,sys
sys.path.insert(0,'.')
import sender_laender as L
from collections import Counter,defaultdict
from urllib.parse import urlsplit
W=json.load(gzip.open('../lauf/daten/webseiten.json.gz','rt'));P=pickle.load(open('seiten_p.pkl','rb'))
C=json.load(open('../x/geonamescache/data/countries.json'))
tel=defaultdict(set);na={}
for c,d in C.items():
    p=re.sub(r'\D','',d['phone'].split('and')[0].split(',')[0])
    if d['phone'].startswith(('1-','+1-')): continue
    if p: tel[p].add(c)
    for n in (d['name'],c,d['iso3']): na[L.glatt(n)]=c
for n,c in L.WEITERE_NAMEN.items(): na[n]=c
for a,b in {'united states of america':'US','u.s.a.':'US','great britain':'GB','russian federation':'RU','south korea':'KR','czech republic':'CZ','ivory coast':'CI','viet nam':'VN','türkiye':'TR','bosnia & herzegovina':'BA','trinidad & tobago':'TT','congo kinshasa':'CD','democratic republic of the congo':'CD','macedonia':'MK','republic of serbia':'RS','cote divoire':'CI','jamaica':'JM','dominican republic':'DO','cape verde':'CV','netherlands':'NL','the netherlands':'NL','virgin islands (usa)':'VI','sao tome & principe':'ST','dominica':'DM','st lucia':'LC','north macedonia':'MK','cote d\'ivoire':'CI'}.items(): na[L.glatt(a)]=b
tel['7']={'RU','KZ'};tel['44']={'GB'};tel['47']={'NO'};tel['61']={'AU'};tel['39']={'IT'};tel['358']={'FI'};tel['590']={'GP'};tel['262']={'RE'};tel['212']={'MA'};tel['599']={'CW','BQ'};tel['1']={'US','CA'}
def telc(t):
    for n in (3,2,1):
        if t[:n] in tel and len(t)>=n: return tel[t[:n]]
    return set()
S={};zahl=Counter()
for u,h in W.items():
    e={}
    if u in P and len(h.get('w',()))>=20: e['p']={c:round(x,3) for c,x in P[u].items() if x>=.01}
    # Eine Vorwahl zaehlt nur, wenn die Seite hoechstens zwei Laender nennt
    t=[frozenset(telc(x)) for x in h.get('tel',())];t={x for x in t if x}
    if len(t)==1: e['t']=sorted(next(iter(t)));zahl['tel']+=1
    a={na.get(L.glatt(x),'') for x in h.get('adr',())}-{''}
    if len(a)==1: e['a']=a.pop();zahl['adr']+=1
    if e:S[u]=e
wd=json.load(open('wikidata.json'));wq=defaultdict(Counter)
def norm(u):
    t=urlsplit(u.lower());return (t.hostname or '').removeprefix('www.')+t.path.rstrip('/')
for c,u in wd['P856']+wd['P963']:
    n=norm(u)
    if n: wq[n][c]+=1
    if '/' not in n: pass
Q={n:c.most_common(1)[0][0] for n,c in wq.items() if len(c)==1}
z=json.load(open('zeno.json'));Z={}
from urllib.parse import unquote_plus
unb=Counter();treff=Counter()
for slug,ks in z['a'].items():
    r=z['r'].get(slug,{});l={unquote_plus(x) for x in r.get('land',())}
    if len(l)!=1: continue
    n=l.pop();c=na.get(L.glatt(n))
    if not c: unb[n]+=1;continue
    for i in r.get('ids',()): Z.setdefault(i,set()).add(c)
    Z['radio/'+slug]={c}
Z={i:next(iter(c)) for i,c in Z.items() if len(c)==1}
lf=json.load(open('lautfm.json'));LF={n:[round(d['lat'],3),round(d['lng'],3),(d.get('location')or'')[:60]] for n,d in lf.items() if d.get('lat') and d.get('lng')}
print(len(S),zahl,len(Q),len(Z),len(LF),unb.most_common(10))
with gzip.open('webbelege.json.gz','wt',compresslevel=9) as f: json.dump({'seiten':S,'wiki':Q,'zeno':Z,'lautfm':LF},f,ensure_ascii=False,separators=(',',':'),sort_keys=True)
# Passt es zur Angabe?
G=json.load(open('../lauf/daten/gesammelt.json'))['sender'];r=defaultdict(Counter);bsp=defaultdict(list)
for s in G.values():
    a=s['land_angabe'];e=S.get(s['homepage'],{})
    def t(k,c):
        if c and a:
            ok=a in c;r[k][ok]+=1
            if not ok:bsp[k].append((s['name'][:40],a,sorted(c),s['homepage'][:50]))
    t('tel',set(e.get('t',())));t('adr',{e['a']} if 'a' in e else 0)
    q=Q.get(norm(s['homepage'])) if s['homepage'] else None
    t('wiki',{q} if q else 0)
    zi={Z[i] for u in s['urls'] if (m:=re.search(r'zeno\.fm/(?:radio/)?(\w{10,})',u)) and (i:=m[1]) in Z}
    t('zeno',zi)
for k in r: print(k,r[k],r[k][1]/sum(r[k].values()));
import random
random.seed(1)
for k in bsp:
    print('--',k)
    for x in random.sample(bsp[k],12):print(x)

import json,urllib.request,urllib.parse,time,sys
H={"User-Agent":"StationCountryCheck/1.0","Accept":"application/sparql-results+json"}
def q(s):
    for i in range(4):
        try:
            r=urllib.request.Request("https://query.wikidata.org/sparql",data=urllib.parse.urlencode({"query":s}).encode(),headers=H)
            return json.load(urllib.request.urlopen(r,timeout=70))["results"]["bindings"]
        except Exception as e: print(repr(e)[:100],file=sys.stderr); time.sleep(5*(i+1))
    return []
cls=["Q14350","Q1474493","Q184937","Q11578774","Q15416"]
out={}
base="SELECT ?s ?c ?u WHERE { ?s wdt:P31/wdt:P279* wd:%s . ?s wdt:%s ?u . ?s wdt:P17/wdt:P297 ?c . }"
for p in ("P856","P963"):
    r=q(base%("Q14350",p)); print(p,len(r)); out[p]=[(b["c"]["value"],b["u"]["value"]) for b in r]
r=q("SELECT ?c ?l WHERE { ?s wdt:P31/wdt:P279* wd:Q14350 . ?s wdt:P17/wdt:P297 ?c . ?s rdfs:label ?l . FILTER(LANG(?l) IN ('en','de','es','fr','pt','it','ru','ar','nl','pl')) }")
print('label',len(r)); out["l"]=sorted({(b["c"]["value"],b["l"]["value"]) for b in r})
json.dump(out,open("wikidata.json","w"),ensure_ascii=False)

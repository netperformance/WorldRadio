import json,gzip,sys,time,zlib,pickle,os
os.environ['OMP_NUM_THREADS']='1'
sys.path.insert(0,'.')
import numpy as np, sender_laender as L
from collections import Counter,defaultdict
from sklearn.feature_extraction.text import TfidfVectorizer
from sklearn.linear_model import LogisticRegression
from joblib import Parallel,delayed
W=json.load(gzip.open('../lauf/daten/webseiten.json.gz','rt'))
G=json.load(open('../lauf/daten/gesammelt.json'))['sender']
t0=time.time()
D={k:r for k,r in pickle.load(open('z2.pkl','rb'))[1].items()}
lab=defaultdict(Counter)
for k,s in G.items():
    if s['homepage'] in W and D[k][0] and D[k][1]>=.8: lab[s['homepage']][D[k][0]]+=1
dom={u:L.domain(L.hostname(h.get('ziel') or u)) for u,h in W.items()}
y={u:c.most_common(1)[0][0] for u,c in lab.items() if c.most_common(1)[0][1]>=.8*sum(c.values())}
def tok(u):
    h=W[u];t=list(h.get('w',()))
    if h.get('lang'): t+=['L:'+h['lang'][0]]*2+(['R:'+h['lang'][1]]*2 if h['lang'][1] else [])
    if h.get('og'): t+=['O:'+'-'.join(h['og'])]*2
    for x in h.get('tel',()):
        t+=[f'T:{x}','T:'+x[:2],'T:'+x[:1]]*2
    for x in h.get('adr',()): t+=['A:'+x.casefold()]*3
    return t
U=[u for u in W if len(W[u].get('w',()))+3*len(W[u].get('tel',()))>=6]
used=Counter();T=[]
for i,u in enumerate(U):
    if u in y:
        used[dom[u],y[u]]+=1
        if used[dom[u],y[u]]<=3:T.append(i)
v=TfidfVectorizer(analyzer=lambda x:x,min_df=4,max_df=.5,sublinear_tf=False,dtype=np.float32)
X=v.fit_transform([tok(u) for u in U]);T=np.array(T);Y=np.array([y[U[i]] for i in T])
F=4;fold=np.array([zlib.crc32(dom[u].encode())%F for u in U])
print(X.shape,len(T),time.time()-t0,flush=True)
n=Counter(Y);sw=np.array([n[c]**-.25 for c in Y]);sw/=sw.mean()
K=sorted(set(Y));ki={c:i for i,c in enumerate(K)};YI=np.array([ki[c] for c in Y])
def fit(f):
    m=np.where(fold[T]!=f)[0];Xm=X[T[m]];ym=YI[m];w=sw[m].astype(np.float32);rg=np.random.default_rng(f)
    B=np.zeros((X.shape[1],len(K)),np.float32);A=np.full(X.shape[1],1e-2,np.float32)
    b0=np.zeros(len(K),np.float32)
    lr,EP=float(sys.argv[1]),int(sys.argv[2])
    for ep in range(EP):
        o=rg.permutation(len(m));eta=lr*(1-ep/EP)
        for a in range(0,len(o),256):
            ix=o[a:a+256];x=Xm[ix];z=x@B+b0;z-=z.max(1,keepdims=True);p=np.exp(z);p/=p.sum(1,keepdims=True)
            p[np.arange(len(ix)),ym[ix]]-=1;p*=w[ix][:,None]
            r=np.unique(x.indices);g=x[:,r].T@p
            A[r]+=(g*g).sum(1);B[r]-=eta*g/np.sqrt(A[r])[:,None];b0-=.02*eta*p.mean(0)
    j=np.where(fold==f)[0];z=X[j]@B+b0;z-=z.max(1,keepdims=True);p=np.exp(z);p/=p.sum(1,keepdims=True)
    return j,np.array(K),p
R=Parallel(n_jobs=4,max_nbytes=None)(delayed(fit)(f) for f in range(F))
P={}
for j,cl,p in R:
    for a,q in zip(j,p):
        o=np.argsort(-q)[:6];P[U[a]]={str(cl[k]):round(float(q[k]),4) for k in o if q[k]>.002}
pickle.dump(P,open('seiten_p.pkl','wb'))
print('fertig',time.time()-t0)
ts=[(max(P[U[i]].values()),max(P[U[i]],key=P[U[i]].get)==y[U[i]],U[i]) for i in T]
print('gesamt',np.mean([a[1] for a in ts]))
for lo,hi in ((.99,1.1),(.95,.99),(.9,.95),(.8,.9),(.6,.8),(.4,.6),(0,.4)):
    q=[a[1] for a in ts if lo<=a[0]<hi];print(lo,len(q),round(np.mean(q),4) if q else '')
b=[(p,u,y[u],max(P[u],key=P[u].get)) for p,ok,u in ts if not ok];b.sort(reverse=True);print(len(b))
for x in b[:60]:print(x)

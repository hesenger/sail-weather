import collections,pickle,math,itertools,sys,statistics as st
from datetime import datetime,timezone
O,F,S,M=pickle.load(open("dense.pkl","rb"));cut=int(datetime(2026,12,12,tzinfo=timezone.utc).timestamp())
W="wind_speed_10m";G="wind_gusts_10m";R="precipitation"
def km(a,b):
  p,q,r,s=map(math.radians,(*S[a][1:],*S[b][1:]));return 12742*math.asin(math.sqrt(math.sin((r-p)/2)**2+math.cos(p)*math.cos(r)*math.sin((s-q)/2)**2))
m_=lambda x:st.mean(x) if x else float("nan")
def series(k,ms,v): 
  f=[F[k][m,v] for m in ms]; return {t:sum(x[t] for x in f)/len(f) for t in O[k] if all(t in x for x in f)}
SETS={"BR":[["ecmwf_ifs"],["ecmwf_ifs","ecmwf_aifs025_single","gem_global","gfs_global"],["ecmwf_ifs","gem_global","gfs_global"]],
"US":[["ecmwf_ifs"],["ncep_nbm_conus"],["ncep_nbm_conus","gfs_hrrr"],["ncep_nbm_conus","gfs_hrrr","ecmwf_aifs025_single"],["ecmwf_ifs","ncep_nbm_conus","gfs_hrrr"]],
"EU":[["ecmwf_ifs"],["ecmwf_ifs","meteofrance_arpege_europe"],["ecmwf_ifs","meteofrance_arpege_europe","icon_eu"],["ecmwf_ifs","meteofrance_arpege_europe","ecmwf_aifs025_single"],["ecmwf_ifs","meteofrance_arpege_europe","gfs_global"]]}
for g,sets in SETS.items():
  need={m for ms in sets for m in ms};ks=[k for k in F if S[k][0]==g and all(len(F[k][m,W])>800 for m in need)]
  if not ks: continue
  print("##",g,len(ks),"stations with every model, of",sum(S[k][0]==g for k in F))
  for ms in sets:
    e=[];ge=[];gb=[];hit=miss=fa=0
    for k in ks:
      w=series(k,ms,W);d=[abs(w[t]-O[k][t][0]) for t in w if t>=cut]
      if len(d)>100: e.append(m_(d))
      gm=[m for m in ms if len(F[k][m,G])>800]
      if gm:
        x=series(k,gm,G);d=[x[t]-O[k][t][1] for t in x if t>=cut and O[k][t][1]]
        if len(d)>5: ge.append(m_(list(map(abs,d))));gb.append(m_(d))
      rm=[m for m in ms if m!="ecmwf_aifs025_single" and len(F[k][m,R])>800]
      if rm:
        x=series(k,rm,R)
        for t in x:
          if t<cut: continue
          wet=any(c in O[k][t][3] for c in("RA","DZ","SN"));p=x[t]>=.2
          hit+=wet and p;miss+=wet and not p;fa+=p and not wet
    print(f"  wind {m_(e):.2f} (n{len(e)}) gust {m_(ge):.1f} bias {m_(gb):+.1f} (n{len(ge)}) rain CSI {hit/(hit+miss+fa+1e-9):.2f} detected {hit/(hit+miss+1e-9):.0%} false {fa/(hit+fa+1e-9):.0%} ","+".join(ms))
best={"BR":SETS["BR"][1],"US":SETS["US"][3],"EU":SETS["EU"][3]}
F={k:f for k,f in F.items() if all(len(f[m,W])>800 for m in best[S[k][0]])}
P={k:series(k,best[S[k][0]],W) for k in F};P={k:p for k,p in P.items() if sum(t<cut for t in p)>300 and sum(t>=cut for t in p)>100}
# Gust: only ECMWF as now, or following the wind of the blend. Hours with a reported gust.
cand=collections.defaultdict(list)
for k,p in P.items():
  i,ig=F[k]["ecmwf_ifs",W],F[k]["ecmwf_ifs",G];gm=[m for m in best[S[k][0]] if len(F[k][m,G])>800]
  if not gm: continue
  bg=series(k,gm,G)
  for t in p:
    o=O[k][t][1]
    if t<cut or not o or t not in i or t not in ig or t not in bg: continue
    for n,x in (("ecmwf",ig[t]),("ecmwf, at least the wind",max(ig[t],p[t])),("ecmwf + change of the wind",max(p[t],ig[t]+p[t]-i[t])),("ecmwf x change of the wind",max(p[t],ig[t]*min(2,p[t]/max(i[t],1)))),("mean of the models",max(p[t],bg[t])),("strongest model",max(p[t],*(F[k][m,G].get(t,0) for m in gm)))): cand[n].append(x-o)
for n,e in cand.items(): print(f"gust {n:28} MAE {m_(list(map(abs,e))):.2f} bias {m_(e):+.2f} n {len(e)}")
# Does the error grow when the models disagree?
sp=collections.defaultdict(list)
for k,p in P.items():
  f=[F[k][m,W] for m in best[S[k][0]]]
  for t in p:
    if t>=cut: x=[q[t] for q in f];sp[min(12,int(max(x)-min(x))//2*2)].append(abs(p[t]-O[k][t][0]))
print("spread of the models, kt: hours, mean error, error of 6 kt or more")
n=sum(map(len,sp.values()))
for b,e in sorted(sp.items()): print(f"  {b:2}+ {len(e)/n:5.1%} {m_(e):.2f} {sum(x>=6 for x in e)/len(e):.0%}")
C={}
for k,p in P.items():
  C[k]=[]
  for h in range(8):
    o=[];f=[]
    for t in p:
      if t<cut and t//10800%8==h:o.append(O[k][t][0]);f.append(p[t])
    n=len(o);C[k].append((sum(o)-sum(f))/(n+10))
def err(k,c,only=None):
  return m_([abs(max(0,P[k][t]+c[t//10800%8])-O[k][t][0]) for t in P[k] if t>=cut])
N={k:sorted((km(k,j),j) for j in P if j!=k and S[j][0]==S[k][0])[:12] for k in P}
print("at the station itself:",round(m_([err(k,[0]*8) for k in P]),2),"->",round(m_([err(k,C[k]) for k in P]),2))
print("LOO by distance to nearest station; L km, prior p")
for L in (10,20,30,50):
  for p in (.3,1):
    bk={}
    for k in P:
      ns=[x for x in N[k] if x[0]<4*L]
      w=[math.exp(-(d/L)) for d,_ in ns];c=[sum(a*C[j][h] for a,(_,j) in zip(w,ns))/(sum(w)+p) for h in range(8)]
      d0=N[k][0][0];b=("<10","10-20","20-35","35-60",">60")[sum(d0>=q for q in(10,20,35,60))];bk.setdefault(b,[]).append((err(k,[0]*8),err(k,c)))
    print(L,p,{b:(len(v),round(m_([x[0] for x in v]),2),round(m_([x[1] for x in v]),2)) for b,v in sorted(bk.items())})

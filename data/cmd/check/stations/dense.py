import sys,time,json,urllib.request,urllib.error,csv,io,math,pickle
from datetime import datetime,timezone,timedelta
from concurrent.futures import ThreadPoolExecutor
UA={"User-Agent":"weather-check/1.0"}
# One region per process. Saves what it has when the time is over.
REGION,END=sys.argv[1],time.time()+60*float(sys.argv[2])
def get(u,n=5,wait=90):
  for i in range(n):
    try: return urllib.request.urlopen(urllib.request.Request(u,headers=UA),timeout=wait).read().decode("utf8","replace")
    except Exception as e:
      if i==n-1 or "422" in str(e) or "400" in str(e): raise
      time.sleep(15 if "429" in str(e) else 3)
idx=json.loads(get("https://sailweather-data.simplestcode.io/v1/index.json"));T=set(idx["tiles"])
NET={"BR":["BR__ASOS"],"US":[s+"_ASOS" for s in "FL MA RI CT NY NJ CA WA MD VA TX".split()],"EU":[c+"__ASOS" for c in "PT ES FR GB NL DK IT GR IE HR SE NO DE BE".split()]}
NET={REGION:NET[REGION]};S={}
for g,ns in NET.items():
  for n in ns:
    try: j=json.loads(get(f"https://mesonet.agron.iastate.edu/geojson/network.py?network={n}"))
    except Exception as e: print(n,e);continue
    for f in j["features"]:
      p=f["properties"];lo,la=f["geometry"]["coordinates"]
      if f"{math.floor(la/2)*2:+03d}{math.floor(lo/2)*2:+04d}" in T and not p.get("archive_end"): S[f["id"] if "id" in f else p["sid"]]=(g,la,lo)
print({g:sum(v[0]==g for v in S.values()) for g in NET},flush=True)
# at most 110 per region, evenly taken
K=[]
for g in NET:
  k=sorted(s for s in S if S[s][0]==g);n=max(1,math.ceil(len(k)/70));K+=k[::n] if g!="US" else k[::n]
E=datetime(2026,12,26,tzinfo=timezone.utc);B=E-timedelta(days=42);O={}
for i in range(0,len(K),20):
  try: txt=get("https://mesonet.agron.iastate.edu/cgi-bin/request/asos.py?"+"&".join("station="+k for k in K[i:i+20])+f"&data=sknt&data=gust&data=p01m&data=wxcodes&year1={B.year}&month1={B.month}&day1={B.day}&year2={E.year}&month2={E.month}&day2={E.day}&tz=Etc/UTC&format=onlycomma&missing=M&trace=0.0001&report_type=3&report_type=4")
  except Exception as e: print("obs",i,e,flush=True);bad=globals().get("bad",0)+1
  else: bad=0
  if bad>2: raise SystemExit("stop: observations refused")
  if bad: continue
  for r in csv.DictReader(io.StringIO(txt)):
    if r["sknt"]=="M": continue
    t=int(datetime.strptime(r["valid"],"%Y-%m-%d %H:%M").replace(tzinfo=timezone.utc).timestamp());h=(t+1800)//3600*3600
    if abs(t-h)<=600: O.setdefault(r["station"],{})[h]=(float(r["sknt"]),None if r["gust"]=="M" else float(r["gust"]),None if r["p01m"]=="M" else float(r["p01m"]),r["wxcodes"])
  time.sleep(1)
O={k:v for k,v in O.items() if len(v)>500};print("obs",len(O),flush=True)
M={"BR":["ecmwf_ifs","ecmwf_aifs025_single","gem_global","gfs_global"],"US":["ecmwf_ifs","ncep_nbm_conus","gfs_hrrr","ecmwf_aifs025_single"],"EU":["ecmwf_ifs","meteofrance_arpege_europe","icon_eu","ecmwf_aifs025_single","gfs_global","knmi_harmonie_arome_europe","dmi_harmonie_arome_europe"]}
V=["wind_speed_10m","wind_gusts_10m","precipitation"];F={}
import collections
slow=collections.Counter();ok=collections.Counter()
def mod(k):
  g,la,lo=S[k];out={(m,v):{} for m in M[g] for v in V}
  for m in M[g]:
    # A model that never answers must not hold the others.
    if time.time()>END or (slow[m]>=6 and ok[m]==0): continue
    time.sleep(.3)
    try: r=json.loads(get(f"https://previous-runs-api.open-meteo.com/v1/forecast?latitude={la}&longitude={lo}&models={m}&hourly={','.join(v+'_previous_day1' for v in V)}&wind_speed_unit=kn&timeformat=unixtime&start_date={B:%Y-%m-%d}&end_date={E-timedelta(days=1):%Y-%m-%d}",2,45))["hourly"]
    except Exception as e: slow[m]+=1;print(k,m,str(e)[:60],flush=True);continue
    ok[m]+=1
    for v in V: out[m,v]={t:x for t,x in zip(r["time"],r.get(f"{v}_previous_day1",r.get(f"{v}_previous_day1_{m}",[]))) if x is not None}
  return k,out
t0=time.time()
with ThreadPoolExecutor(3) as x:
  for n,(k,v) in enumerate(x.map(mod,O),1):
    if any(v.values()): F[k]=v
    if n%10==0: print(n,"stations",round(time.time()-t0),"s",dict(ok),flush=True);pickle.dump((O,F,S,M),open("dense.pkl","wb"))
pickle.dump((O,F,S,M),open("dense.pkl","wb"));print("done",len(F))

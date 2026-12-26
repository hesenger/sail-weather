import json,urllib.request,time,pickle,math,os
from datetime import datetime,timezone,timedelta
from concurrent.futures import ThreadPoolExecutor
while not os.path.exists("dense.pkl"): time.sleep(5)
time.sleep(3);O,F,S,M=pickle.load(open("dense.pkl","rb"));UA={"User-Agent":"weather-check/1.0"}
def get(u):
  for i in range(4):
    try: return urllib.request.urlopen(urllib.request.Request(u,headers=UA),timeout=45).read().decode("utf8","replace")
    except Exception as e:
      if i==3 or "404" in str(e): raise
      time.sleep(15 if "429" in str(e) else 2)
idx=set(json.loads(get("https://sailweather-data.simplestcode.io/v1/index.json"))["tiles"])
def km(p,q,r,s):
  p,q,r,s=map(math.radians,(p,q,r,s));return 12742*math.asin(math.sqrt(math.sin((r-p)/2)**2+math.cos(p)*math.cos(r)*math.sin((s-q)/2)**2))
A=[v[1:] for k,v in S.items() if k in F];st=[];cnt={"US":0,"BR":0,"EU":0}
for l in get("https://www.ndbc.noaa.gov/data/latest_obs/latest_obs.txt").splitlines()[2:]:
  f=l.split();la,lo=float(f[1]),float(f[2])
  if f"{math.floor(la/2)*2:+03d}{math.floor(lo/2)*2:+04d}" in idx and f[9]!="MM":
    cnt["EU" if lo>-20 else "BR" if la<10 else "US"]+=1
    if min(km(la,lo,*a) for a in A)<40: st.append((f[0],la,lo))
print("NDBC wind stations in area",cnt,"near dense",len(st),flush=True);st=st[::max(1,len(st)//90)]
def obs(b):
  o={}
  try:
    for l in get(f"https://www.ndbc.noaa.gov/data/realtime2/{b[0]}.txt").splitlines()[2:]:
      f=l.split();t=int(datetime(*map(int,f[:5]),tzinfo=timezone.utc).timestamp());h=(t+1800)//3600*3600
      if f[6]!="MM" and abs(t-h)<=600: o[h]=(float(f[6])*1.943844,None if f[7]=="MM" else float(f[7])*1.943844,None,"")
  except Exception: pass
  return o
with ThreadPoolExecutor(4) as x: Q={b[0]:(b,o) for b,o in zip(st,x.map(obs,st)) if len(o)>500}
E=datetime(2026,12,26,tzinfo=timezone.utc);B=E-timedelta(days=42);R={}
for k,(b,o) in Q.items():
  g="EU" if b[2]>-20 else "BR" if b[1]<10 else "US";V=("wind_speed_10m","wind_gusts_10m")
  try: r=json.loads(get(f"https://previous-runs-api.open-meteo.com/v1/forecast?latitude={b[1]}&longitude={b[2]}&models={','.join(M[g])}&hourly={','.join(v+'_previous_day1' for v in V)}&wind_speed_unit=kn&timeformat=unixtime&start_date={B:%Y-%m-%d}&end_date={E-timedelta(days=1):%Y-%m-%d}"))["hourly"]
  except Exception as e: print(k,str(e)[:60]);continue
  R[k]=(g,b[1],b[2],o,{(m,v):{t:x for t,x in zip(r["time"],r.get(f"{v}_previous_day1_{m}",[])) if x is not None} for m in M[g] for v in V});time.sleep(.3)
pickle.dump(R,open("sea.pkl","wb"));print("sea done",len(R))

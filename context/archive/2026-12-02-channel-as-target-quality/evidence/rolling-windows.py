"""7-day Warsaw windows of the channel-as-target measure from prod-channel-target-2026-12-03.csv (S-60).
Run: python3 -I rolling-windows.py (from this directory). 2026-12-03 is a partial day and is left out."""
import csv, datetime as dt, os
here=os.path.dirname(os.path.abspath(__file__))
rows=list(csv.DictReader(open(os.path.join(here,'prod-channel-target-2026-12-03.csv'))))
data={}
for r in rows: data[(r['day'].strip(),r['source'])]=(int(r['targets']),int(r['viol']),int(r['posts_with_targets']),int(r['posts_with_viol']))
d0=dt.date(2026,10,9); d1=dt.date(2026,12,2)  # 12-03 incomplete
for src,start in (('wykop',dt.date(2026,10,9)),('reddit',dt.date(2026,11,1))):
  wins=[]
  d=start+dt.timedelta(6)
  while d<=d1:
    T=V=P=PV=0
    for i in range(7):
      x=data.get(((d-dt.timedelta(i)).isoformat(),src),(0,0,0,0)); T+=x[0];V+=x[1];P+=x[2];PV+=x[3]
    wins.append((d,T,V,P,PV)); d+=dt.timedelta(1)
  ok=[w for w in wins if w[1]>=500]
  sh=[100*w[2]/w[1] for w in ok]
  print(src,'windows',len(wins),'>=500:',len(ok),'T range',min(w[1] for w in wins),max(w[1] for w in wins),
        'share min/max %.3f/%.3f'%(min(sh),max(sh)),'posts-share max %.3f'%max(100*w[4]/w[3] for w in ok))
  for t in (0.5,1,2):
    above=[w for w in ok if w[2]*100>t*w[1]]
    # crossings: above today, prev window not above (approx prev day window)
    prev=None; cr=[]
    for w in wins:
      a = w[1]>=500 and w[2]*100>t*w[1]
      if a and not prev: cr.append(w[0].isoformat())
      prev=a
    print('  t=%s%%: windows above %d, crossings %s'%(t,len(above),cr))
  top=sorted(ok,key=lambda w:-w[2]/w[1])[:3]
  print('  top windows',[(w[0].isoformat(),w[1],w[2],'%.2f%%'%(100*w[2]/w[1])) for w in top])
  tot=[sum(data[k][i] for k in data if k[1]==src and k[0]<='2026-12-02') for i in range(4)]
  print('  totals to 12-02 targets %d viol %d (%.3f%%) posts_w_t %d posts_viol %d'%(tot[0],tot[1],100*tot[1]/tot[0],tot[2],tot[3]))

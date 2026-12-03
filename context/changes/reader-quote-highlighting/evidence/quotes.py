import json,glob,os,sys,re,collections,difflib
R=os.path.abspath(os.path.join(os.path.dirname(os.path.abspath(__file__)),'../../../..'))
FX=R+'/szczur-radar-api/src/test/resources/fixtures'
SP=os.path.dirname(os.path.abspath(__file__))

def is_ws(c):
    o=ord(c)
    return (0x9<=o<=0xD) or (0x1C<=o<=0x1F) or o in (0x20,0x85,0xA0,0x1680,0x2028,0x2029,0x202F,0x205F,0x3000) or (0x2000<=o<=0x200A)
def norm(s):
    out=[];pend=False
    for c in s:
        if is_ws(c): pend=True; continue
        if pend and out: out.append(' ')
        pend=False; out.append(c)
    return ''.join(out)
def norm_map(s):
    """normalized string + map norm index -> original index (code points)"""
    out=[];m=[];pend=False;pidx=None
    for i,c in enumerate(s):
        if is_ws(c):
            if not pend: pidx=i
            pend=True; continue
        if pend and out: out.append(' '); m.append(pidx)
        pend=False; out.append(c); m.append(i)
    return ''.join(out),m
def u16(s,i): return len(s[:i].encode('utf-16-le'))//2
def find_all(h,n):
    r=[];i=h.find(n)
    while i!=-1: r.append(i); i=h.find(n,i+1)
    return r
def nonbmp(s): return any(ord(c)>0xFFFF for c in s)

# ---------- load assessments: (group, file, fields{title,body}, output|None, status)
recs=[]   # dict(group,file,title,body,out,status)
gold={p['post_id']:p['input']['item'] for p in json.load(open(FX+'/assessor/gold/posts.json'))}
for p in json.load(open(FX+'/assessor/real_posts.json')): gold.setdefault(p['id'],p['input']['item'])
promptv=collections.defaultdict(collections.Counter); missing_post=[]
for f in sorted(glob.glob(FX+'/llm/recordings/*/*.json')):
    d=json.load(open(f)); model=f.split('/')[-2]; g='rec:'+model
    promptv[g][d['promptVersion']]+=1
    if d['status']!='ok':
        recs.append(dict(group=g,file=os.path.basename(f),status=d['status'],out=None)); continue
    it=gold.get(d['post_id'])
    if it is None: missing_post.append(f); continue
    recs.append(dict(group=g,file=os.path.basename(f),title=it['title'],body=it['body'],out=json.loads(d['rawText']),status='ok'))
# scenario days
wk={}
for fn in ('search-entries-page','search-links-page'):
    for e in json.load(open(f'{FX}/wykop/{fn}.json'))['data']: wk[(('entry' if 'entries' in fn else 'link'),str(e['id']))]=e
rd={}
for fn in ('inwestowanie','stocks'):
    for e in json.load(open(f'{FX}/reddit/search-posts-{fn}.json'))['data']: rd[e['id']]=e
def nul(s): return None if s is None else s.replace('\x00','')
def tn(s):
    s=nul(s); return None if s is None or norm(s)=='' else s
for f in sorted(glob.glob(FX+'/llm/scenario-days/*.json')):
    b=os.path.basename(f)[:-5]; d=json.load(open(f)); out=json.loads(d['choices'][0]['message']['content'])
    if b.startswith('wykop-entry-'):
        e=wk[('entry',b.split('-')[-1])]; t=None; bd=tn(e['content']); g='scenario:wykop-entry'
    elif b.startswith('wykop-link-'):
        e=wk[('link',b.split('-')[-1])]; t=tn(e['title']); bd=tn(e['description']); g='scenario:wykop-link'
    else:
        e=rd[b[7:]]; t=tn(e['title']); bd=tn(e['selftext']); g='scenario:reddit'
    recs.append(dict(group=g,file=b+'.json',title=t,body=bd,out=out,status='ok'))
# web contract
def walk_posts(o,fn):
    if isinstance(o,dict):
        if 'assessment' in o and 'body' in o and o['assessment'] and 'output' in o['assessment']:
            recs.append(dict(group='web:contract',file=fn,title=o['title'],body=o['body'],out=o['assessment']['output'],status='ok'))
        for v in o.values(): walk_posts(v,fn)
    elif isinstance(o,list):
        for v in o: walk_posts(v,fn)
for f in sorted(glob.glob(R+'/szczur-radar-web/src/contract/*.json')):
    walk_posts(json.load(open(f)),os.path.basename(f))
mf=json.loads(__import__('subprocess').run(['node',SP+'/extract_mock.js',R+'/szczur-radar-web/dev/mock-api.js'],capture_output=True,text=True,check=True).stdout)
for k,a in enumerate(mf['feedAssessments']):
    if a is None: continue
    t=mf['feedTexts'][k]
    recs.append(dict(group='web:mock-api feed',file=f'variant{k}',title=t['title'],body=t['body'],out=a,status='ok'))

# ---------- analysis
C=collections.defaultdict(collections.Counter)   # group -> counter
EX=collections.defaultdict(list)
NOTFOUND=[];MULT=[];OVER=[];ANCHOR_IN_EV=[];CASE=[];DIFFDETAIL=[]
pos_pass=collections.Counter(); pos_fail=[]
NONBMP=[]; DOCS=collections.Counter()
def diffkind(q,field):
    k=[]
    if q!=q.strip(): k.append('lead/trail ws in quote')
    if '\n' in q: k.append('newline in quote')
    if '\xa0' in q or '\xa0' in field: k.append('NBSP')
    if '  ' in q: k.append('double space in quote')
    if re.search(r'[\t\r -  　\x85]',q): k.append('other ws char in quote')
    return k
for r in recs:
    g=r['group']; c=C[g]
    if r['out'] is None:
        c['recordings_not_ok']+=1; c['recordings_not_ok:'+r['status']]+=1; continue
    c['assessments_ok']+=1
    out=r['out']; fields={'title':r['title'],'body':r['body']}
    nf={k:(norm(v) if v is not None else None) for k,v in fields.items()}
    maps={k:(norm_map(v) if v is not None else None) for k,v in fields.items()}
    claims={cl['id']:cl for cl in out['claims']}
    ranges=[]   # (kind,label,field,start,end)
    for t in out['targets']:
        if not t['stance']['claim_ids']: c['targets_without_claims']+=1
    c['targets']+=len(out['targets'])
    for cl in out['claims']:
        if not cl['target_ids']: c['general_claims']+=1
    c['claims']+=len(out['claims'])
    items=[('anchor',t['id'],t['anchor']) for t in out['targets']]+[('evidence',cl['id'],cl['evidence']) for cl in out['claims']]
    for kind,lab,qo in items:
        DOCS[qo['document']]+=1
        fld=qo['field']; q=qo['quote']; k=kind
        c[k+':total']+=1; c[k+':field='+fld]+=1
        raw=fields.get(fld) or ''
        nq=norm(q); nfld=nf[fld] or ''
        nbm=nonbmp(raw)
        if q in raw and raw!='': cat='a'
        elif nq and nq in nfld: cat='b'
        else:
            other='body' if fld=='title' else 'title'
            if nf[other] and nq and nq in nf[other]: cat='d'
            else: cat='c'
        c[k+':'+cat]+=1
        if cat=='b':
            dk=diffkind(q,raw) or ['(differs, other)']
            for x in dk: c['b-reason:'+x]+=1
            DIFFDETAIL.append((g,r['file'],kind,lab,fld,q,dk))
        if cat in 'cd':
            guess=[]
            if nq.lower() in nfld.lower(): guess.append('case')
            if '…' in q or '...' in q:
                parts=[p.strip() for p in re.split(r'…|\.\.\.',q) if p.strip()]
                guess.append('ellipsis; parts found=%s'%[norm(p) in nfld for p in parts])
            if cat=='d': guess.append('wrong field (found in %s)'%('body' if fld=='title' else 'title'))
            if not guess and nfld:
                sm=difflib.SequenceMatcher(None,nfld,nq,autojunk=False); m=sm.find_longest_match(0,len(nfld),0,len(nq))
                guess.append('closest: matched %d/%d chars; field around: %r'%(m.size,len(nq),nfld[max(0,m.a-m.b):m.a-m.b+len(nq)+10]))
            NOTFOUND.append((g,r['file'],kind,lab,fld,q,cat,guess))
            if 'case' in guess: CASE.append((g,r['file'],q))
            continue
        # found (a or b)
        occ=find_all(nfld,nq); c[k+':occ>1']+= (len(occ)>1)
        if len(occ)>1: MULT.append((g,r['file'],kind,lab,fld,nq,len(occ)))
        cf=find_all(nfld.lower(),nq.lower())
        if len(cf)>len(occ): c[k+':casefold_adds_occurrences']+=1; EX['cf_more'].append((g,r['file'],nq,len(occ),len(cf)))
        if cf and cf[0]!=occ[0]: c[k+':casefold_changes_first_occ']+=1; EX['cf_first'].append((g,r['file'],nq))
        # position mapping prototype
        i=occ[0]; nfs,mp=maps[fld]
        s=mp[i]; e=mp[i+len(nq)-1]+1
        ok = norm(raw[s:e])==nq
        pos_pass[g+('|ok' if ok else '|FAIL')]+=1
        if not ok: pos_fail.append((g,r['file'],q))
        if nbm: c['quotes_in_field_with_nonBMP']+=1; NONBMP.append((g,r['file'],lab,fld,q,u16(raw,s),u16(raw,e),s,e))
        ranges.append(dict(kind=kind,label=lab,field=fld,s=i,e=i+len(nq),nq=nq))
    # overlaps within assessment
    for x in range(len(ranges)):
        for y in range(x+1,len(ranges)):
            A,B=ranges[x],ranges[y]
            if A['field']!=B['field']: continue
            if A['e']<=B['s'] or B['e']<=A['s']: continue
            pair='-'.join(sorted([A['kind'],B['kind']]))
            if (A['s'],A['e'])==(B['s'],B['e']): rel='identical'
            elif A['s']<=B['s'] and B['e']<=A['e']: rel='nested'
            elif B['s']<=A['s'] and A['e']<=B['e']: rel='nested'
            else: rel='partial'
            c['overlap:%s:%s'%(pair,rel)]+=1; c['overlap:total']+=1
            OVER.append((g,r['file'],pair,rel,A['label'],A['nq'],B['label'],B['nq']))
    # anchors in own claim evidence
    for t in out['targets']:
        a=t['anchor']; na=norm(a['quote'])
        cls=[cl for cl in out['claims'] if t['id'] in cl['target_ids']]
        if not cls: continue
        c['anchor_with_claims']+=1
        inside_text=[cl['id'] for cl in cls if cl['evidence']['field']==a['field'] and na in norm(cl['evidence']['quote'])]
        if inside_text: c['anchor_text_in_own_claim_evidence']+=1; ANCHOR_IN_EV.append((g,r['file'],t['id'],na,inside_text))
        allev=[cl['id'] for cl in out['claims'] if cl['evidence']['field']==a['field'] and na in norm(cl['evidence']['quote'])]
        if allev: c['anchor_text_in_any_claim_evidence']+=1


# ---------- extras
EXTRA=collections.Counter(); EXL=[]
for r in recs:
    if r['out'] is None: continue
    out=r['out']; f={'title':r['title'],'body':r['body']}; nf={k:(norm(v) if v else '') for k,v in f.items()}
    cl_by_t=collections.defaultdict(list)
    for cl in out['claims']:
        for t in cl['target_ids']: cl_by_t[t].append(cl)
    for t in out['targets']:
        a=t['anchor']; na=norm(a['quote']); fld=a['field']
        if na not in nf[fld]: continue
        occ=find_all(nf[fld],na); 
        evr=[]
        for cl in cl_by_t[t['id']]:
            e=cl['evidence']
            if e['field']!=fld: continue
            ne=norm(e['quote']); i=nf[fld].find(ne)
            if i>=0: evr.append((i,i+len(ne)))
        EXTRA['anchors_found']+=1
        if len(occ)>1:
            EXTRA['multi_anchors']+=1
            if not cl_by_t[t['id']]: EXTRA['multi_anchor_no_claims']+=1
            else:
                first_in=any(s<=occ[0] and occ[0]+len(na)<=e for s,e in evr)
                any_in=[o for o in occ if any(s<=o and o+len(na)<=e for s,e in evr)]
                if first_in: EXTRA['multi_anchor_first_occ_inside_own_evidence']+=1
                elif any_in: EXTRA['multi_anchor_first_occ_NOT_inside_but_another_is']+=1; EXL.append((r['group'],r['file'],t['id'],na,len(occ),occ,evr))
                elif evr: EXTRA['multi_anchor_no_occ_inside_evidence_range']+=1
                else: EXTRA['multi_anchor_claims_other_field']+=1
        else:
            if cl_by_t[t['id']]:
                if any(s<=occ[0] and occ[0]+len(na)<=e for s,e in evr): EXTRA['single_anchor_inside_own_evidence']+=1
                else: EXTRA['single_anchor_outside_own_evidence']+=1
# ---------- report
def pct(a,b): return '%.1f%%'%(100*a/b) if b else '-'
print('RECORDS',len(recs),'groups',sorted(C))
print('prompt versions',{k:dict(v) for k,v in promptv.items()}); print('recordings w/o post',missing_post)
print('document values',dict(DOCS))
print()
groups=sorted(C)
def table(kind):
    print(f'== {kind}s: group | total | a exact | b norm-only | c not found | d other field')
    T=collections.Counter()
    for g in groups:
        c=C[g]; n=c[kind+':total']
        if not n: continue
        print(f'{g:28s} {n:5d} {c[kind+":a"]:5d} {c[kind+":b"]:4d} {c[kind+":c"]:4d} {c[kind+":d"]:4d}   a={pct(c[kind+":a"],n)} b={pct(c[kind+":b"],n)} c={pct(c[kind+":c"],n)} d={pct(c[kind+":d"],n)}')
        for x in 'abcd': T[x]+=c[kind+':'+x]
        T['n']+=n
    n=T['n']; print(f'{"TOTAL":28s} {n:5d} {T["a"]:5d} {T["b"]:4d} {T["c"]:4d} {T["d"]:4d}   a={pct(T["a"],n)} b={pct(T["b"],n)} c={pct(T["c"],n)} d={pct(T["d"],n)}')
table('anchor'); print(); table('evidence'); print()
print('== per group other counters')
keys=['assessments_ok','recordings_not_ok','targets','targets_without_claims','claims','general_claims','anchor:field=title','anchor:field=body','evidence:field=title','evidence:field=body','anchor:occ>1','evidence:occ>1','anchor_with_claims','anchor_text_in_own_claim_evidence','anchor_text_in_any_claim_evidence','overlap:total','quotes_in_field_with_nonBMP']
print('group |',' | '.join(keys))
tot=collections.Counter()
for g in groups:
    print(g,[C[g][k] for k in keys])
    for k in keys: tot[k]+=C[g][k]
print('TOTAL',[tot[k] for k in keys])
print('not-ok statuses',{g:{k:v for k,v in C[g].items() if k.startswith('recordings_not_ok:')} for g in groups if C[g]['recordings_not_ok']})
print('\n== b reasons'); 
br=collections.Counter()
for g in groups:
    for k,v in C[g].items():
        if k.startswith('b-reason:'): br[k]+=v
print(dict(br))
for d in DIFFDETAIL[:40]: print('B',d)
print('\n== overlap kinds')
ov=collections.Counter()
for g in groups:
    for k,v in C[g].items():
        if k.startswith('overlap:') and k!='overlap:total': ov[k]+=v
print(dict(ov))
print('\n== NOT FOUND (c/d) count',len(NOTFOUND))
for n in NOTFOUND: print(n)
print('\n== casefold rescues',CASE)
print('casefold adds occurrences / changes first occ:',len(EX['cf_more']),len(EX['cf_first'])); print(EX['cf_more'][:10]); print(EX['cf_first'][:10])
print('\n== multiplicity',len(MULT))
for m in MULT[:60]: print(m)
print('\n== anchor text inside own claim evidence',len(ANCHOR_IN_EV))
for m in ANCHOR_IN_EV[:15]: print(m)
print('\n== overlaps',len(OVER))
oc=collections.Counter((o[2],o[3]) for o in OVER); print(dict(oc))
seen=collections.Counter()
for o in OVER:
    if seen[(o[2],o[3])]<4: seen[(o[2],o[3])]+=1; print(o)
print('\n== position mapping',dict(pos_pass),'failures',pos_fail)
print('\n== non-BMP fields with quotes',len(NONBMP))
for n in NONBMP[:20]: print(n)
# non-BMP overall fields
nb=[(r['group'],r['file']) for r in recs if r['out'] is not None and any(r.get(k) and nonbmp(r[k]) for k in('title','body'))]
print('assessments whose title/body contain non-BMP chars:',len(nb),nb[:20])

print('\n== EXTRA',dict(EXTRA))
for x in EXL[:20]: print(x)
for g in ('scenario:reddit',):
    pass
print('\n== nonBMP offset diffs: quotes where UTF-16 start!=cp start or length differs:',sum(1 for n in NONBMP if n[5]!=n[7] or (n[6]-n[5])!=(n[8]-n[7])),'of',len(NONBMP))
print([ (n[0],n[1],n[2]) for n in NONBMP if n[5]!=n[7] or (n[6]-n[5])!=(n[8]-n[7])][:40])
print('distinct assessments w/ nonBMP:',len(nb))

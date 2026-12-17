import re,sys
H='/private/tmp/claude-501/s/863729892937/scratchpad/hold'
src=open(H+'/routes.sql').read().split('\n')
name=sys.argv[1]
out=[]
i=0
blocks=[]
cur=None
for line in src:
    if line.startswith('-- r'): cur={'title':line}; blocks.append(cur)
    elif line.startswith('PREPARE'): cur['prep']=line
    elif line.startswith('-- EXECUTE'): cur['exe']=line
    elif line.startswith('-- values'): cur['pat']=line.split('=',1)[1]
SUBQ="t.post_id IN (SELECT p.id FROM posts p WHERE "
for b in blocks:
    prep,exe,pat=b['prep'],b['exe'],b['pat']
    m=re.match(r'PREPARE (\w+) \((.*?)\) AS (.*);$',prep); r,types,sql=m.groups()
    em=re.match(r'-- EXECUTE (\w+) \((.*)\);$',exe); args=em.group(2)
    words_start=sql.index(SUBQ)+len(SUBQ)
    words_end=sql.index(") GROUP BY t.post_id")
    words=sql[words_start:words_end]
    if name=='A':  # Fix A: trigram LIKE in the subquery
        if pat=='null': continue
        sql=sql.replace(SUBQ, SUBQ+"p.search_text LIKE search_fold(CAST($36 AS text)) ESCAPE '!' AND ")
        types+=', varchar'; args+=", '%s'"%pat
    elif name=='B':  # EXISTS instead of IN
        sql=sql[:words_start-len(SUBQ)]+"EXISTS (SELECT 1 FROM posts p WHERE p.id = t.post_id AND "+words+")"+sql[words_end+1:] if False else sql.replace(SUBQ+words+")", "EXISTS (SELECT 1 FROM posts p WHERE p.id = t.post_id AND "+words+")")
    elif name=='C':  # LATERAL fence: texts only of the matching targets' posts
        sql=sql.replace(" AND "+SUBQ+words+")", " AND EXISTS (SELECT 1 FROM posts p WHERE p.id = t.post_id AND "+words+" OFFSET 0)")
    elif name=='D':  # posts by trigram index in a materialized CTE, then targets
        if pat=='null': continue
        sql=sql.replace(SUBQ+words+")", "t.post_id IN (SELECT id FROM searched)")
        sql=sql.replace("WITH matching AS MATERIALIZED (", "WITH searched AS MATERIALIZED (SELECT p.id FROM posts p WHERE p.search_text LIKE search_fold(CAST($36 AS text)) ESCAPE '!' AND "+words+"), matching AS MATERIALIZED (",1)
        types+=', varchar'; args+=", '%s'"%pat
    elif name in ('E','F'):  # E: the posts of the matching targets, each once, then their texts through a fenced LATERAL; F: the same, the posts in a materialized CTE
        sub=sql[sql.index("SELECT t.post_id AS id"):words_end+1+len(" GROUP BY t.post_id, t.published_at")]
        targets=sub.replace(" AND "+SUBQ+words+")","").replace("SELECT t.post_id AS id, t.published_at, true AS investment","SELECT t.post_id, t.published_at")
        lateral="CROSS JOIN LATERAL (SELECT 1 FROM posts p WHERE p.id = t.post_id AND "+words+" OFFSET 0) found"
        if name=='E':
            sql=sql.replace(sub,"SELECT t.post_id AS id, t.published_at, true AS investment FROM ("+targets+") t "+lateral)
        else:
            sql=sql.replace(sub,"SELECT t.post_id AS id, t.published_at, true AS investment FROM targeted t "+lateral)
            sql=sql.replace("WITH matching","WITH targeted AS MATERIALIZED ("+targets+"), matching",1)
    out.append(b['title']); out.append('PREPARE %s (%s) AS %s;'%(r,types,sql)); out.append('-- EXECUTE %s (%s);'%(r,args)); out.append('')
open(H+'/variant-%s.sql'%name,'w').write('\n'.join(out))

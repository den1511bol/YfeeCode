import os, re, json, random
B=os.path.expanduser("~/workspace/yfeecode-work/app/src/main/java/dev/yfeeeee/yfeecode")

# --- Kotlin tokenizer: strings (incl triple), idents, numbers, punct; skip comments
def tokenize(src):
    toks=[]; i=0; n=len(src)
    while i<n:
        c=src[i]
        if c.isspace(): i+=1; continue
        if src.startswith('//',i):
            j=src.find('\n',i); i=n if j<0 else j; continue
        if src.startswith('/*',i):
            j=src.find('*/',i); i=n if j<0 else j+2; continue
        if src.startswith('"""',i):
            j=src.find('"""',i+3); toks.append(('str',src[i+3:j])); i=j+3; continue
        if c=='"':
            j=i+1; out=[]
            while j<n:
                ch=src[j]
                if ch=='\\':
                    e=src[j+1]
                    mp={'n':'\n','t':'\t','r':'\r','"':'"','\\':'\\','$':'$',"'":"'",'b':'\b'}
                    if e=='u': out.append(chr(int(src[j+2:j+6],16))); j+=6
                    else: out.append(mp.get(e,e)); j+=2
                elif ch=='"': break
                else: out.append(ch); j+=1
            toks.append(('str',''.join(out))); i=j+1; continue
        if c.isalpha() or c=='_':
            j=i
            while j<n and (src[j].isalnum() or src[j]=='_'): j+=1
            toks.append(('id',src[i:j])); i=j; continue
        if c.isdigit():
            j=i
            while j<n and (src[j].isalnum() or src[j]=='.'): j+=1
            toks.append(('num',src[i:j])); i=j; continue
        toks.append(('punct',c)); i+=1
    return toks

class P:
    def __init__(s,toks): s.t=toks; s.i=0
    def peek(s,k=0): return s.t[s.i+k] if s.i+k<len(s.t) else (None,None)
    def next(s):
        v=s.peek(); s.i+=1; return v
    def expect(s,val):
        t,v=s.next()
        if v!=val: raise ValueError(f"expected {val} got {v} at {s.i}")
    def parse_value(s):
        t,v=s.peek()
        if t=='str':
            s.next()
            while s.peek()[1]=='.':
                s.next(); m=s.next()[1]
                if s.peek()[1]=='(':
                    s.next(); a=[]
                    while s.peek()[1]!=')':
                        a.append(s.parse_value())
                        if s.peek()[1]==',': s.next()
                        else: break
                    s.expect(')')
                    if m=='replace' and len(a)==2: v=v.replace(a[0],a[1])
            return v
        if t=='num': s.next(); return float(v.rstrip('fFL')) if '.' in v else int(v.rstrip('L'))
        if t=='id':
            # call or dotted or bool/null
            name=s.next()[1]
            while s.peek()[1]=='.':
                s.next(); name+='.'+s.next()[1]
            if s.peek()[1]=='(':
                s.next(); args=[]; kwargs={}
                while s.peek()[1]!=')':
                    if s.peek()[0]=='id' and s.peek(1)[1]=='=':
                        k=s.next()[1]; s.next(); kwargs[k]=s.parse_value()
                    else: args.append(s.parse_value())
                    if s.peek()[1]==',': s.next()
                    else: break
                s.expect(')')
                # chained .copy(...) etc
                while s.peek()[1]=='.':
                    s.next(); m=s.next()[1]
                    if s.peek()[1]=='(':
                        s.next(); a2=[]; k2={}
                        while s.peek()[1]!=')':
                            if s.peek()[0]=='id' and s.peek(1)[1]=='=':
                                kk=s.next()[1]; s.next(); k2[kk]=s.parse_value()
                            else: a2.append(s.parse_value())
                            if s.peek()[1]==',': s.next()
                            else: break
                        s.expect(')')
                        return ('chain',name,args,kwargs,m,a2,k2)
                return ('call',name,args,kwargs)
            if name=='true': return True
            if name=='false': return False
            if name=='null': return None
            return ('ref',name)
        if v=='-': s.next(); return -s.parse_value()
        raise ValueError(f"unexpected {t} {v} at {s.i}")

def find_calls(src, names):
    toks=tokenize(src); out=[]
    for idx,(t,v) in enumerate(toks):
        if t=='id' and v in names and idx+1<len(toks) and toks[idx+1][1]=='(':
            # skip fun declarations
            if idx>0 and toks[idx-1][1]=='fun': continue
            p=P(toks); p.i=idx
            try: out.append(p.parse_value())
            except Exception as e: print("parse fail",v,e)
    return out

def ex_conv(c):
    if not (isinstance(c,tuple) and c[0] in ('call','chain')): return None
    name,args,kw=c[1],c[2],c[3]
    explain=kw.get('explain','')
    if name=='choice':
        opts=[args[1]]+args[2:]
        random.Random(args[0]).shuffle(opts)
        return dict(kind='choice',prompt=args[0],answers=[args[1]],blocks=opts,explain=explain)
    if name=='build':
        toks=args[1].split('|'); extra=args[2].split('|') if len(args)>2 and args[2] else []
        blocks=toks+extra; random.Random(args[0]).shuffle(blocks)
        return dict(kind='build',prompt=args[0],answers=toks,blocks=blocks,explain=explain)
    if name=='gap':
        toks=args[2].split('|'); extra=args[3].split('|') if len(args)>3 and args[3] else []
        blocks=toks+extra; random.Random(args[0]).shuffle(blocks)
        return dict(kind='build',prompt=args[0]+"\n\n"+args[1],answers=toks,blocks=blocks,explain=explain)
    if name=='type':
        return dict(kind='type',prompt=args[0],answers=args[1:],blocks=[],explain=explain)
    if name=='fix':
        return dict(kind='type',prompt=args[0]+"\n\n"+args[1],answers=args[2:],blocks=[],explain=explain,prefill=args[1])
    return None

def lessons_from_file(fn):
    src=open(os.path.join(B,fn),encoding='utf-8').read()
    out=[]
    for c in find_calls(src,{'Lesson'}):
        title,theory=c[2][0],c[2][1]
        exs=[]
        lst=c[2][2] if len(c[2])>2 else None
        if isinstance(lst,tuple) and lst[0]=='call' and lst[1]=='listOf':
            for e in lst[2]:
                conv=ex_conv(e)
                if conv: exs.append(conv)
        out.append(dict(title=title,theory=theory,exercises=exs))
    return out

courses=[
 ("py","Python","🐍",["LearnPython.kt"]),
 ("js","JavaScript","🟨",["LearnJs.kt"]),
 ("html","HTML","🌐",["LearnHtml.kt"]),
 ("css","CSS","🎨",["LearnCss.kt"]),
 ("cpp","C++","⚙️",["LearnCpp.kt"]),
 ("cs","C#","🔷",["LearnCs.kt"]),
 ("bots","Боты и Heroku","🤖",[f"LearnBots{i}.kt" for i in range(1,10)]),
 ("games","Игры на Pygame","🎮",[f"LearnGames{i}.kt" for i in range(1,5)]),
]
result=[]
for cid,title,emoji,files in courses:
    lessons=[]
    for f in files: lessons+=lessons_from_file(f)
    result.append(dict(id=cid,title=title,emoji=emoji,lessons=lessons))
    print(cid,len(lessons),"lessons",sum(len(l['exercises']) for l in lessons),"exercises")

# practices
def practices_from(fn):
    src=open(os.path.join(B,fn),encoding='utf-8').read()
    # map practice id -> course by scanning "xx" to listOf( ... ) regions is hard; use id prefix
    out=[]
    for c in find_calls(src,{'Practice'}):
        a=c[2]
        if len(a)<5: continue
        pid,title,task,starter,lang=a[0],a[1],a[2],a[3],a[4]
        langname=lang[1].split('.')[-1] if isinstance(lang,tuple) else str(lang)
        checks=[]
        if len(a)>5 and isinstance(a[5],tuple) and a[5][1]=='listOf':
            for m in a[5][2]:
                if isinstance(m,tuple) and m[1]=='must': checks.append(dict(regex=m[2][0],message=m[2][1]))
        expect=a[6] if len(a)>6 else None
        out.append(dict(id=pid,title=title,task=task,starter=starter,lang=langname,checks=checks,expectOut=expect))
    return out

pr=practices_from("Practices.kt")+practices_from("BotsPractices.kt")
# course by prefix
pref={'py':'py','js':'js','html':'html','css':'css','cpp':'cpp','cs':'cs','bot':'bots','bt':'bots','game':'games','pg':'games'}
from collections import Counter
cnt=Counter()
for p in pr:
    m=re.match(r'[a-z]+',p['id']); key=m.group(0) if m else ''
    p['course']=pref.get(key,key); cnt[p['course']]+=1
print("practices",len(pr),dict(cnt))
json.dump(result,open(os.path.expanduser("~/workspace/yfeecode-pc/data/lessons.json"),"w",encoding="utf-8"),ensure_ascii=False)
json.dump(pr,open(os.path.expanduser("~/workspace/yfeecode-pc/data/practices.json"),"w",encoding="utf-8"),ensure_ascii=False)

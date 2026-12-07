import json,os
from playwright.sync_api import sync_playwright
EXE=os.path.expanduser('~/workspace/musetv/wpfix2/chs/chrome-headless-shell-linux64/chrome-headless-shell')
M=os.path.expanduser('~/workspace/musetv/fixpkg/gz360-btn-fix-20261205-v3/参考/mocks/')
cases=[('g1_ep2.html','http://www.mock-gz.test/videoDetail/136609?episode=2'),('g3_bare.html','http://www.mock-gz.test/videoDetail/136609')]
INJ="""(miss)=>{var t=document.querySelector('.video-set-track');var urls=[];for(var i=1;i<=26;i++){var n=(i<10?'0':'')+i;urls.push({name:n,url:miss.indexOf(i)>=0?'':'https://cdn.example-vod.test/ep/'+i+'/index.m3u8'});}t.__vue__={$data:{urls:urls},$props:{},$parent:null,$children:[]};}"""
with sync_playwright() as p:
    b=p.chromium.launch(executable_path=EXE,args=['--no-sandbox','--no-proxy-server'])
    for f,u in cases:
        html=open(M+f,'rb').read()
        for miss in ([],[5,9]):
            for tag,pj in (('m2','probe_m_v2.js'),('m3','probe_m_v3.js'),('t2','probe_t_v2.js'),('t3','probe_t_v3.js')):
                w,h=(1920,1080) if tag[0]=='t' else (412,860)
                ctx=b.new_context(viewport={'width':w,'height':h});pg=ctx.new_page()
                pg.route('**/*',lambda r,q,hb=html,uu=u:r.fulfill(status=200,content_type='text/html; charset=utf-8',body=hb) if q.url==uu else r.abort())
                pg.goto(u,wait_until='domcontentloaded');pg.wait_for_timeout(300)
                pg.evaluate(INJ,miss)
                o=json.loads(pg.evaluate(open(pj,encoding='utf8').read()))
                L=o.get('lines') or []
                if not L: print(f,miss,tag,'(无线路)');ctx.close();continue
                e=L[0]['episodes']
                pick=[e[i] for i in (0,1,4,8,25)]
                print(f,'miss=',miss,tag,'n=',len(e),'cur=',[x['name'] for x in e if x.get('cur')],json.dumps([{k:x.get(k) for k in ('name','url','stream')} for x in pick],ensure_ascii=False))
                ctx.close()
    b.close()

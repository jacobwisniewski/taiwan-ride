import subprocess
import json, pathlib, urllib.request, urllib.parse,sys,time
cities=[(25.047,121.517),(24.14,120.68),(22.995,120.21),(22.63,120.3),(23.98,121.61),(22.755,121.15)]
for i,(y,x) in enumerate(cities):
    path=pathlib.Path(sys.argv[1])/f'{i}.json'
    if path.exists(): continue
    bounds=','.join(f'{a:.4f}' for a in (y-.035,x-.045,y+.035,x+.045)) if i else '25.02,121.49,25.08,121.57'
    q=urllib.parse.urlencode({'data':f'[out:json][timeout:90];way[highway]({bounds});out body geom;'})
    try:
        req=urllib.request.Request('https://overpass-api.de/api/interpreter?'+q,headers={'User-Agent':'TaiwanRide/0.2 (github.com/jacobwisniewski/taiwan-ride)'})
        raw=subprocess.check_output(["curl","-fsSL","--max-time","110","-A",req.get_header("User-agent"),req.full_url])
        assert json.loads(raw)['elements']
        path.write_bytes(raw)
        print(i,len(raw),flush=True)
    except Exception as e: print(i,e,flush=True)
    time.sleep(3)

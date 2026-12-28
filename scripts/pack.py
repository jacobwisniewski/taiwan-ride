import json,sys,pathlib,re
for file in pathlib.Path(sys.argv[1]).glob('*.json'):
    data=json.loads(file.read_bytes())
    nodes={}; coords=[]; roads=[]
    def node(n,g):
        if n not in nodes:
            nodes[n]=len(coords)
            coords.append([round(g['lat'],6),round(g['lon'],6)])
        return nodes[n]
    for w in data['elements']:
        t=w['tags']; h=t['highway']
        if h not in 'cycleway footway pedestrian path residential living_street service tertiary secondary primary unclassified tertiary_link secondary_link primary_link'.split():continue
        if t.get('bicycle',t.get('vehicle',t.get('access'))) in ['no','private','dismount','use_sidepath','customers','destination'] or t.get('motorroad')=='yes':continue
        if h in ['footway','path','pedestrian'] and t.get('bicycle') not in ['yes','designated','official']:continue
        if t.get('service') in ['driveway','parking_aisle']:continue
        def number(k):
            s=t.get(k,'')
            return int(s) if s.isdigit() else 0
        speed=number('maxspeed'); lanes=number('lanes')
        level=1 if h in ['cycleway','footway','pedestrian','path'] else 4 if speed>=60 or lanes>=4 or h.startswith('primary') else 3 if speed>=40 or lanes>=3 or h.startswith(('secondary','tertiary')) else 2
        direction=t.get('oneway:bicycle',t.get('oneway','yes' if t.get('junction')=='roundabout' else 'no'))
        ids=[node(n,g) for n,g in zip(w['nodes'],w['geometry'])]
        if direction=='-1':ids.reverse()
        roads.append([level,int(direction in ['yes','1','true','-1']),t.get('name',''),ids])
    print(file,len(coords),len(roads))
    pathlib.Path(f'src/main/assets/city{file.stem}.js').write_text('loadCity('+file.stem+','+json.dumps([coords,roads,data['osm3s']['timestamp_osm_base'][:10]],ensure_ascii=False,separators=(',',':'))+')')

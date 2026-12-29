"""Build offline places from local GeoJSON exports. Private output stays outside the repo."""
import json, sys, pathlib, base64, io
root=pathlib.Path(sys.argv[1]).resolve()
def records(file):
    for f in json.load(open(root/(file+'.geojson')))['features']:
        x,y=f['geometry']['coordinates'][:2]
        yield round(x,6),round(y,6),f['properties']
def emit(out,x,y,k,name,source,note='',photo=''):
    print(json.dumps([x,y,k,name or '',source,note or '',photo],ensure_ascii=False),file=out)
# The shared index contains location facts only. Never copy the raw pack to assets.
if '--index' in sys.argv:
    with open(root/'Community.jsonl') as source, open('src/main/assets/waypoints.jsonl','w') as out:
        for line in source:
            x,y,k,name,origin,_,_=json.loads(line)
            emit(out,x,y,k,name,origin)
elif '--private' not in sys.argv:
    with open('src/main/assets/places.jsonl','w') as out:
        types={'viewpoint':0,'lodging':1,'camp_site':2,'bike_shop':4,'bike_repair':4,'water':5,'toilets':6,'shower':6,'shelter':7,'hut':7}
        for x,y,p in records('osm/osm-taiwan-recreation'):
            if p['category'] in types:
                emit(out,x,y,types[p['category']],p['tags'].get('name:en') or p['name'],'© OpenStreetMap contributors')
        for x,y,p in records('gov-campgrounds/campgrounds'):
            if p['status']=='營業中' and 118 <= x <= 122.1 and 21.8 <= y <= 26.5:
                emit(out,x,y,2,p['name'],'Taiwan Tourism Administration',p.get('address'))
else:
    from PIL import Image, ImageOps
    with open(root/'Community.jsonl','w') as out:
        for x,y,p in records('komoot/highlights-taiwan-bike'):
            photo=''
            file=root/'mock'/pathlib.Path(p['name'] or '_').name
            if file.is_file() and file.suffix=='':
                with Image.open(file) as im:
                    buf=io.BytesIO()
                    ImageOps.fit(im.convert('RGB'),(144,144)).save(buf,'JPEG',quality=87)
                    photo=base64.b64encode(buf.getvalue()).decode()
            emit(out,x,y,0,p['name'],'Komoot',photo=photo)
        for x,y,p in records('rollingaround/waypoints-taiwan'):
            for k,names in enumerate([['Point of interest'],['Hotel','Hostel','Home stay'],['Campsite','Free campsite'],['Wild camping'],['Bike shop','Bike mechanic','Repair station','Bike box'],['Water (free and drinkable)'],['Shower','Restrooms with flush toilets'],['Shelter','Hut','Shelter (partially enclosed)']]):
                if p['type'] in names:
                    emit(out,x,y,k,p['displayName'],'Rolling Around',p['description'])

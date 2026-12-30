"""Build offline places from local GeoJSON exports. Private output stays outside the repo."""
import json, sys, pathlib, base64, io, collections, math, re, unicodedata
root=pathlib.Path(sys.argv[1]).resolve()
def records(file):
    for f in json.load(open(root/(file+'.geojson')))['features']:
        x,y=f['geometry']['coordinates'][:2]
        yield round(x,6),round(y,6),f['properties']
def emit(out,x,y,k,name,source,note='',photo=''):
    print(json.dumps([x,y,k,name or '',source,note or '',photo],ensure_ascii=False),file=out)
GENERIC = re.compile(
    r'(?:露營區|露營場|露營地|露營|營地|農場|山莊|莊園|渡假村|度假村|休閒|生態|民宿|'
    r'campground|campsite|camping|camp|site|area|hostel|hotel|guesthouse|guest house|'
    r'b&b|bnb|viewpoint|view point|lookout|觀景台|觀景點|觀景平台|休憩平台|展望點|'
    r'避雨亭|涼亭|廁所|公共廁所|飲水機|加水站|水龍頭|自行車店|單車店|腳踏車店|'
    r'bike shop|bicycle shop|bike store|bicycle store|bike repair|repair station|'
    r'restrooms?|toilets?|drinking water|water|spring|shelter|pavilion|pavillion)'
)
PUNCT = re.compile(r"[\s\-_.,'\"()（）\[\]{}·・/&+、,，.。:：;；!！?？]+")
GENERIC_CAMP_NAMES = {'露營區', '露營場', '露營地', '營地', 'campground', 'camping', 'campsite'}


def norm_name(value):
    return PUNCT.sub('', unicodedata.normalize('NFKC', value or '').lower())


def core_name(value):
    return GENERIC.sub('', norm_name(value))


def meters(a, b):
    radius = 6371000
    dlat = math.radians(b[1] - a[1])
    dlon = math.radians(b[0] - a[0])
    h = (math.sin(dlat / 2) ** 2
         + math.cos(math.radians(a[1])) * math.cos(math.radians(b[1])) * math.sin(dlon / 2) ** 2)
    return 2 * radius * math.asin(math.sqrt(h))


def name_match(a, b, kind):
    if kind == 2:
        maxd, core_len, maxd_core = 400, 3, 250
    elif kind in (0, 1, 4):
        maxd, core_len, maxd_core = 150, 3, 100
    else:
        return None
    na, nb = norm_name(a[3]), norm_name(b[3])
    if kind != 2 and len(na) < 4 and len(nb) < 4:
        return None
    if na and len(na) >= 4 and na == nb:
        return maxd
    ca, cb = core_name(a[3]), core_name(b[3])
    if ca and cb and min(len(ca), len(cb)) >= core_len and (ca == cb or ca in cb or cb in ca):
        return maxd_core
    return None


def near_pairs(a_rows, b_rows, maxd):
    if maxd <= 0:
        return
    cell = maxd / 90000
    grid = collections.defaultdict(list)
    for j, row in enumerate(b_rows):
        grid[(math.floor(row[0] / cell), math.floor(row[1] / cell))].append(j)
    same = a_rows is b_rows
    seen = set()
    for i, row in enumerate(a_rows):
        cx, cy = math.floor(row[0] / cell), math.floor(row[1] / cell)
        for dx in (-1, 0, 1):
            for dy in (-1, 0, 1):
                for j in grid.get((cx + dx, cy + dy), ()):
                    if same and j <= i:
                        continue
                    key = (i, j) if same else (id(row), id(b_rows[j]))
                    if key in seen:
                        continue
                    seen.add(key)
                    d = meters(row, b_rows[j])
                    if d <= maxd:
                        yield i, j, d


def dedupe(places, waypoints):
    remove = set()
    credit = set()
    for kind in (0, 1, 2, 4):
        p_idx = [i for i, row in enumerate(places)
                 if row[2] == kind and row[4] not in ('Komoot', 'Rolling Around')]
        w_idx = [i for i, row in enumerate(waypoints) if row[2] == kind]
        p_rows = [places[i] for i in p_idx]
        w_rows = [waypoints[i] for i in w_idx]
        maxd = 400 if kind == 2 else 150
        for i, j, d in near_pairs(p_rows, w_rows, maxd):
            limit = name_match(p_rows[i], w_rows[j], kind)
            if limit is not None and d <= limit:
                remove.add(p_idx[i])
    for kind in (0, 1, 2, 4):
        idx = [i for i, row in enumerate(places) if row[2] == kind and i not in remove]
        rows = [places[i] for i in idx]
        if not rows:
            continue
        maxd = 400 if kind == 2 else 150
        parent = list(range(len(rows)))
        def find(x):
            while parent[x] != x:
                parent[x] = parent[parent[x]]
                x = parent[x]
            return x
        def union(x, y):
            rx, ry = find(x), find(y)
            if rx != ry:
                parent[ry] = rx
        for i, j, d in near_pairs(rows, rows, maxd):
            a, b = rows[i], rows[j]
            if a[4] == b[4]:
                if 'OpenStreet' in a[4]:
                    na = norm_name(a[3])
                    if len(na) >= 4 and na == norm_name(b[3]) and d <= 100:
                        union(i, j)
                elif kind == 2:
                    limit = name_match(a, b, kind)
                    if limit is not None and d <= limit:
                        union(i, j)
                continue
            if ('OpenStreet' in a[4]) != ('OpenStreet' in b[4]):
                limit = name_match(a, b, kind)
                if limit is not None and d <= limit:
                    union(i, j)
        if kind == 2:
            osm = [i for i, row in enumerate(rows) if 'OpenStreet' in row[4]]
            gov = [i for i, row in enumerate(rows) if 'Taiwan Tourism' in row[4]]
            for i in osm:
                if norm_name(rows[i][3]) not in ('',) and norm_name(rows[i][3]) not in {norm_name(x) for x in GENERIC_CAMP_NAMES}:
                    continue
                close = [j for j in gov if meters(rows[i], rows[j]) <= 40]
                if len(close) == 1:
                    union(i, close[0])
        groups = collections.defaultdict(list)
        for i in range(len(rows)):
            groups[find(i)].append(i)
        for inds in groups.values():
            if len(inds) <= 1:
                continue
            if kind == 2:
                govs = [i for i in inds if 'Taiwan Tourism' in rows[i][4]]
                keeper = govs[0] if govs else inds[0]
                if 'Taiwan Tourism' in rows[keeper][4] and any('OpenStreet' in rows[i][4] for i in inds):
                    credit.add(idx[keeper])
            else:
                keeper = inds[0]
            for i in inds:
                if i != keeper:
                    remove.add(idx[i])
    result = []
    for i, row in enumerate(places):
        if i in remove:
            continue
        row = list(row)
        if i in credit:
            row[4] = '© OpenStreetMap contributors · Taiwan Tourism Administration'
        result.append(row)
    return result


# The shared index contains location facts only. Never copy the raw pack to assets.
if '--index' in sys.argv:
    from urllib.parse import urlsplit
    import re
    def comments(rows):
        result=[]
        for r in rows:
            text=' '.join((r.get('translatedText') or r.get('text') or r.get('comment') or '').split())
            if not text or re.search(r'@|https?://|www\.|(?:\d[ .()\-]*){8}|(?:line|whatsapp|wechat)\b.{0,8}[:：]',text,re.I):
                continue
            result.append([r['createdAt'][:10],text])
        return sorted(result,reverse=True)
    details={}
    notes={}
    rolling={str(p['id']):p for p in json.load(open(root/'rollingaround/waypoints.json'))}
    highlights={str(p['id']):p for p in json.load(open(root/'komoot/highlights.json'))}
    links={}
    for x,y,p in records('komoot/highlights-taiwan-bike'):
        row=highlights[str(p['id'])]
        place=x,y,p['name'] or '', 'Komoot'
        links[place]=[p['frontImage']]+(row['images'] or [])
        details[place]={'comments':comments(row['tips'] or [])}
    for x,y,p in records('rollingaround/waypoints-taiwan'):
        place=x,y,p['displayName'] or '', 'Rolling Around'
        links[place]=p['images'] or []
        details[place]={'comments':comments(rolling[str(p['id'])]['comments']), 'likes':p['likes'], 'dislikes':p['dislikes']}
    galleries={}
    hosts={'d2exd72xrrp1s7.cloudfront.net','rollingaround.s3.eu-north-1.amazonaws.com','rollingaround.s3.amazonaws.com','assets.rollingaround.dev'}
    with open(root/'Community.jsonl') as source, open('data/waypoints.jsonl','w') as out:
        for line in source:
            x,y,k,name,origin,_,_=json.loads(line)
            emit(out,x,y,k,name,origin)
            urls=list(dict.fromkeys(filter(None,links[x,y,name,origin])))
            for url in urls:
                u=urlsplit(url)
                if u.scheme!='https' or u.netloc not in hosts or u.query not in ('','width=1024&height=768&crop=true') or u.fragment:
                    raise ValueError('Unexpected image URL')
            key=f'{origin}|{name}|{round(x*1e6)}|{round(y*1e6)}'
            data=details[x,y,name,origin]
            if data['comments'] or data.get('likes') or data.get('dislikes'):
                notes[key]=data
            if urls:
                galleries[key]=urls
    with open('data/place-notes.json','w') as out:
        json.dump(notes,out,ensure_ascii=False,indent=1)
    with open('data/place-photos.json','w') as out:
        json.dump(galleries,out,ensure_ascii=False,indent=1)
elif '--private' not in sys.argv:
    rows=[]
    types={'viewpoint':0,'lodging':1,'camp_site':2,'bike_shop':4,'bike_repair':4,'water':5,'toilets':6,'shower':7,'shelter':8,'hut':8}
    for x,y,p in records('osm/osm-taiwan-recreation'):
        if p['category'] in types:
            rows.append([x,y,types[p['category']],p['tags'].get('name:en') or p['name'] or '','© OpenStreetMap contributors','',''])
    for x,y,p in records('gov-campgrounds/campgrounds'):
        if p['status']=='營業中' and 118 <= x <= 122.1 and 21.8 <= y <= 26.5:
            rows.append([x,y,2,p['name'],'Taiwan Tourism Administration',p.get('address') or '',''])
    for x,y,p in records('osm/osm-taiwan-hot-springs'):
        if p.get('category') == 'hot_spring':
            tags = p.get('tags') or {}
            name = p.get('name') or ''
            bath = bool(re.search(r'公共浴室|浴室|湯屋|飯店|山莊|會館|浴池|泡湯|溫泉館|酒店|旅館|大飯店|渡假|度假', name))
            baths = tags.get('amenity') == 'public_bath' or tags.get('leisure') == 'hot_spring' or bath
            rows.append([x,y,9 if baths else 10,name,'© OpenStreetMap contributors','',''])
    waypoint_file=pathlib.Path('data/waypoints.jsonl')
    waypoints=[json.loads(line) for line in open(waypoint_file) if line.strip()] if waypoint_file.exists() else []
    rows=dedupe(rows,waypoints)
    with open('data/places.jsonl','w') as out:
        for row in rows: emit(out,*row)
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
            for k,names in enumerate([['Point of interest'],['Hotel','Hostel','Home stay'],['Campsite','Free campsite'],['Wild camping'],['Bike shop','Bike mechanic','Repair station','Bike box'],['Water (free and drinkable)'],['Restrooms with flush toilets'],['Shower'],['Shelter','Hut','Shelter (partially enclosed)']]):
                if p['type'] in names:
                    emit(out,x,y,k,p['displayName'],'Rolling Around',p['description'])

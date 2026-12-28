"""Generate a generalised coastline and principal road reference for offline navigation."""
import osmium,sys,json
from shapely.geometry import LineString
lines=[[],[]]
class Overview(osmium.SimpleHandler):
 def way(self,w):
    shore=w.tags.get('natural')=='coastline'
    if not shore and w.tags.get('highway')!='primary':return
    points=[(round(n.lon,5),round(n.lat,5)) for n in w.nodes if n.location.valid()]
    if len(points)>1:
        lines[int(shore)].append(list(LineString(points).simplify(.0007).coords))
Overview().apply_file(sys.argv[1],locations=True)
json.dump(dict(type='FeatureCollection',features=[dict(type='Feature',properties=dict(kind=k),geometry=dict(type='MultiLineString',coordinates=c)) for k,c in enumerate(lines)]),open('src/main/assets/overview.json','w'),separators=(',',':'))

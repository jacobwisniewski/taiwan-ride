"""Build the offline graph from a Geofabrik Taiwan PBF. Requires osmium, numpy and scipy."""
import gzip, sys, struct, pathlib
import osmium
import numpy as np
from scipy.sparse import csr_matrix
from scipy.sparse.csgraph import connected_components

signals=set()
rules=[]
names={}
identity=[]
class Controls(osmium.SimpleHandler):
    def node(self,n):
        if n.tags.get("highway")=="traffic_signals" or n.tags.get("crossing")=="traffic_signals":
            signals.add(n.id)
    def relation(self,r):
        if r.tags.get("type")!="restriction": return
        kind=r.tags.get("restriction:bicycle",r.tags.get("restriction",""))
        if "bicycle" in r.tags.get("except","").split(";") or not kind.startswith(("only_","no_")):return
        via=[m.ref for m in r.members if m.role=="via" and m.type=="n"]
        if len(via)!=1:return
        for src in r.members:
            if src.role!="from" or src.type!="w":continue
            for dst in r.members:
                if dst.role=="to" and dst.type=="w":
                    rules.append((via[0],src.ref,dst.ref,kind))

class Roads(osmium.SimpleHandler):
    def way(self,w):
        t=w.tags
        h=t.get('highway')
        if h not in allowed or len(w.nodes)<2: return
        bike=t.get('bicycle',t.get('vehicle',t.get('access')))
        if bike in ['no','private','dismount','use_sidepath','customers','destination'] or t.get('motorroad')=='yes':return
        if h in ['footway','path','pedestrian','trunk','trunk_link'] and t.get('bicycle') not in ['yes','designated','official']:return
        if t.get('service') in ['driveway','parking_aisle'] or t.get('area')=='yes':return
        def number(k):
            s=t.get(k,'')
            return int(s) if s.isdecimal() else 0
        speed,lanes=number('maxspeed'),number('lanes')
        level=1 if h in ['cycleway','footway','pedestrian','path'] else 4 if speed>=60 or lanes>=4 or h.startswith(('primary','trunk')) else 3 if speed>=40 or lanes>=3 or h.startswith(('secondary','tertiary')) else 2
        direction=t.get('oneway:bicycle',t.get('oneway','yes' if t.get('junction')=='roundabout' else 'no'))
        ids=[]
        for n in w.nodes:
            if not n.location.valid():return
            if n.ref not in nodes:
                nodes[n.ref]=len(coords)
                coords.append((round(n.lat*1e6),round(n.lon*1e6)))
            ids.append(nodes[n.ref])
        if direction=='-1':ids.reverse()
        road=names.setdefault(t.get("name") or t.get("ref") or w.id,len(names)+1)
        identity.append((w.id,road,lanes>=3))
        ways.append((ids,level,direction in ['yes','1','true','-1']))

allowed=set('cycleway footway pedestrian path residential living_street service tertiary secondary primary unclassified tertiary_link secondary_link primary_link trunk trunk_link track'.split())
nodes={};coords=[];ways=[]
Controls().apply_file(sys.argv[1])
Roads().apply_file(sys.argv[1],locations=True,idx='flex_mem')
print(len(coords),len(ways),flush=True)
signals=[nodes[x] for x in signals if x in nodes]
rules=[(nodes[x],f,t,k) for x,f,t,k in rules if x in nodes]
del nodes
xy=np.array(coords,dtype=np.int32)
del coords
edges=np.array([(a,b,k,one) for ids,k,one in ways for a,b in zip(ids,ids[1:]) if a!=b],dtype=np.int32)
way_index=np.repeat(np.arange(len(ways),dtype=np.int32),[sum(a!=b for a,b in zip(ids,ids[1:])) for ids,k,one in ways])
del ways
# Keep disconnected islands, but omit very small road fragments.
a,b,k,one=edges.T
graph=csr_matrix((np.ones(len(a),dtype='b'),(a,b)),shape=(len(xy),len(xy)))
_,labels=connected_components(graph,directed=False)
keep=np.bincount(labels)[labels]>=30
grid=(xy[:,0]//20000)*10000+xy[:,1]//20000
order=np.flatnonzero(keep)
order=order[np.argsort(grid[order])]
lookup=np.full(len(xy),-1,dtype=np.int32)
lookup[order]=np.arange(len(order))
ok=keep[a]
a,b,k,one=lookup[a[ok]],lookup[b[ok]],k[ok],one[ok]
xy=xy[order]
# Store destination, stress and reverse-edge marker in one integer.
src=np.r_[a,b[one==0]]
dst=np.r_[b|((k-1)<<26),a[one==0]|((k[one==0]-1)<<26)|(1<<28)]
idx=np.argsort(src,kind='stable')
offset=np.r_[0,np.cumsum(np.bincount(src,minlength=len(xy)))]
keys,start=np.unique(grid[order],return_index=True)
print(len(xy),len(dst),len(keys),flush=True)
# Per-arrival metadata. Low 24 bits identify a continuous named road.
wi=way_index[ok]
directed=np.r_[wi,wi[one==0]][idx]
orig,road,wide=np.array(identity,dtype=np.int64).T
degree=np.bincount(np.r_[a,b],minlength=len(xy))
busy=np.bincount(np.r_[a[k>=3],b[k>=3]],minlength=len(xy))
flags=((degree>=3).astype(np.int32)<<24)|((busy>=2).astype(np.int32)<<25)
lights=lookup[signals]
flags[lights[lights>=0]] |= 1<<26
meta=road[directed].astype(np.int32)|(wide[directed].astype(np.int32)<<27)|flags[dst[idx]&0x3ffffff]
# Resolve via-node rules to directed pairs. Via-way rules need longer history.
incoming={}
for x,f,t,kind in rules:
    if lookup[x]>=0:incoming[lookup[x]]=[]
for j in np.flatnonzero(np.isin(dst[idx]&0x3ffffff,list(incoming))):
    incoming[dst[idx[j]]&0x3ffffff].append(j)
blocked=set()
for x,f,t,kind in rules:
    v=lookup[x]
    if v<0:continue
    exits=range(offset[v],offset[v+1])
    for i in incoming[v]:
        if orig[directed[i]]!=f:continue
        targets={j for j in exits if orig[directed[j]]==t and (f!=t or ((src[idx[i]]==(dst[idx[j]]&0x3ffffff))==kind.endswith("u_turn")))}
        if kind.startswith("only_") and targets:targets=set(exits)-targets
        for j in targets:
            blocked.add((i,j))
            meta[i]|=1<<28
print(len(signals),len(blocked),flush=True)
with gzip.GzipFile('src/main/assets/taiwan.pack','wb',compresslevel=5,mtime=0) as out:
    for arr in ([len(xy),len(keys)],keys,start,[len(xy)],xy,offset,dst[idx],meta,sorted(blocked)):
        out.write(np.asarray(arr,dtype='>i4').tobytes())

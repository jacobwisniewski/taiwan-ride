"""Build the offline graph from a Geofabrik Taiwan PBF. Requires osmium, numpy and scipy."""
import gzip, sys, struct, pathlib
import osmium
import numpy as np
from scipy.sparse import csr_matrix
from scipy.sparse.csgraph import connected_components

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
        ways.append((ids,level,direction in ['yes','1','true','-1']))

allowed=set('cycleway footway pedestrian path residential living_street service tertiary secondary primary unclassified tertiary_link secondary_link primary_link trunk trunk_link track'.split())
nodes={};coords=[];ways=[]
Roads().apply_file(sys.argv[1],locations=True,idx='flex_mem')
print(len(coords),len(ways),flush=True)
del nodes
xy=np.array(coords,dtype=np.int32)
del coords
edges=np.array([(a,b,k,one) for ids,k,one in ways for a,b in zip(ids,ids[1:]) if a!=b],dtype=np.int32)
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
with gzip.GzipFile('src/main/assets/taiwan.pack','wb',mtime=0) as out:
    for arr in ([len(xy),len(keys)],keys,start,[len(xy)],xy,offset,dst[idx]):
        out.write(np.asarray(arr,dtype='>i4').tobytes())

"""Build signed half-percent grades for directed edges in taiwan.pack order."""
import gzip
from pathlib import Path
import numpy as np

assets = Path('src/main/assets')
with gzip.open(assets/'taiwan.pack') as stream:
    data = np.frombuffer(stream.read(), dtype='>i4')
n, cells = data[:2]
pos = 3 + cells*2
xy = data[pos:pos+2*n].reshape(-1,2).astype(float)
offset = data[pos+2*n:pos+3*n+1]
pos += 3*n+1
m = offset[-1]
dst = data[pos:pos+m] & ((1<<26)-1)
src = np.repeat(np.arange(n,dtype='i4'),np.diff(offset))
road = data[pos+m:pos+2*m] & 0xffffff
z = np.fromfile(assets/'raw-heights.bin',dtype='>i2').astype(float)
assert len(z)==n
dist=np.hypot((xy[dst,0]-xy[src,0])*.1112,(xy[dst,1]-xy[src,1])*.1015)

# Limit terrain spikes at cliffs and water by propagating elevation bounds
# along connected road edges. Use the midpoint of lower and upper envelopes.
from scipy.sparse import csr_matrix
from scipy.sparse.csgraph import dijkstra
def envelope(heights):
    graph=csr_matrix((np.r_[dist*.20,heights+1],(np.r_[src,np.full(n,n,dtype="i4")],np.r_[dst,np.arange(n)])),shape=(n+1,n+1))
    return dijkstra(graph,directed=False,indices=n)[:n]-1
z=np.rint((envelope(z)+4000-envelope(4000-z))/2)
z.astype('>i2').tofile(assets/'heights.bin')

# Extend both ends along the same road, including against one-way traffic.
# Stop at ambiguous forks. A short isolated edge cannot establish a steep grade.
a,b=src,dst
forward=(data[pos:pos+m] & (1<<28))==0
a,b=a[forward],b[forward]
ids=road[forward]
u,v=np.r_[a,b],np.r_[b,a]
keys=(np.r_[ids,ids].astype('i8')<<26)+u
order=np.argsort(keys)
sorted_keys=keys[order]
step=np.full(len(u),-1,dtype='i4')
left=np.searchsorted(sorted_keys,keys)
right=np.searchsorted(sorted_keys,keys,side='right')
pair=np.where(right-left==2)[0]
step[pair]=order[left[pair]]+order[left[pair]+1]-pair
half=len(a)
reverse=(np.arange(len(u),dtype='i4')+half)%len(u)
length=np.tile(dist[forward],2)
def extend():
    end=z[u].copy()
    used=np.zeros(len(u))
    active=np.arange(len(u),dtype='i4')
    edge=active
    for _ in range(32):
        nxt=step[edge]
        ok=nxt>=0
        active,nxt=active[ok],nxt[ok]
        d=np.minimum(50-used[active],length[nxt])
        end[active]+=(z[v[nxt]]-z[u[nxt]])*d/np.maximum(length[nxt],.001)
        used[active]+=d
        ok=used[active]<50
        active,edge=active[ok],reverse[nxt[ok]]
        if not len(active):break
    return end,used
end,used=extend()
grade=100*(end[half:]-end[:half])/np.maximum(50,length[:half]+used[:half]+used[half:])
result=np.empty(m,dtype='i1')
result[forward]=np.rint(np.clip(grade,-25,25)*2)
# Reverse edges are emitted in original way order then stably sorted by source.
back=np.where(~forward)[0]
# Match reverse and forward by ordered vertex pair.
pairs=(a.astype('i8')<<26)+b
idx=np.argsort(pairs)
match=idx[np.searchsorted(pairs[idx],(dst[back].astype('i8')<<26)+src[back])]
assert np.all(a[match]==dst[back]) and np.all(b[match]==src[back])
result[back]=-result[forward][match]
result.tofile(assets/'grades.bin')
print(len(result),np.percentile(result,[1,50,99])/2)

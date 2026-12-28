"""Sample AWS Terrain Tiles for the packed vertex order. Requires numpy and Pillow."""
from concurrent.futures import ThreadPoolExecutor
import gzip, subprocess, pathlib, tempfile
import numpy as np
from PIL import Image

assets=pathlib.Path('src/main/assets')
with gzip.open(assets/'taiwan.pack') as f:
    n,k=np.frombuffer(f.read(8),dtype='>i4')
    f.read(8*k+4)
    lat,lon=np.frombuffer(f.read(8*n),dtype='>i4').reshape(-1,2).T/1e6
x=(lon+180)/360*524288-.5
y=(1-np.arcsinh(np.tan(np.radians(lat)))/np.pi)*262144-.5
x0,y0=int(x.min())//256,int(y.min())//256
x-=256*x0
y-=256*y0
ix,iy=x.astype(int),y.astype(int)
keys=set()
for a in [0,1]:
    for b in [0,1]:
        keys.update(np.unique(((ix+a)//256)*1000+(iy+b)//256))
grid=np.full((int(y.max())//256*256+512,int(x.max())//256*256+512),np.nan,dtype='f')
cache=pathlib.Path(tempfile.gettempdir())/'tw-terrain'
cache.mkdir(exist_ok=True)
def tile(key):
    i,j=divmod(key,1000)
    file=cache/f'{x0+i}-{y0+j}.png'
    if not file.exists():
        subprocess.run(['curl','--retry','3','--max-time','45','-fsSL',f'https://s3.amazonaws.com/elevation-tiles-prod/terrarium/11/{x0+i}/{y0+j}.png','-o',str(file)],check=True)
    r,g,b=np.asarray(Image.open(file).convert('RGB'),dtype='f').transpose(2,0,1)
    grid[j*256:j*256+256,i*256:i*256+256]=np.maximum(0,r*256+g+b/256-32768)
print(len(keys),flush=True)
with ThreadPoolExecutor(8) as pool:
    list(pool.map(tile,keys))
dx,dy=x-ix,y-iy
z=sum(grid[iy+b,ix+a]*(dx if a else 1-dx)*(dy if b else 1-dy) for a in [0,1] for b in [0,1])
print(z.min(),z.max(),flush=True)
assert np.isfinite(z).all() and z.min()>-100 and z.max()<4200
np.rint(z).astype('>i2').tofile(assets/'raw-heights.bin')

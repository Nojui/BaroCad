"""Generate a small fictional plan. All lengths are millimetres."""
from pathlib import Path
import ezdxf
from ezdxf.enums import TextEntityAlignment as A
root=Path(__file__).resolve().parent.parent/'tests'/'Plans'
root.mkdir(parents=True,exist_ok=True)
def init():
 d=ezdxf.new("R2010",units=4)
 d.styles.new("KOR",dxfattribs={"font":"HYWULM.TTF"})
 return d,d.modelspace()
def label(m,x,y,t,s,layer):
 m.add_text(t,height=s,dxfattribs={'layer':layer,'style':'KOR'}).set_placement((x,y),align=A.MIDDLE_CENTER)
d,m=init()
d.layers.add("건축",color=8)
d.layers.add("기준사각형",color=4)
d.layers.add("공간명",color=7)
m.add_lwpolyline([(0,0),(6000,0),(6000,4000),(0,4000)],close=True,dxfattribs={'layer':'기준사각형'})
m.add_lwpolyline([(-160,-160),(6160,-160),(6160,4160),(-160,4160)],close=True,dxfattribs={'layer':'건축'})
label(m,3000,2350,"외부참조 · 전기실",260,'공간명')
label(m,3000,1700,"6,000 × 4,000 mm",180,'공간명')
d.saveas(root/'Base.dxf')
for fmt in ['dxf','dwg']:
 d,m=init()
 d.layers.add('전등',color=2);d.layers.add('배선',color=3)
 d.layers.add('안내',color=7);d.layers.add('배경',color=7)
 d.add_xref_def(filename='./Base.'+fmt,name='ARCH')
 m.add_blockref('ARCH',(1000,1000),dxfattribs={'layer':'배경'})
 for y in [1800,4200]:
  m.add_line((1800,y),(6200,y),dxfattribs={'layer':'배선'})
  for x in [1800,4000,6200]:
   m.add_circle((x,y),175,dxfattribs={'layer':'전등'})
   for a in [-124,124]:m.add_line((x-a,y-124),(x+a,y+124),dxfattribs={'layer':'전등'})
 m.add_line((1800,1800),(1800,4200),dxfattribs={'layer':'배선'})
 label(m,4000,6000,'바로도면  /  조명 연습도',370,'안내')
 label(m,4000,280,'청록색 사각형  ·  면적 24 m²',205,'안내')
 d.saveas(root/('Lighting.dxf' if fmt=='dxf' else 'DWGsource.dxf'))

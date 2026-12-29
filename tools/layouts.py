import ezdxf
from pathlib import Path
from ezdxf.enums import TextEntityAlignment as Align
out=Path(__file__).resolve().parents[1]/'tests/Plans'
for rev in [0,1]:
 d=ezdxf.new('R2010',units=4)
 for layer,color in [('WALL',8),('LIGHT',2),('WIRE',3),('TEXT',7),('PLAN',4)]:
  d.layers.add(layer,color=color)
 d.styles.new('LABEL',dxfattribs=dict(font='sitefont.ttf'))
 m=d.modelspace()
 def txt(space,s,x,y,h):
  space.add_text(s,height=h,dxfattribs={'style':'LABEL','layer':'TEXT'}).set_placement((x,y),align=Align.MIDDLE_CENTER)
 def rect(space,x,y,w,h,layer='WALL'):
  space.add_lwpolyline([(x,y),(x+w,y),(x+w,y+h),(x,y+h)],close=True,dxfattribs={'layer':layer})
 rect(m,0,0,24000,16500,'PLAN')
 for i in range(3):
  for j in range(2):
   x=500+i*7800;y=500+j*8900
   rect(m,x,y,7400,6600)
   txt(m,('전기실','설비실','기계실','사무실','자료실','창고')[3*j+i],x+3700,y+3280,460)
   for k in range(2):
    row=y+1500+k*3600
    m.add_line((x+1200,row),(x+6200,row),dxfattribs={'layer':'WIRE'})
    for q in range(3):
     u=x+1200+q*2500
     if i==1 and q==1: u+=rev*1000
     if rev and j==0 and i==0 and q==0:continue
     m.add_circle((u,row),370,dxfattribs={'layer':'LIGHT'})
     for t in [1,-1]:m.add_line((u-260,row-260*t),(u+260,row+260*t),dxfattribs={'layer':'LIGHT'})
 txt(m,'1F  /  전등 분전반 L-03' if not rev else '1F  /  전등 분전반 L-04',12000,8200,750)
 if rev:
  rect(m,18500,7650,3300,1150,'PLAN');txt(m,'비상등',20150,8200,520)
 p=d.layout()
 p.name # use Layout1
 for lay,k in [(p,0),(d.layouts.new('Detail'),1)]:
  rect(lay,10,10,280,190,'PLAN');rect(lay,15,15,270,26)
  txt(lay,('조명 평면도  /  E-01' if not k else '전기실 상세  /  E-02'),150,28,7)
  lay.add_viewport(center=(150,119),size=(245,145),view_center_point=(12000,8250) if not k else (4200,3800),view_height=18150 if not k else 7600,status=2)
 d.saveas(out/('Office_B.dxf' if rev else 'Office_A.dxf'))

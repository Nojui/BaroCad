"""Optional recreation of the included fictional lighting plan using ezdxf."""
import ezdxf
from ezdxf.enums import TextEntityAlignment as Align
from pathlib import Path
doc=ezdxf.new('R2010',units=4)
m=doc.modelspace()
for name,color in [('01_건축',8),('02_조명기구',2),('03_전등배선',4),('04_실명',7),('05_분전반',3),('06_도곽',7)]:
 doc.layers.add(name,color=color)
doc.styles.new('HY',dxfattribs={'font':'HYWULM.TTF'})
doc.styles.new('SHX',dxfattribs={'font':'txt.shx','bigfont':'whgtxt.shx'})
def attrs(n):
 return {'layer':list(doc.layers)[n+1].dxf.name}
def line(x,y,X,Y,n=1):
 m.add_line((x,y),(X,Y),dxfattribs=attrs(n))
def path(pts,n=1):
 m.add_lwpolyline(pts,dxfattribs=attrs(n))
def box(x,y,X,Y,n=1):
 path([(x,y),(X,y),(X,Y),(x,Y),(x,y)],n)
def t(x,y,s,h=22,n=4,align=Align.MIDDLE_CENTER,sty='HY'):
 m.add_text(s,height=h,dxfattribs=dict(**attrs(n),style=sty)).set_placement((x,y),align=align)
lamp=doc.blocks.new('LIGHT')
lamp.add_circle((0,0),19)
lamp.add_line((-13,-13),(13,13));lamp.add_line((-13,13),(13,-13))
def light(x,y):m.add_blockref('LIGHT',(x,y),dxfattribs=attrs(2))
def door(x,y,up):
 line(x,y,x,y+up*65)
 m.add_arc((x,y),65,0 if up==1 else 270,90 if up==1 else 360,dxfattribs=attrs(1))
box(0,0,1000,1290,6);box(10,10,990,1280)
t(50,1216,'3층  전등설비 평면도',36,6,Align.MIDDLE_LEFT)
t(947,1216,'E - 301',25,3,Align.MIDDLE_RIGHT)
line(10,1160,990,1160);box(55,295,945,1100);box(65,305,935,1090)
for y,sign in [(770,1),(625,-1)]:
 line(60,y,170,y);line(235,y,765,y);line(830,y,940,y)
 door(170,y,sign);door(765,y,sign)
 line(500,y,500,y+sign*320);line(508,y,508,y+sign*320)
for x,y,name in [(282,1040,'사무실  A'),(720,1040,'사무실  B'),(282,343,'회의실'),(720,343,'창고')]:
 t(x,y,name,26)
for x in (160,600):
 for y,sgn in [(847,1),(548,-1)]:
  path([(x,y),(x,y+sgn*115),(x+240,y+sgn*115),(x+240,y),(x,y)],3)
  for a in (x,x+240):
   for b in (y,y+sgn*115):light(a,b)
  line(x+240,y,x+240,696,3)
  t(x+222,y-sgn*38,'L-0'+str(1+2*(x>500)+(sgn<0)),14,3,Align.MIDDLE_RIGHT)
line(108,696,838,696,3)
for x in (275,500,715):light(x,696)
t(600,735,'복도',19,4,Align.MIDDLE_CENTER,'SHX')
box(72,660,109,732,5);line(72,660,109,732,5)
path([(91,660),(91,228),(136,228)],5)
t(155,228,'전등 분전반 L-03',25,5,Align.MIDDLE_LEFT)
light(595,228);t(644,228,'천장 조명',23,2,Align.MIDDLE_LEFT)
line(10,165,990,165);line(695,165,695,10)
t(48,104,'한글 표시 확인용  /  연습 도면',23,6,Align.MIDDLE_LEFT)
t(48,52,'실제 시공 자료로 사용할 수 없습니다.',16,1,Align.MIDDLE_LEFT)
t(844,85,'SAMPLE     01',21,3)
doc.saveas(Path(__file__).resolve().parent.parent/'assets'/'demo.dxf')

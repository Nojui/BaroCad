# SPDX-License-Identifier: GPL-3.0-or-later
"""Synthetic CAD fixtures. No external assets. Run with Python 3 + ezdxf."""
from pathlib import Path
import ezdxf
from ezdxf.enums import TextEntityAlignment as Align

root = Path(__file__).resolve().parents[1] / "tests" / "Display"

def drawing():
    doc = ezdxf.new("R2010")
    doc.header["$INSUNITS"] = 4
    doc.styles.new("KR", dxfattribs={"font": "malgun.ttf"})
    return doc, doc.modelspace()

def put(space, s, x, y, h=4, aci=7, center=False):
    a = Align.MIDDLE_CENTER if center else Align.LEFT
    space.add_text(s, dxfattribs={"height": h, "style": "KR", "color": aci}).set_placement((x,y),align=a)

def box(space, x, y, w, h, aci=7):
    space.add_lwpolyline([(x,y),(x+w,y),(x+w,y+h),(x,y+h)],close=True,dxfattribs={"color":aci})

def tile(space, x, y, w, h, aci, rgb=None):
    mark=space.add_solid([(x,y),(x+w,y),(x,y+h),(x+w,y+h)],dxfattribs={"color":aci})
    if rgb is not None:
        mark.rgb=rgb

def save(doc, name):
    target = root / name
    target.parent.mkdir(parents=True,exist_ok=True)
    doc.saveas(target)
    assert not ezdxf.readfile(target).audit().errors

def main(num, stored, label):
    d,m=drawing()
    put(m, "BAROCAD   /   XREF    0"+str(num), 0, 133, 4, 4)
    put(m, label, 0, 118, 8)
    box(m, 0, 15, 166, 89, 8)
    put(m, "더보기  >  외부참조에서 연결 경로 확인", 0, 0, 4)
    d.add_xref_def(stored,"FLOOR")
    m.add_blockref("FLOOR",(0,0))
    save(d, f"0{num}/Main-{num}.dxf")

def ref(path, label, color):
    d,m=drawing()
    put(m,label,83,68,7,color,True)
    tile(m,55,44,56,7,color)
    save(d, path+"/Base.dxf")

main(1, "old\\Base.dxf", "현재 폴더 우선")
ref("01","현재 폴더",3)
ref("01/old","이전 경로",1)
main(2, "D:\\CAD\\old\\deep\\Base.dxf", "가까운 하위 폴더 우선")
ref("02/floor","하위 한 단계",3)
ref("02/old/deep","하위 두 단계",1)
main(3, "./A/Base.dxf", "같은 깊이의 후보 선택")
ref("03/A","A 구역",2)
ref("03/B","B 구역",4)
d,m=drawing()
put(m,"BAROCAD   /   COLOR",0,235,4,4)
put(m,"도면 색상 비교",0,217,10)
put(m,"기본색   /   ACI 1 - 9",0,198,5)
for i in range(1,10):
    x=(i-1)*20
    tile(m,x,175,17,17,i)
    put(m,str(i),x+8.5,168,4,7,True)
put(m,"색상 번호   /   ACI 10 - 249",0,151,5)
for i in range(10,250):
    x=(i//10-1)*7.5
    y=137-(i%10)*7.5
    tile(m,x,y,7,7,i)
    if i%30==10:
        put(m,str(i),x+3.5,60,3,7,True)
put(m,"직접 지정한 색   /   RGB",0,42,5)
for j,value in enumerate(["FF0000","00A6A6","3958FF","FFA835","081C24","FFFFFF"]):
    x=j*29
    tile(m,x,14,27,20,1,tuple(bytes.fromhex(value)))
    box(m,x,14,27,20,8)
    put(m,"#"+value,x+13.5,7,3.1,7,True)
put(m,"BaroCad  2.1.1",0,-16,3,8)
save(d,"Colors.dxf")

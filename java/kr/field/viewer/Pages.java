// SPDX-License-Identifier: GPL-3.0-or-later
package kr.field.viewer;
import java.io.*;
import java.util.*;
import static java.lang.Math.*;
import static kr.field.viewer.Cad.*;

/** Resolve paper blocks by handle, including inactive layouts in BLOCKS. */
final class Pages {
    final LinkedHashMap<String,Block> blocks=new LinkedHashMap<>();
    final LinkedHashMap<String,Cad> layouts=new LinkedHashMap<>();
    final Map<String,String> owners=new HashMap<>(),names=new HashMap<>(),layerHandles=new HashMap<>();
    final Map<Block,List<RecordView>> views=new HashMap<>();
    static boolean paper(String n){return n.startsWith("*PAPER_SPACE")||n.startsWith("$PAPER_SPACE");}
    Block block(String s){return blocks.computeIfAbsent(s,k->new Block());}
    void register(Cad.Record r){
        String n=key(r.str(2,""));
        if(paper(n)){owners.put(key(r.str(5,"")),n);block(n);}
    }
    void name(Cad.Record r){
        String id="",name="";
        for(int i=0;i<r.n;i++)if(r.tags[i]==330)id=key(r.data[i].trim());else if(r.tags[i]==1)name=unescape(r.data[i].trim());
        if(owners.containsKey(id)&&!name.isEmpty())names.put(owners.get(id),name);
    }
    Block owner(Cad.Record r,Block root){
        String k=owners.get(key(r.str(330,"-")));
        if(k!=null)return block(k);
        String name=unescape(r.str(410,""));
        if(!name.isEmpty()&&!key(name).equals("MODEL")){names.put("@"+name,name);return block("@"+name);}
        return r.integer(67,0)==1?block("*PAPER_SPACE"):root;
    }
    static final class RecordView {
        Tx tr=new Tx();Box area=new Box();
        Set<String> frozen=new HashSet<>();
        int id;boolean unsupported;
    }
    void viewport(Block block,Cad.Record r){
        double w=r.d(40),h=r.d(41),v=r.d(45),x=r.d(10),y=r.d(20);
        if(!(w>0&&h>0&&v>0)||r.integer(68,1)==0||(r.integer(90,0)&131072)!=0)return;
        RecordView a=new RecordView();a.id=r.integer(69,2);
        a.unsupported=r.d(16)!=0||r.d(26)!=0||r.d(36,1)<=0||!r.str(340,"0").equals("0")||(r.integer(90,0)&1)!=0;
        for(int i=0;i<r.n;i++)if(r.tags[i]==331)a.frozen.add(layerHandles.get(key(r.data[i].trim())));
        a.area.add(x-w/2,y-h/2);a.area.add(x+w/2,y+h/2);
        double theta=toRadians(r.d(51)),s=h/v;
        Tx t=a.tr;t.a=t.d=s*cos(theta);t.b=s*sin(theta);t.c=-t.b;
        t.x=x-s*r.d(12)-t.u(r.d(17),r.d(27));t.y=y-s*r.d(22)-t.v(r.d(17),r.d(27));
        views.computeIfAbsent(block,k->new ArrayList<>()).add(a);
    }
    Cad page(Cad model,String name){return name.isEmpty()?model:layouts.getOrDefault(name,model);}
    static String label(Cad c){return c.pageName.isEmpty()?"모형":c.pageName;}
    long used,scanned,points;
    void prepare(Cad model,java.util.function.ToDoubleFunction<String> metrics)throws IOException {
        for(Map.Entry<String,Block> e:blocks.entrySet()){
            Block b=e.getValue();String name=names.getOrDefault(e.getKey(),"배치 "+(layouts.size()+1));
            if(b.a.isEmpty()&&!views.containsKey(b))continue;
            if(layouts.size()>=100||used>230000||points>2000000||scanned>6000000){model.omissions.add("대형 배치 일부");break;}
            Cad p=layouts.getOrDefault(name,new Cad());p.pageName=name;p.encoding=model.encoding;
            p.layers.putAll(model.layers);p.blocks.putAll(model.blocks);p.styles.putAll(model.styles);
            p.widthOf=metrics;p.expand(b,ID,null,null,7,new HashSet<>());used+=p.items.size();points+=p.vertices;
            List<RecordView> list=views.getOrDefault(b,Collections.emptyList());
            boolean hasMain=false;for(RecordView v:list)if(v.id>1)hasMain=true;
            for(RecordView view:list){
                if(view.id==1&&hasMain)continue;
                if(view.unsupported){p.omissions.add("비직사각형 또는 3D 뷰포트");continue;}
                Box area=view.area;Tx t=view.tr;
                Block projected=new Block();boolean full=false;
                for(Item i:model.items){
                    if(++scanned>6000000||used>230000||points>2000000){full=true;break;}
                    if(!view.frozen.isEmpty()&&view.frozen.contains(key(i.layer.name)))continue;
                    double x=t.u(i.cx(),i.cy()),y=t.v(i.cx(),i.cy());
                    double w=(abs(t.a)*i.w()+abs(t.c)*i.h())*.5,h=(abs(t.b)*i.w()+abs(t.d)*i.h())*.5;
                    if(!area.overlaps(x-w,y-h,x+w,y+h))continue;
                    projected.a.add(i);used++;points+=i.path==null?1:i.path.length/2;
                }
                int start=p.items.size();p.expand(projected,t,null,null,7,new HashSet<>());
                for(int k=start;k<p.items.size();k++){
                    Item i=p.items.get(k);i.parents=projected.a.get(k-start).parents;
                    if(i.l<area.l||i.r>area.r||i.b<area.b||i.t>area.t){
                        i.crop=area;i.l=max(i.l,area.l);i.b=max(i.b,area.b);i.r=min(i.r,area.r);i.t=min(i.t,area.t);
                    }
                }
                if(full){p.omissions.add("대형 뷰포트 일부");break;}
            }
            p.widthOf=null;p.blocks.clear();p.root=p.current=null;
            p.warning=model.warning;p.omissions.addAll(model.omissions);p.xrefs.addAll(model.xrefs);
            p.items.removeIf(i->i.l>i.r||i.b>i.t);p.texts.removeIf(i->i.l>i.r||i.b>i.t);
            if(!p.items.isEmpty()){p.index=new Index(p.items.toArray(new Item[0]),0,p.items.size());layouts.put(name,p);}
            model.omissions.addAll(p.omissions);
        }
        blocks.clear();views.clear();owners.clear();names.clear();layerHandles.clear();
    }
}

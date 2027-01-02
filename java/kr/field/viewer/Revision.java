// SPDX-License-Identifier: GPL-3.0-or-later
package kr.field.viewer;
import android.app.*;
import android.content.Intent;
import android.net.Uri;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.io.*;
import static kr.field.viewer.Main.*;

/** A multiset comparison of visible, resolved model entities in world coordinates. */
final class Revision {
    static final int ADD=0xff50ecc1,DEL=0xffff777c,SAME=0xff425470;
    static final class Shape {
        final Cad.Item e;final int hash;final boolean reverse;
        Shape(Cad.Item i){
            e=i;double[] p=i.path;
            reverse=p!=null&&p.length==4&&(p[0]>p[2]||p[0]==p[2]&&p[1]>p[3]);
            int h=Objects.hash(e.layer.name,e.color,e.text,e.style,e.align,e.vertical,e.circle,e.fill);
            for(double v:new double[]{e.x,e.y,e.size,e.angle,e.ratio,e.fit})h=31*h+Long.hashCode(q(v));
            if(p!=null)for(int j=0;j<p.length;j++)h=h*31+Long.hashCode(at(j));
            if(e.crop!=null)for(double v:new double[]{e.crop.l,e.crop.b,e.crop.r,e.crop.t})h=31*h+Long.hashCode(q(v));
            hash=h;
        }
        long q(double v){return Double.doubleToLongBits(Math.rint(v*1e5)/1e5+0.0);}
        long at(int j){return q(e.world(reverse?j^2:j));}
        boolean sameCrop(Cad.Box a,Cad.Box b){
            if(a==b)return true;
            if(a==null||b==null||q(a.l)!=q(b.l)||q(a.r)!=q(b.r)||q(a.b)!=q(b.b)||q(a.t)!=q(b.t))return false;
            // Rectangle ancestors are already folded into the effective bounds.
            Clip u=a instanceof Clip?(Clip)a:null,v=b instanceof Clip?(Clip)b:null;
            while(true){
                while(u!=null&&u.rect)u=u.parent;
                while(v!=null&&v.rect)v=v.parent;
                if(u==v)return true;
                if(u==null||v==null||u.ring.length!=v.ring.length)return false;
                for(int j=0;j<u.ring.length;j++)if(q(u.ring[j])!=q(v.ring[j]))return false;
                u=u.parent;v=v.parent;
            }
        }
        @Override public int hashCode(){return hash;}
        @Override public boolean equals(Object o){
            if(!(o instanceof Shape))return false;
            Shape s=(Shape)o;Cad.Item i=s.e;
            if(hash!=s.hash||!sameCrop(e.crop,i.crop)||!e.layer.name.equals(i.layer.name)||e.color!=i.color||e.align!=i.align||e.vertical!=i.vertical||
               !Objects.equals(e.text,i.text)||!Objects.equals(e.style,i.style)||e.circle!=i.circle||e.fill!=i.fill||
               q(e.size)!=q(i.size)||q(e.x)!=q(i.x)||q(e.y)!=q(i.y)||q(e.angle)!=q(i.angle)||q(e.fit)!=q(i.fit)||q(e.ratio)!=q(i.ratio))return false;
            if(e.path==null||i.path==null)return e.path==i.path;
            if(e.path.length!=i.path.length)return false;
            for(int j=0;j<e.path.length;j++)if(at(j)!=s.at(j))return false;
            return true;
        }
    }
    final Cad result=new Cad();
    final Cad.Layer add=result.layer("추가"),del=result.layer("삭제"),same=result.layer("공통");
    void include(Cad.Item source,Cad.Layer layer,int color){
        Cad.Item i=new Cad.Item();Cad.copyShape(source,i);i.parents=null;i.layer=layer;i.add(source);i.color=color;
        result.items.add(i);layer.count++;if(i.text!=null)result.texts.add(i);
    }
    Revision(Cad old,Cad now)throws IOException{
        if(old.units!=0&&now.units!=0&&old.units!=now.units)throw new IOException("두 도면의 단위가 달라요. 같은 단위로 맞춰 주세요.");
        if(old.items.size()+now.items.size()>360000)throw new IOException("비교할 객체가 너무 많아요. 작은 도면부터 시도해 주세요.");
        Map<Shape,Integer> bag=new LinkedHashMap<>();
        for(Cad.Item i:old.items)if(i.visible()){Shape s=new Shape(i);bag.put(s,bag.getOrDefault(s,0)+1);}
        for(Cad.Item i:now.items)if(i.visible()){
            if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
            Shape s=new Shape(i);int n=bag.getOrDefault(s,0);
            if(n>0){include(i,same,SAME);if(n==1)bag.remove(s);else bag.put(s,n-1);}
            else include(i,add,ADD);
        }
        for(Map.Entry<Shape,Integer> e:bag.entrySet())for(int j=0;j<e.getValue();j++)include(e.getKey().e,del,DEL);
        if(result.items.isEmpty())throw new IOException("비교할 객체가 없어요.");
        result.index=new Cad.Index(result.items.toArray(new Cad.Item[0]),0,result.items.size());
    }
    static void choose(Main a){
        ArrayList<Sources.Sheet> options=new ArrayList<>(a.desk.tabs);options.remove(a.sheet);
        ArrayList<String> labels=new ArrayList<>();labels.add("파일에서 이전 도면 선택");
        for(Sources.Sheet s:options)labels.add(s.label);
        new AlertDialog.Builder(a).setTitle("이전 도면 선택  ·  현재 탭이 신본").setItems(labels.toArray(new String[0]),(d,i)->{
            if(i>0){compare(a,options.get(i-1),null);return;}
            try{a.startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"),COMPARE);}
            catch(Exception ex){a.toast("파일 선택기를 열 수 없어요.");}
        }).setNegativeButton("취소",null).show();
    }
    static void compare(Main a,Sources.Sheet other,Uri uri){
        Sources.Sheet cur=a.sheet;if(cur==null)return;
        AlertDialog wait=new AlertDialog.Builder(a).setMessage("보이는 모형 객체 비교 중…").setNegativeButton("취소",null).show();
        java.util.concurrent.Future<?> job=a.worker.submit(()->{
            try{
                Sources.Sheet old=other;
                if(old==null){
                    android.content.Context ctx=a.getApplicationContext();
                    old=new Sources(ctx,a.face,v->{},(i,o)->Decoder.decode(ctx,i,o)).open(uri,false,null);old.label=a.display(uri);
                }
                Revision r=new Revision(old.model,cur.model);String label=old.label;
                a.runOnUiThread(()->{if(!wait.isShowing())return;wait.dismiss();if(a.sheet==cur&&!a.isDestroyed())r.show(a,label,cur.label);});
            }catch(Throwable ex){a.runOnUiThread(()->{if(wait.isShowing()){wait.dismiss();a.toast(ex instanceof IOException?ex.getMessage():"도면을 비교하지 못했어요.");}});}
        });
        wait.setOnDismissListener(q->job.cancel(true));
    }
    LinearLayout panel(Main a,String old,String now){
        LinearLayout box=a.col();box.setBackgroundColor(BG);a.pad(box,10,10);
        box.addView(a.single("도면 비교  ·  모형",19,INK,true),a.lp(M,38));
        box.addView(a.single("이전   "+old,14,DEL,true),a.lp(M,26));
        box.addView(a.single("현재   "+now,14,ADD,true),a.lp(M,26));
        Board b=new Board(a,a.face);b.legacyColors=true;b.setMode(RenderMode.PRECISE);b.show(result);box.addView(b,a.flex(M,0));
        LinearLayout opts=a.row();box.addView(opts,a.lp(M,54));
        for(Cad.Layer layer:new Cad.Layer[]{add,del,same}){
            int color=layer==add?ADD:layer==del?DEL:INK;
            TextView chip=a.button(layer.name+" "+layer.count,color,MID,()->{});
            chip.setOnClickListener(v->{layer.on=!layer.on;chip.setAlpha(layer.on?1:.45f);b.refresh(true);});
            opts.addView(chip,a.flex(0,42));a.gap(opts,4);
        }
        opts.addView(a.button("맞춤",INK,CARD,b::fit),a.lp(52,42));
        box.addView(a.txt("눌러서 표시 전환  ·  같은 원점과 축척 기준\n켜진 모형 객체만 비교해요. 누락이나 오차가 있을 수 있어요.",12,SUB,false),a.lp(M,W));
        return box;
    }
    void show(Main a,String old,String now){
        Dialog d=new Dialog(a,android.R.style.Theme_Material_NoActionBar);
        LinearLayout panel=panel(a,old,now);panel.addView(a.button("비교 닫기",SEA,CARD,d::dismiss),a.lp(M,48));
        d.setContentView(panel);d.show();
        if(android.os.Build.VERSION.SDK_INT>=30)panel.setOnApplyWindowInsetsListener((v,i)->{
            android.graphics.Insets s=i.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());int p=a.dp(10);
            v.setPadding(s.left+p,s.top+p,s.right+p,s.bottom+p);return i;
        });
        panel.requestApplyInsets();
    }
}

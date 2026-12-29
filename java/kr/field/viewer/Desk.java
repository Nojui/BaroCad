// SPDX-License-Identifier: GPL-3.0-or-later
package kr.field.viewer;
import android.app.*;
import android.content.*;
import android.view.*;
import android.widget.*;
import java.util.*;
import static kr.field.viewer.Main.*;

/** One current view. Tabs only retain bounded document data, never Views or bitmaps. */
final class Desk {
    final Main a;
    final ArrayList<Sources.Sheet> tabs=new ArrayList<>();
    Desk(Main a){this.a=a;}
    boolean busy(){
        if(a.board!=null&&a.board.notes!=null&&a.board.notes.mode!=Notes.VIEW){a.field.leave();return true;}
        return false;
    }
    void add(Sources.Sheet s){
        if(s.model==null)s.model=s.doc;s.label=a.filename;
        for(int i=0;i<tabs.size();i++){
            Sources.Sheet old=tabs.get(i);
            if(s.id.equals(old.id)||s.uri!=null&&Sources.identity(s.uri).equals(Sources.identity(old.uri))){tabs.set(i,s);return;}
        }
        tabs.add(s);
        while(tabs.size()>6||tabs.size()>1&&size()>Math.min(100000000L,Runtime.getRuntime().maxMemory()/3)){
            tabs.remove(0);a.toast("메모리 확보를 위해 첫 탭을 닫았어요.");
        }
    }
    long size(){
        long sum=0;
        for(Sources.Sheet s:tabs){
            sum+=s.model.items.size()*290L+16*s.model.vertices;
            for(Cad p:s.model.pages.layouts.values())sum+=p.items.size()*290L+16*p.vertices;
        }
        return sum;
    }
    void row(LinearLayout into,boolean home){
        if(home&&tabs.isEmpty())return;
        if(home)a.gap(into,8);
        LinearLayout rail=a.row();into.addView(rail,a.lp(M,46));a.pad(rail,home?0:8,0);
        if(!home){
            TextView page=a.button(Pages.label(a.sheet.doc)+" ▾",SEA,MID,this::pages);
            page.setMaxWidth(a.dp(112));a.pad(page,10,0);rail.addView(page,a.lp(W,38));a.gap(rail,6);
        }
        HorizontalScrollView scroller=new HorizontalScrollView(a);scroller.setHorizontalScrollBarEnabled(false);
        rail.addView(scroller,a.flex(0,M));LinearLayout line=a.row();scroller.addView(line);
        for(Sources.Sheet s:tabs){
            boolean current=!home&&a.sheet==s;
            LinearLayout tab=a.row();line.addView(tab,a.lp(W,42));a.gap(line,5);
            tab.setBackground(a.round(current?0xff16443f:CARD,12));
            TextView label=a.single(s.label.replace("예제 · ",""),13,current?SEA:SUB,true);
            label.setMaxWidth(a.dp(153));a.pad(label,9,0);tab.addView(label,a.lp(W,M));
            a.action(label,0,10,()->{if(!current)activate(s,s.doc);});
            tab.addView(a.icon("close","탭 닫기 "+s.label,current?SEA:SUB,()->close(s)),a.lp(38,42));
            if(current)scroller.post(()->scroller.scrollTo(Math.max(0,tab.getRight()-scroller.getWidth()),0));
        }
        if(!home)rail.addView(a.button("책갈피",INK,0,this::pins),a.lp(62,44));
    }
    void close(Sources.Sheet s){
        if(busy())return;
        tabs.remove(s);
        if(a.board==null||tabs.isEmpty()){a.home();return;}
        Sources.Sheet next=a.sheet==s?tabs.get(tabs.size()-1):a.sheet;
        activate(next,next.doc);
    }
    void activate(Sources.Sheet s,Cad doc){
        if(busy())return;
        if(a.board!=null){a.board.savePose();a.hideSearch();a.restoreSolo();}
        s.doc=doc;a.sheet=s;a.filename=s.label;
        a.viewer(doc,new Notes(a,s.localId(),doc.units));
    }
    void pages(){
        Sources.Sheet s=a.sheet;
        ArrayList<Cad> docs=new ArrayList<>();docs.add(s.model);docs.addAll(s.model.pages.layouts.values());
        if(docs.size()==1){a.toast("이 도면에 표시할 배치가 없어요.");return;}
        String[] names=new String[docs.size()];
        for(int i=0;i<docs.size();i++)names[i]=Pages.label(docs.get(i))+(docs.get(i)==s.doc?"   ✓":"");
        new AlertDialog.Builder(a).setTitle("모형과 배치").setItems(names,(d,i)->{
            if(i>0)a.toast("배치에서 측정한 값은 종이 좌표 기준이에요.");
            activate(s,docs.get(i));
        }).setNegativeButton("닫기",null).show();
    }
    static String pose(Board b){return b.cx+","+b.cy+","+b.zoom;}
    void go(String data){
        try{
            Board b=a.board;String[] v=data.split(",");
            double x=Double.parseDouble(v[0]),y=Double.parseDouble(v[1]),z=Double.parseDouble(v[2]);
            if(!Double.isFinite(x+y+z)||z<=0)throw new IllegalArgumentException();
            b.cx=x;b.cy=y;b.zoom=z;b.selection=null;b.invalidate();b.zoomChanged.run();b.savePose();
        }catch(Exception bad){a.toast("저장한 위치를 읽을 수 없어요.");}
    }
    void pins(){
        SharedPreferences p=a.board.notes.pref;
        ArrayList<String> names=new ArrayList<>();
        for(String k:p.getAll().keySet())if(k.startsWith("pin:"))names.add(k.substring(4));
        Collections.sort(names);
        String[] entries=new String[names.size()+1];entries[0]="＋  지금 보이는 위치 저장";
        for(int i=0;i<names.size();i++)entries[i+1]=names.get(i);
        AlertDialog d=new AlertDialog.Builder(a).setTitle("책갈피  ·  "+Pages.label(a.board.doc))
            .setItems(entries,(q,i)->{if(i==0)edit(p,null);else go(p.getString("pin:"+entries[i],""));})
            .setNegativeButton("닫기",null).setNeutralButton("편집 방법",(q,i)->a.toast("책갈피 이름을 길게 누르면 수정하거나 지울 수 있어요.")).create();
        d.getListView().setOnItemLongClickListener((parent,v,i,id)->{
            if(i==0)return false;d.dismiss();edit(p,entries[i]);return true;
        });d.show();
    }
    void edit(SharedPreferences p,String name){
        EditText t=new EditText(a);t.setSingleLine();t.setHint("예) 1층 전기실");t.setText(name);
        t.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(48)});
        AlertDialog.Builder builder=new AlertDialog.Builder(a).setTitle(name==null?"책갈피 저장":"책갈피 편집")
            .setView(t).setNegativeButton("취소",null).setPositiveButton("저장",null);
        if(name!=null)builder.setNeutralButton("삭제",(d,i)->{p.edit().remove("pin:"+name).apply();pins();});
        AlertDialog d=builder.show();
        d.getButton(-1).setOnClickListener(v->{
            String n=t.getText().toString().trim();
            if(n.isEmpty()||!n.equals(name)&&p.contains("pin:"+n)){t.setError("새 이름을 입력하세요.");return;}
            String data=name==null?pose(a.board):p.getString("pin:"+name,"");
            SharedPreferences.Editor w=p.edit();if(name!=null)w.remove("pin:"+name);
            w.putString("pin:"+n,data).apply();d.dismiss();a.toast("책갈피를 저장했어요.");
        });
    }
}

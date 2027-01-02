// SPDX-License-Identifier: GPL-3.0-or-later
package kr.field.viewer;
import android.app.AlertDialog;
import android.net.Uri;
import android.text.*;
import android.view.*;
import android.widget.*;
import java.util.*;
import static kr.field.viewer.Main.*;

/** Keep touch selection separate from measurement, annotation and viewport gestures. */
final class LayerUi {
    static void identify(Main a,Board b,double x,double y,double radius){
        List<Pick> hits=Pick.at(b.doc,x,y,radius,b.zoom);
        if(hits.isEmpty()){a.toast("선이나 문자를 조금 더 가까이 눌러 주세요.");return;}
        LinearLayout box=a.col();a.pad(box,19,13);
        TextView category=a.txt("",13,SEA,true),name=a.txt("",17,INK,true),source=a.txt("",13,SUB,false);
        name.setTextIsSelectable(true);name.setMaxLines(3);name.setEllipsize(TextUtils.TruncateAt.END);
        source.setMaxLines(2);source.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        box.addView(category);box.addView(name);box.addView(source);
        int[] index={0};boolean[] hidden={false};
        LinearLayout nav=a.row();box.addView(nav,a.lp(M,50));a.gap(box,6);
        AlertDialog popup=new AlertDialog.Builder(a).setView(box).create();
        final Cad.Item original=b.selection;
        TextView offset=a.txt("",13,SUB,true);offset.setGravity(Gravity.CENTER);
        TextView change=a.button("레이어 끄기",BLACK,SEA,()->{});
        Runnable update=()->{
            Cad.Item item=hits.get(index[0]).item;Cad.Layer l=item.layer;
            int bar=l.name.lastIndexOf('|');
            name.setText(l.name.substring(bar+1));
            source.setText(bar<0?"현재 도면":"외부참조   "+l.name.substring(0,bar).replace("|","  ›  "));
            category.setText(hidden[0]?"이 레이어를 껐어요":"선택한 레이어");
            change.setText(hidden[0]?"다시 켜기":"레이어 끄기");
            offset.setText((index[0]+1)+" / "+hits.size());
            b.selection=hidden[0]?null:item;b.invalidate();
        };
        for(int delta:new int[]{-1,1}){
            if(delta==1)nav.addView(offset,a.flex(0,44));
            nav.addView(a.button(delta<0?"‹  이전":"다음  ›",SEA,MID,()->{
                index[0]=(index[0]+hits.size()+delta)%hits.size();hidden[0]=!hits.get(index[0]).item.layer.on;update.run();
            }),a.flex(0,42));
        }
        if(hits.size()==1)nav.setVisibility(View.GONE);
        change.setOnClickListener(v->{
            if(a.board!=b){popup.dismiss();return;}
            Cad.Layer l=hits.get(index[0]).item.layer;
            a.restoreSolo();hidden[0]=!hidden[0];l.on=!hidden[0];b.refresh(true);update.run();
        });
        LinearLayout buttons=a.row();box.addView(buttons);
        buttons.addView(a.button("닫기",SUB,0,popup::dismiss),a.lp(49,46));a.gap(buttons,4);
        buttons.addView(a.button("목록 보기",INK,MID,()->{
            popup.dismiss();if(a.board==b)a.layers(hits.get(index[0]).item.layer.name);
        }),a.flex(0,46));
        a.gap(buttons,7);buttons.addView(change,a.flex(0,46));
        popup.setOnDismissListener(d->{b.selection=original;b.invalidate();});
        update.run();popup.show();
        Window window=popup.getWindow();
        if(window!=null){
            window.setDimAmount(0.08f);
            window.setGravity(y>b.cy?Gravity.BOTTOM:Gravity.TOP);
        }
    }
    static void choose(Main a,Sources.Sheet s){
        List<String> names=new ArrayList<>();
        for(Cad.Layer z:s.model.layers.values())names.add(z.name);
        choose(a,s.uri,s.dwgDemo,names,s.model.selected);
    }
    static void choose(Main a,Uri uri,boolean demo,List<String> names,Set<String> previous){
        if(names==null||names.isEmpty()){a.toast("선택할 레이어가 없어요.");return;}
        names.sort(String.CASE_INSENSITIVE_ORDER);
        HashSet<String> picked=new HashSet<>();if(previous!=null)picked.addAll(previous);
        LinearLayout box=a.col();a.pad(box,17,4);
        box.addView(a.txt("선택한 레이어의 객체만 열어요. 나머지는 검색·측정·PDF에서 빠집니다. 원본 파일은 그대로 유지돼요.",13,SUB,false));
        EditText search=new EditText(a);search.setHint("레이어 이름 검색");search.setSingleLine();search.setTextSize(15);
        box.addView(search,a.lp(M,45));
        List<String> rows=new ArrayList<>(names);
        TextView total=a.txt("",13,SEA,true);
        Runnable count=()->total.setText(picked.size()+"개 선택");count.run();
        BaseAdapter adapter=new BaseAdapter(){
            public int getCount(){return rows.size();}
            public Object getItem(int i){return rows.get(i);}
            public long getItemId(int i){return i;}
            public View getView(int i,View v,ViewGroup group){
                String key=rows.get(i);
                CheckBox tick=v instanceof CheckBox?(CheckBox)v:new CheckBox(a);
                tick.setText(key);tick.setTextSize(14);tick.setTextColor(INK);tick.setMinHeight(a.dp(48));
                tick.setChecked(picked.contains(key));
                tick.setOnClickListener(q->{if(tick.isChecked())picked.add(key);else picked.remove(key);count.run();});
                return tick;
            }
        };
        LinearLayout bar=a.row();box.addView(bar,a.lp(M,46));bar.addView(total,a.flex(0,M));
        bar.addView(a.button("결과 선택",SEA,0,()->{picked.addAll(rows);adapter.notifyDataSetChanged();count.run();}),a.lp(85,M));
        bar.addView(a.button("해제",SUB,0,()->{picked.removeAll(rows);adapter.notifyDataSetChanged();count.run();}),a.lp(48,M));
        ListView list=new ListView(a);list.setAdapter(adapter);
        box.addView(list,a.lp(M,Math.max(90,Math.min(365,a.getResources().getConfiguration().screenHeightDp-355))));
        search.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int start,int n,int after){}
            public void onTextChanged(CharSequence s,int start,int n,int count){}
            public void afterTextChanged(Editable s){
                String q=Main.normalized(s.toString());rows.clear();
                for(String k:names)if(Main.normalized(k).contains(q))rows.add(k);
                adapter.notifyDataSetChanged();
            }
        });
        AlertDialog dialog=new AlertDialog.Builder(a).setTitle("레이어 골라 열기").setView(box)
            .setNegativeButton("취소",null).setNeutralButton("전체 열기",(d,i)->a.open(uri,demo))
            .setPositiveButton("선택 열기",null).show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            if(picked.isEmpty()){a.toast("레이어를 하나 이상 골라 주세요.");return;}
            dialog.dismiss();a.openAt(uri,demo,"","",new HashSet<>(picked));
        });
    }
}

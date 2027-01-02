// SPDX-License-Identifier: GPL-3.0-or-later
package kr.field.viewer;

import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.view.*;
import android.widget.*;
import static kr.field.viewer.Main.*;

/** Immutable worker snapshot. Never read mutable UI fields from tile threads. */
final class Appearance {
    final boolean black,mono,deep;
    final int strength;
    static final Appearance DEFAULT=new Appearance(false,false,false,100);
    Appearance(boolean dark,boolean bw,boolean nested,int contrast){
        black=dark;mono=bw;deep=nested;strength=Math.max(10,Math.min(100,contrast));
    }
    static void load(Board b,SharedPreferences p){
        b.light=p.getBoolean("light",false);b.legacyColors=p.getBoolean("legacyColors",false);
        b.style=new Appearance(p.getBoolean("black",false),p.getBoolean("mono",false),
                p.getBoolean("nested",false),p.getInt("strength",100));
    }
    int surface(boolean light,boolean legacy){
        return light?Color.WHITE:black?Color.BLACK:Plotter.background(false,legacy);
    }
    private int mix(int fg,int bg){return (fg*strength+bg*(100-strength)+50)/100;}
    int ink(int rgb,int depth,int background){
        if(strength==100||depth<(deep?2:1))return rgb;
        return Color.rgb(mix(Color.red(rgb),Color.red(background)),mix(Color.green(rgb),Color.green(background)),
                         mix(Color.blue(rgb),Color.blue(background)));
    }
    static void apply(Main a,Board b,int bg,int palette,boolean deep,int strength){
        if(a.board!=b)return;
        b.light=bg==1;b.legacyColors=palette==1;b.style=new Appearance(bg==2,palette==2,deep,strength);
        a.getPreferences(0).edit().putBoolean("light",b.light).putBoolean("black",b.style.black)
          .putBoolean("legacyColors",b.legacyColors).putBoolean("mono",b.style.mono)
          .putInt("strength",b.style.strength).putBoolean("nested",deep).apply();
        b.refresh(false);
    }
    static int bg(Board b){return b.light?1:b.style.black?2:0;}
    static int palette(Board b){return b.style.mono?2:b.legacyColors?1:0;}
    static final String[] modes={"CAD 원색","바로도면","흑백"};
    static final String[] backgrounds={"기본","흰색","검은색"};
    static final class Choices {
        final TextView[] tabs;
        int index;
        Choices(Main a,LinearLayout box,String[] names,int initial){
            LinearLayout strip=a.row();box.addView(strip,a.lp(M,48));tabs=new TextView[names.length];
            for(int i=0;i<tabs.length;i++){
                final int n=i;if(i>0)a.gap(strip,5);
                tabs[i]=a.button(names[i],INK,MID,()->select(a,n));strip.addView(tabs[i],a.flex(0,44));
            }
            select(a,initial);
        }
        void select(Main a,int i){
            index=i;
            for(int k=0;k<tabs.length;k++){
                tabs[k].setSelected(i==k);tabs[k].setTextColor(i==k?BLACK:INK);
                tabs[k].setBackground(a.round(i==k?SEA:MID,11));
            }
        }
    }
    static void show(Main a){
        Board b=a.board;if(b==null)return;
        ScrollView scroll=new ScrollView(a);LinearLayout box=a.col();scroll.addView(box);a.pad(box,20,8);
        box.addView(a.txt("배경",14,SUB,true),a.lp(M,32));
        Choices paper=new Choices(a,box,backgrounds,bg(b));
        a.gap(box,10);box.addView(a.txt("도면 색상",14,SUB,true),a.lp(M,32));
        Choices mode=new Choices(a,box,modes,palette(b));
        box.addView(a.txt("CAD 원색은 ACI와 원본 RGB를 사용해요. 선이 배경에 묻히면 바로도면 색상을 선택하세요.",13,SUB,false));
        a.gap(box,14);
        LinearLayout line=a.row();box.addView(line,a.lp(M,32));
        line.addView(a.txt("외부참조 밝기",14,INK,true),a.flex(0,M));
        TextView level=a.txt(b.style.strength+"%",15,SEA,true);line.addView(level,a.lp(W,M));
        SeekBar slider=new SeekBar(a);slider.setMax(90);slider.setProgress(b.style.strength-10);
        slider.setContentDescription("외부참조 밝기");box.addView(slider,a.lp(M,44));
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(SeekBar v,int value,boolean user){level.setText((value+10)+"%");}
            public void onStartTrackingTouch(SeekBar v){}
            public void onStopTrackingTouch(SeekBar v){}
        });
        CheckBox nested=new CheckBox(a);nested.setText("중첩 참조만 조절");nested.setTextColor(INK);
        nested.setChecked(b.style.deep);box.addView(nested,a.lp(M,46));
        box.addView(a.txt("낮출수록 참조가 옅어져요. 중첩만 선택하면 첫 번째 참조는 그대로 두고 그 안의 참조부터 조절해요. PDF에는 밝기 조절이 적용되지 않아요.",13,SUB,false));
        a.gap(box,12);box.addView(a.txt("적용하면 다음에 열 때도 유지돼요.",13,SEA,false));
        new AlertDialog.Builder(a).setTitle("화면 설정").setView(scroll)
            .setNegativeButton("취소",null)
            .setNeutralButton("기본값 복원",(d,i)->apply(a,b,0,0,false,100))
            .setPositiveButton("적용",(d,i)->apply(a,b,paper.index,mode.index,nested.isChecked(),10+slider.getProgress())).show();
    }
}

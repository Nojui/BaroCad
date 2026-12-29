// SPDX-License-Identifier: GPL-3.0-or-later
package kr.field.viewer;

import android.app.*;
import android.graphics.*;
import android.text.InputType;
import android.view.*;
import android.widget.*;
import java.util.*;
import static kr.field.viewer.Main.*;
import static kr.field.viewer.Notes.*;

/** Compact tool rows leave the whole drawing navigable between measurements. */
final class FieldUi {
    final Main a;
    final Board b;
    final Notes n;
    final LinearLayout strip,tools;
    final TextView headline,sub;
    TextView snapButton;
    FieldUi(Main app,LinearLayout strip,LinearLayout tools){
        a=app;b=a.board;n=b.notes;this.strip=strip;this.tools=tools;
        a.pad(strip,10,0);strip.setBackgroundColor(CARD);
        LinearLayout info=a.col();strip.addView(info,a.flex(0,W));
        headline=a.single("",15,SEA,true);sub=a.single("",12,SUB,false);
        info.addView(headline,a.lp(M,W));info.addView(sub,a.lp(M,W));
        strip.addView(a.icon("close","도구 닫기",SUB,this::leave),a.lp(44,44));
        strip.setVisibility(View.GONE);n.changed=this::status;standard();
    }
    void standard(){
        strip.setVisibility(View.GONE);tools.removeAllViews();a.pad(tools,2,0);
        tools.addView(a.menu("fit","전체",()->{a.hideSearch();b.fit();}),a.flex(0,M));
        tools.addView(a.menu("find","찾기",a::showSearch),a.flex(0,M));
        tools.addView(a.menu("layer","레이어",a::layers),a.flex(0,M));
        tools.addView(a.menu("measure","측정",()->start(DIST)),a.flex(0,M));
        tools.addView(a.menu("pen","손글씨",()->start(PEN)),a.flex(0,M));
        tools.addView(a.menu("more","더보기",a::more),a.flex(0,M));
    }
    void leave(){
        if(n.draft!=null&&n.draft.n>0){
            new AlertDialog.Builder(a).setTitle("측정을 끝낼까요?").setMessage("저장하지 않은 점이 있어요.")
                    .setNegativeButton("계속 측정",null).setNeutralButton("버리기",(d,w)->start(VIEW))
                    .setPositiveButton("저장 후 닫기",(d,w)->{if(save())start(VIEW);}).show();
        }else start(VIEW);
    }
    TextView item(String label,int color,boolean fill,Runnable fn){
        LinearLayout cell=a.col();
        cell.setGravity(Gravity.CENTER);
        TextView t=a.txt(label,13,color,true);t.setMaxLines(1);t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        t.setGravity(Gravity.CENTER);
        cell.addView(t,a.lp(W,W));
        a.action(cell,fill?SEA:0,12,fn);
        cell.setContentDescription(label);
        tools.addView(cell,a.flex(0,46));return t;
    }
    void start(int mode){
        if(mode!=VIEW&&b.empty()){a.toast("보이는 도면이 없어요. 레이어나 외부참조를 확인하세요.");return;}
        a.hideSearch();n.mode(mode);b.invalidate();
        if(mode==VIEW){standard();return;}
        strip.setVisibility(View.VISIBLE);row();status();
    }
    void measureMode(int target){
        if(n.mode==target)return;
        n.mode=target;n.draft.type=target;n.draft.color=target==AREA?0xffffbf45:0xff42dfbf;
        row();status();b.invalidate();
    }
    void row(){
        tools.removeAllViews();a.pad(tools,5,0);
        if(n.mode==DIST||n.mode==AREA){
            item("거리",n.mode==DIST?SEA:SUB,false,()->measureMode(DIST));
            item("면적",n.mode==AREA?SEA:SUB,false,()->measureMode(AREA));
            item("단위",n.factor==0?AMBER:INK,false,this::units);
            snapButton=item("스냅",n.snap?SEA:SUB,false,()->{
                n.snap=!n.snap;n.pref.edit().putBoolean("snap",n.snap).apply();
                snapButton.setTextColor(n.snap?SEA:SUB);n.hint=n.snap?"스냅 켬":"스냅 끔";status();
                a.toast(n.snap?"선 끝, 중점, 원 중심에 맞춰요.":"스냅을 껐어요.");
            });
            item("취소",INK,false,()->{n.undo();n.notifyUI(b);});
            tools.getChildAt(4).setContentDescription("마지막 점 취소");
            item("저장",BLACK,true,()->save());
        }else{
            item(n.mode==PEN?"지우개":"펜",INK,false,()->start(n.mode==PEN?RUBBER:PEN));
            item("● 색상",n.color,false,this::colors);
            item("되돌림",INK,false,()->{n.undo();n.notifyUI(b);});
            item("다시",INK,false,()->{n.redo();n.notifyUI(b);});
            item("완료",BLACK,true,this::leave);
        }
    }
    void status(){
        if(n.mode==VIEW)return;
        if(n.draft==null){
            headline.setTextColor(SEA);
            headline.setText(n.mode==PEN?"손글씨  ·  자동 저장":"지우개  ·  선 단위로 지우기");
            sub.setText("한 손가락으로 "+(n.mode==PEN?"쓰기":"지우기")+"   /   두 손가락으로 이동·확대");
            return;
        }
        Mark m=n.draft;
        boolean area=m.type==AREA;
        String title=area?"면적":"거리";
        if(m.n<(area?6:4)){
            headline.setText(title+"  ·  "+(m.n==0?"첫 점을 찍어 주세요":"다음 점을 찍어 주세요"));
        }else{
            headline.setText(title+"  "+result(m,n.factor)+(area?"   ·   둘레 "+distance(m.length(),n.factor):""));
        }
        headline.setTextColor(area?AMBER:SEA);
        sub.setText((m.n/2)+"점  ·  "+(n.calibrated?"보정됨":unitLabel(n.factor))+"  ·  "+
            (!n.hint.isEmpty()?n.hint:area?"둘레 순서로 탭 · 자동 닫힘":"탭으로 점 추가 · 밀어서 이동"));
    }
    boolean save(){
        Mark m=n.draft;
        if(m==null)return false;
        String reason=n.commit();if(!reason.isEmpty()){a.toast(reason);return false;}
        a.toast(result(m,n.factor)+" 저장됨");n.notifyUI(b);return true;
    }
    void units(){
        ArrayList<String> options=new ArrayList<>();
        options.add("도면에 기록된 단위  ·  "+unitLabel(n.original));
        Collections.addAll(options,UNITS);
        boolean can=n.mode==DIST&&n.draft!=null&&n.draft.length()>0;
        options.add(can?"지금 찍은 거리로 보정":"거리 보정 방법");
        new AlertDialog.Builder(a).setTitle("도면 1단위의 길이")
            .setItems(options.toArray(new String[0]),(d,i)->{
                if(i==options.size()-1){
                    if(can)calibrate();
                    else new AlertDialog.Builder(a).setTitle("길이 보정").setMessage("거리 모드에서 실제 길이를 아는 구간의 양 끝을 찍고 단위 → 지금 찍은 거리로 보정을 선택하세요. 보정은 현재 도면의 모든 측정값에 적용돼요.").setPositiveButton("확인",null).show();
                }else{
                    n.units(i==0?n.original:SCALES[i-1],false);n.hint="";n.notifyUI(b);
                    a.toast("전체 측정값에 적용  ·  "+unitLabel(n.factor));
                }
            }).setNegativeButton("취소",null).show();
    }
    void calibrate(){
        EditText e=new EditText(a);e.setInputType(InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_FLAG_DECIMAL);
        e.setSingleLine();e.setHint("실제 길이 (mm)");
        LinearLayout form=a.col();a.pad(form,22,2);form.addView(e,a.lp(M,54));
        double length=n.draft.length();
        AlertDialog dialog=new AlertDialog.Builder(a).setTitle("기준 길이로 보정")
            .setMessage("지금 찍은 구간의 실제 길이를 mm로 입력하세요. 예를 들어 6m라면 6000을 입력하세요. 저장한 측정값도 함께 바뀌어요.")
            .setView(form).setNegativeButton("취소",null).setPositiveButton("보정",null).show();
        dialog.getButton(-1).setOnClickListener(v->{
            try{
                double factor=Double.parseDouble(e.getText().toString())*.001/length;
                if(!(factor>0&&Double.isFinite(factor)))throw new IllegalArgumentException();
                n.units(factor,true);n.hint="길이 보정";n.notifyUI(b);dialog.dismiss();
            }catch(Exception ex){e.setError("0보다 큰 길이를 입력하세요.");}
        });
    }
    void colors(){
        LinearLayout palette=a.row();a.pad(palette,15,14);
        AlertDialog dialog=new AlertDialog.Builder(a).setTitle("펜 색상").setView(palette).setNegativeButton("취소",null).create();
        for(int i=0;i<COLORS.length;i++){
            int color=COLORS[i];TextView t=a.button("●",color,color==n.color?MID:0,()->{
                n.color=color;dialog.dismiss();start(PEN);
            });t.setTextSize(30);t.setContentDescription(new String[]{"빨강","노랑","청록","파랑"}[i]);palette.addView(t,a.flex(0,64));
        }
        dialog.show();
    }
    void records(){
        if(n.saved.isEmpty()){a.toast("저장한 측정이나 손글씨가 없어요.");return;}
        ArrayList<Mark> list=new ArrayList<>(n.saved);Collections.reverse(list);
        String[] labels=new String[list.size()];
        for(int i=0;i<list.size();i++){
            Mark m=list.get(i);labels[i]=(list.size()-i)+"    "+(m.type==PEN?"손글씨":(m.type==DIST?"거리   ":"면적   ")+result(m,n.factor));
        }
        new AlertDialog.Builder(a).setTitle("측정 및 손글씨  "+list.size()).setItems(labels,(d,i)->{
            Mark m=list.get(i);
            new AlertDialog.Builder(a).setTitle(labels[i]).setPositiveButton("위치 보기",(q,w)->{
                n.visible=true;b.jump(m);
            }).setNegativeButton("취소",null).setNeutralButton("삭제",(q,w)->{
                n.remove(m);b.invalidate();a.toast("기록 한 개를 지웠어요.");
            }).show();
        }).setNegativeButton("닫기",null).setNeutralButton("모두 지우기",(d,w)->{
            new AlertDialog.Builder(a).setTitle("현재 도면의 기록을 모두 지울까요?")
                    .setMessage("저장한 측정과 손글씨가 삭제돼요. 원본은 그대로 남아요.")
                    .setNegativeButton("취소",null).setPositiveButton("모두 삭제",(q,k)->{n.clear();b.invalidate();}).show();
        }).setPositiveButton(n.visible?"모두 숨기기":"모두 표시",(d,w)->{n.visible=!n.visible;b.invalidate();}).show();
    }
}

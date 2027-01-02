// SPDX-License-Identifier: GPL-3.0-or-later
package kr.field.viewer;

import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.text.*;
import android.text.style.*;
import android.view.*;
import android.widget.*;

/** The detail preference is separate from CAD colours, line weights and PDF output. */
enum RenderMode {
    FAST("고속","미리 그린 화면을 사용해 이동 속도를 우선해요. 확대할 때 잠시 흐려질 수 있어요."),
    BALANCED("균형","주변을 미리 그리고 확대·축소 중에도 선명도를 보완해요."),
    PRECISE("정밀","움직일 때도 도형을 직접 그려요. 큰 도면에서는 느려질 수 있어요.");

    private static final String KEY="renderMode";
    final String label,description;
    RenderMode(String label,String description){this.label=label;this.description=description;}

    static RenderMode load(SharedPreferences preferences){
        // The old 'accelerated' flag had no balanced option. Start with the new default once.
        String id=preferences.getString(KEY,"");
        for(RenderMode m:values())if(m.name().equals(id))return m;
        return BALANCED;
    }
    private CharSequence rowText(){
        SpannableStringBuilder text=new SpannableStringBuilder(label);
        text.setSpan(new StyleSpan(Typeface.BOLD),0,text.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        if(this==BALANCED)text.append("  ·  기본");
        int title=text.length();
        text.setSpan(new ForegroundColorSpan(this==BALANCED?Main.SEA:Main.INK),0,title,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        text.append("\n").append(description);
        text.setSpan(new RelativeSizeSpan(.85f),title+1,text.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        text.setSpan(new ForegroundColorSpan(Main.SUB),title+1,text.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return text;
    }
    static void show(Main a){
        Board b=a.board;if(b==null)return;
        RenderMode[] modes=values();
        ArrayAdapter<RenderMode> rows=new ArrayAdapter<RenderMode>(a,android.R.layout.simple_list_item_single_choice,modes){
            @Override public View getView(int position,View recycled,ViewGroup parent){
                CheckedTextView row=(CheckedTextView)super.getView(position,recycled,parent);
                row.setSingleLine(false);row.setMaxLines(Integer.MAX_VALUE);row.setEllipsize(null);
                row.setTextSize(16);row.setLineSpacing(a.dp(2),1f);row.setGravity(Gravity.CENTER_VERTICAL|Gravity.START);
                row.setText(modes[position].rowText());a.pad(row,20,13);
                row.setLayoutParams(new AbsListView.LayoutParams(Main.M,Main.W));
                return row;
            }
        };
        new AlertDialog.Builder(a).setTitle("도면 표시 성능")
            .setSingleChoiceItems(rows,b.mode.ordinal(),(d,i)->{
                d.dismiss();if(a.board!=b)return;
                RenderMode mode=modes[i];
                a.getPreferences(0).edit().putString(KEY,mode.name()).apply();
                b.setMode(mode);
            }).setNegativeButton("닫기",null).show();
    }
}

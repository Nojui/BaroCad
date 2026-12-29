// SPDX-License-Identifier: GPL-3.0-or-later
package kr.field.viewer;

import android.app.*;
import android.content.*;
import android.net.Uri;
import android.text.*;
import android.view.*;
import android.widget.*;
import java.util.*;
import static kr.field.viewer.Main.*;

/** Folder grants, bookmarks and recently opened documents have independent lifetimes. */
final class Shelf {
    final Main a;
    final SharedPreferences stars,trees;
    Sources.Directory active;
    AlertDialog browser;
    Shelf(Main main){
        a=main;stars=a.getSharedPreferences("stars",0);trees=a.getSharedPreferences("trees",0);
    }
    boolean keep(Uri u){
        Uri t=Sources.tree(u);Uri grant=t==null?u:t;
        try{a.getContentResolver().takePersistableUriPermission(grant,Intent.FLAG_GRANT_READ_URI_PERMISSION);return true;}
        catch(Exception ignored){}
        for(UriPermission p:a.getContentResolver().getPersistedUriPermissions())if(p.getUri().equals(grant)&&p.isReadPermission())return true;
        return false;
    }
    void releaseIfUnused(String s){
        if(s==null||stars.contains(s)||trees.contains(s)||Sources.tree(Uri.parse(s))!=null)return;
        if(a.getSharedPreferences("refs",0).getAll().containsValue(s))return;
        for(int i=0;i<12;i++)if(s.equals(a.prefs.getString("uri"+i,"")))return;
        a.release(Uri.parse(s));
    }
    String bookmark(Uri u){
        if(u==null)return null;String id=Sources.identity(u);
        for(String s:stars.getAll().keySet())if(Sources.identity(Uri.parse(s)).equals(id))return s;
        return null;
    }
    void toggle(Uri uri,String name){
        String current=bookmark(uri);
        if(current==null){
            boolean held=keep(uri);stars.edit().putString(uri.toString(),name).apply();
            a.toast(held?"즐겨찾기에 추가했어요.":"추가했어요. 나중에 파일을 다시 지정해야 할 수 있어요.");
        }else{stars.edit().remove(current).apply();releaseIfUnused(current);a.toast("즐겨찾기에서 뺐어요.");}
    }
    void starButton(LinearLayout box,Uri uri,String label,Runnable after){
        box.removeAllViews();
        if(uri==null)return;
        boolean star=bookmark(uri)!=null;
        Glyph g=a.icon(star?"starred":"star",star?"즐겨찾기 해제":"즐겨찾기 추가",star?AMBER:SUB,()->{
            toggle(uri,label);starButton(box,uri,label,after);if(after!=null)after.run();
        });
        box.addView(g,a.lp(44,44));
    }
    ArrayList<String> ordered(SharedPreferences source){
        ArrayList<String> list=new ArrayList<>(source.getAll().keySet());
        list.sort((one,two)->source.getString(one,"").compareToIgnoreCase(source.getString(two,"")));return list;
    }
    void home(LinearLayout root){
        LinearLayout open=a.row();root.addView(open,a.lp(M,55));
        LinearLayout choose=a.row();choose.setGravity(Gravity.CENTER);open.addView(choose,a.flex(0,55));
        choose.addView(new Glyph(a,"open",BLACK),a.lp(22,22));a.gap(choose,8);choose.addView(a.txt("도면 열기",16,BLACK,true),a.lp(W,W));
        a.action(choose,SEA,15,a::pick);a.gap(open,10);
        LinearLayout folder=a.row();folder.setGravity(Gravity.CENTER);open.addView(folder,a.flex(0,55));
        folder.addView(new Glyph(a,"folder",SEA),a.lp(22,22));a.gap(folder,8);folder.addView(a.txt("폴더 추가",16,INK,true),a.lp(W,W));
        a.action(folder,MID,15,this::pick);
        a.gap(root,8);root.addView(a.button("폴더 전체 문자 검색  ·  미리보기",SEA,MID,()->a.catalog.prompt(null)),a.lp(M,48));
        a.desk.row(root,true);
        a.gap(root,8);LinearLayout demo=a.row();root.addView(demo,a.lp(M,42));
        demo.addView(a.button("DWG 예제",SUB,CARD,()->a.open(null,true)),a.flex(0,42));a.gap(demo,10);
        demo.addView(a.button("DXF 예제",SUB,CARD,()->a.open(null,false)),a.flex(0,42));
        if(!trees.getAll().isEmpty()){
            a.gap(root,14);
            LinearLayout header=a.row();root.addView(header,a.lp(M,40));
            header.addView(a.txt("도면 폴더",16,INK,true),a.flex(0,W));
            header.addView(a.button("관리",SUB,0,this::manage),a.lp(55,40));
            for(String t:ordered(trees)){
                LinearLayout row=a.row();root.addView(row,a.lp(M,52));a.pad(row,12,0);
                row.addView(new Glyph(a,"open",SEA),a.lp(22,22));a.gap(row,10);
                row.addView(a.single(trees.getString(t,"도면 폴더"),15,INK,false),a.flex(0,W));
                row.addView(new Glyph(a,"next",SUB),a.lp(18,18));a.action(row,CARD,12,()->scan(Uri.parse(t),false));a.gap(root,5);
            }
        }
        if(!stars.getAll().isEmpty()){
            a.gap(root,12);root.addView(a.txt("즐겨찾기",16,INK,true),a.lp(M,43));
            int count=0;
            for(String s:ordered(stars)){
                if(++count>5)break;
                addRow(root,Uri.parse(s),stars.getString(s,"도면"));
            }
            if(count>5)root.addView(a.button("즐겨찾기 전체 보기  ·  "+stars.getAll().size(),SEA,CARD,()->{
                Sources.Directory d=new Sources.Directory(null,"즐겨찾기");
                for(String k:ordered(stars))d.add(new Sources.Entry(Uri.parse(k),stars.getString(k,"도면")));browse(d);
            }),a.lp(M,44));
        }
        a.gap(root,12);LinearLayout recent=a.row();root.addView(recent,a.lp(M,46));
        recent.addView(a.txt("최근 도면",16,INK,true),a.flex(0,W));
        if(a.prefs.contains("uri0")){
            recent.addView(a.button("목록 지우기",SUB,0,a::clearHistory),a.lp(92,44));
            for(int i=0;i<12;i++){
                String s=a.prefs.getString("uri"+i,null);if(s==null)break;
                addRow(root,Uri.parse(s),a.prefs.getString("name"+i,"도면"));
            }
        }else{
            TextView t=a.txt("열어 본 도면이 여기에 표시돼요.",14,SUB,false);t.setGravity(Gravity.CENTER);root.addView(t,a.lp(M,55));
        }
        a.gap(root,14);
    }
    void addRow(LinearLayout root,Uri uri,String title){
        LinearLayout row=a.row();root.addView(row,a.lp(M,55));a.action(row,0,10,()->a.open(uri));
        TextView type=a.txt(Sources.norm(title).endsWith(".dxf")?"DXF":"DWG",11,SEA,true);type.setGravity(Gravity.CENTER);type.setBackground(a.round(MID,7));
        if(a.catalog.preview(uri).isFile()){
            ImageView pic=new ImageView(a);row.addView(pic,a.lp(60,42));a.catalog.bind(pic,uri);
        }else row.addView(type,a.lp(42,31));a.gap(row,10);row.addView(a.single(title,15,INK,false),a.flex(0,W));
        LinearLayout button=a.row();row.addView(button,a.lp(44,44));starButton(button,uri,title,a::home);
        View line=new View(a);line.setBackgroundColor(LINE);root.addView(line,a.lp(M,1));
    }
    void pick(){
        Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION|Intent.FLAG_GRANT_PREFIX_URI_PERMISSION);
        try{a.startActivityForResult(i,TREE);}catch(Exception ex){a.toast("폴더 선택기를 열 수 없어요.");}
    }
    void manage(){
        ArrayList<String> keys=ordered(trees);String[] labels=new String[keys.size()];
        for(int i=0;i<labels.length;i++)labels[i]=trees.getString(keys.get(i),"");
        new AlertDialog.Builder(a).setTitle("연결을 해제할 폴더").setItems(labels,(d,k)->{
            Uri tree=Uri.parse(keys.get(k));
            new AlertDialog.Builder(a).setTitle("폴더 연결을 해제할까요?")
                .setMessage("원본 도면과 기록은 보관돼요. 이 폴더로 연결한 즐겨찾기와 외부참조를 열려면 폴더를 다시 추가해야 할 수 있어요.")
                .setNegativeButton("취소",null).setPositiveButton("연결 해제",(x,y)->{
                    trees.edit().remove(tree.toString()).apply();a.release(tree);
                    if(active!=null&&tree.equals(active.tree))active=null;a.home();
                }).show();
        }).setNegativeButton("닫기",null).show();
    }
    void scan(Uri tree,boolean forRefs){
        if(tree==null||!"content".equals(tree.getScheme()))return;
        keep(tree);
        AlertDialog progress=new AlertDialog.Builder(a).setTitle("하위 폴더까지 찾는 중").setView(new ProgressBar(a)).setNegativeButton("취소",null).show();
        a.worker.submit(()->{
            try{
                Sources.Directory dir=Sources.Directory.scan(a,tree);
                a.runOnUiThread(()->{
                    if(a.isDestroyed()||!progress.isShowing())return;
                    progress.dismiss();trees.edit().putString(tree.toString(),dir.name).apply();active=dir;
                    if(forRefs&&a.sheet!=null){
                        a.getSharedPreferences("refdirs",0).edit().putString(Sources.key(Sources.identity(a.sheet.uri)),tree.toString()).apply();
                        a.reload();
                    }else{a.home();browse(dir);}
                });
            }catch(Exception x){a.runOnUiThread(()->{if(!a.isDestroyed()&&progress.isShowing()){progress.dismiss();a.toast("폴더를 읽을 수 없어요. 폴더를 다시 지정하세요.");}});}
        });
    }
    void browse(Sources.Directory dir){
        LinearLayout content=a.col();a.pad(content,17,6);
        EditText filter=new EditText(a);filter.setHint("파일 또는 경로 검색");filter.setSingleLine();filter.setTextSize(15);
        content.addView(filter,a.lp(M,46));
        TextView count=a.txt("",12,dir.partial?AMBER:SUB,false);content.addView(count,a.lp(M,30));
        ListView list=new ListView(a);list.setDividerHeight(0);content.addView(list,a.lp(M,Math.min(470,Math.max(120,a.getResources().getConfiguration().screenHeightDp-270))));
        ArrayList<Sources.Entry> shown=new ArrayList<>(dir.entries);
        BaseAdapter adapter=new BaseAdapter(){
            public int getCount(){return shown.size();}
            public Object getItem(int i){return shown.get(i);}
            public long getItemId(int i){return i;}
            public View getView(int i,View reuse,ViewGroup parent){
                Sources.Entry f=shown.get(i);
                LinearLayout row;
                if(reuse==null){
                    row=a.row();LinearLayout title=a.col();row.addView(title,a.flex(0,W));
                    title.addView(a.single("",15,INK,true),a.lp(M,W));title.addView(a.single("",12,SUB,false),a.lp(M,W));
                    row.addView(a.row(),a.lp(44,44));row.addView(new ImageView(a),a.lp(58,41));row.setMinimumHeight(a.dp(61));
                }else row=(LinearLayout)reuse;
                LinearLayout title=(LinearLayout)row.getChildAt(0);
                ((TextView)title.getChildAt(0)).setText(f.name);
                ((TextView)title.getChildAt(1)).setText(f.path.contains("/")?f.path.substring(0,f.path.lastIndexOf('/')):dir.name);
                starButton((LinearLayout)row.getChildAt(1),f.uri,f.name,null);
                ImageView img=(ImageView)row.getChildAt(2);a.catalog.bind(img,f.uri);
                img.setVisibility(a.catalog.preview(f.uri).isFile()?View.VISIBLE:View.GONE);
                a.action(row,0,8,()->{browser.dismiss();a.open(f.uri);});
                return row;
            }
        };
        list.setAdapter(adapter);
        Runnable update=()->{
            count.setText(shown.size()+"개  /  전체 "+dir.entries.size()+"개"+(dir.partial?"  ·  일부 폴더 생략":""));
            adapter.notifyDataSetChanged();
        };update.run();
        filter.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int x,int y,int z){}
            public void onTextChanged(CharSequence s,int x,int y,int z){}
            public void afterTextChanged(Editable s){
                String q=normalized(s.toString());shown.clear();for(Sources.Entry f:dir.entries)if(normalized(f.path).contains(q))shown.add(f);update.run();
            }
        });
        AlertDialog.Builder maker=new AlertDialog.Builder(a).setTitle(dir.name).setView(content).setNegativeButton("닫기",null);
        if(dir.tree!=null)maker.setNeutralButton("새로고침",(d,i)->scan(dir.tree,false))
            .setPositiveButton("문자·미리보기",(d,i)->a.catalog.prompt(dir.tree));
        browser=maker.show();
        browser.setOnDismissListener(d->{browser=null;if(a.board==null&&a.loading==null&&!a.isDestroyed())a.home();});
    }
}

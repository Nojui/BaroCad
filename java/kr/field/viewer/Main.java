// SPDX-License-Identifier: GPL-3.0-or-later
package kr.field.viewer;
import android.app.*;
import android.content.*;
import android.database.Cursor;
import android.graphics.*;
import android.graphics.drawable.*;
import android.net.Uri;
import android.os.*;
import android.provider.OpenableColumns;
import android.text.*;
import android.view.*;
import android.view.inputmethod.*;
import android.widget.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;

public final class Main extends Activity {
    static final int BG=0xff0b1420,CARD=0xff142536,MID=0xff203749,LINE=0xff243845,
            INK=0xffeff6fc,SEA=0xff55e3c1,SUB=0xffa8bccd,AMBER=0xffffce7a,BLACK=0xff082b2c;
    static final int M=-1,W=-2,OPEN=16,TREE=17,ATTACH=18,PDF=19,FONT=20,COMPARE=21;
    Desk desk;Catalog catalog;Fonts fonts;
    Shelf shelf;Exchange exchange;FieldUi field;Sources.Sheet sheet;
    final Map<Cad.Layer,Boolean> beforeSolo=new HashMap<>();
    LinearLayout root,findbar;
    FrameLayout base;
    TextView title,subtitle,scale,hitCount;
    EditText search;
    Board board;
    Typeface face;
    SharedPreferences prefs;
    String filename;
    final ExecutorService worker=Executors.newSingleThreadExecutor();
    Future<?> loading;
    int request,idx;
    final ArrayList<Cad.Item> found=new ArrayList<>();
    int dp(int n){return (int)(getResources().getDisplayMetrics().density*n+.5f);}
    LinearLayout row(){LinearLayout l=new LinearLayout(this);l.setGravity(Gravity.CENTER_VERTICAL);return l;}
    LinearLayout col(){LinearLayout v=new LinearLayout(this);v.setOrientation(LinearLayout.VERTICAL);return v;}
    LinearLayout.LayoutParams lp(int w,int h){return new LinearLayout.LayoutParams(w<0?w:dp(w),h<0?h:dp(h));}
    LinearLayout.LayoutParams flex(int w,int h){LinearLayout.LayoutParams q=lp(w,h);q.weight=1;return q;}
    void gap(LinearLayout v,int d){v.addView(new Space(this),lp(d,d));}
    void pad(View v,int x,int y){v.setPadding(dp(x),dp(y),dp(x),dp(y));}
    TextView txt(String s,int sp,int ink,boolean bold){
        TextView t=new TextView(this);t.setText(s);t.setTextSize(sp);t.setTextColor(ink);
        if(bold)t.setTypeface(Typeface.DEFAULT,Typeface.BOLD);
        t.setGravity(Gravity.CENTER_VERTICAL);t.setIncludeFontPadding(true);return t;
    }
    TextView single(String s,int sp,int ink,boolean bold){
        TextView t=txt(s,sp,ink,bold);t.setSingleLine(true);t.setEllipsize(TextUtils.TruncateAt.MIDDLE);return t;
    }
    GradientDrawable round(int color,int radius){
        GradientDrawable bg=new GradientDrawable();bg.setColor(color);bg.setCornerRadius(dp(radius));return bg;
    }
    void action(View v,int bg,int radius,Runnable r){
        v.setBackground(new RippleDrawable(android.content.res.ColorStateList.valueOf(0x386ebcbb),round(bg,radius),round(0xffffffff,radius)));
        v.setOnClickListener(x->r.run());v.setFocusable(true);
    }
    TextView button(String label,int text,int bg,Runnable r){
        TextView t=single(label,14,text,true);t.setGravity(Gravity.CENTER);action(t,bg,12,r);return t;
    }
    Glyph icon(String name,String desc,int color,Runnable r){
        Glyph g=new Glyph(this,name,color);g.setContentDescription(desc);pad(g,11,11);action(g,0,12,r);return g;
    }
    LinearLayout menu(String name,String desc,Runnable r){
        LinearLayout v=col();v.setGravity(Gravity.CENTER);v.addView(new Glyph(this,name,INK),lp(23,23));
        gap(v,3);v.addView(single(desc,12,SUB,false),lp(W,W));action(v,0,12,r);return v;
    }
    void toast(String s){Toast.makeText(this,s,Toast.LENGTH_SHORT).show();}
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        prefs=getSharedPreferences("baro",MODE_PRIVATE);shelf=new Shelf(this);exchange=new Exchange(this);
        desk=new Desk(this);catalog=new Catalog(this);fonts=new Fonts(this);
        face=Typeface.createFromAsset(getAssets(),"NanumGothic-Regular.ttf");
        base=new FrameLayout(this);base.setBackgroundColor(BG);
        if(Build.VERSION.SDK_INT>=30)getWindow().setDecorFitsSystemWindows(false);
        base.setOnApplyWindowInsetsListener((v,in)->{
            if(Build.VERSION.SDK_INT>=30){
                android.graphics.Insets p=in.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout()|WindowInsets.Type.ime());
                v.setPadding(p.left,p.top,p.right,p.bottom);
            }
            return in;
        });
        setContentView(base);base.requestApplyInsets();
        File[] files=getCacheDir().listFiles();
        if(files!=null)for(File f:files)if(f.getName().startsWith("baro-")&&f.lastModified()<System.currentTimeMillis()-600000)f.delete();
        home();fromIntent(getIntent());
    }
    @Override protected void onNewIntent(Intent i){super.onNewIntent(i);setIntent(i);fromIntent(i);}
    void fromIntent(Intent i){
        if(i!=null&&Intent.ACTION_VIEW.equals(i.getAction())&&i.getData()!=null&&"content".equals(i.getScheme()))open(i.getData());
    }
    @Override protected void onPause(){if(board!=null)board.savePose();super.onPause();}
    @Override protected void onDestroy(){
        request++;worker.shutdownNow();
        if(exchange!=null)exchange.dismissFolderPrompt();
        if(catalog!=null)catalog.pictures.shutdownNow();
        super.onDestroy();
    }
    @Override public void onBackPressed(){
        if(loading!=null){cancel();return;}
        if(board!=null){
            if(board.pickNext){board.pickNext=false;toast("레이어 선택을 취소했어요.");return;}
            if(field!=null&&board.notes.mode!=Notes.VIEW)field.leave();else if(findbar.getVisibility()==View.VISIBLE)hideSearch();else home();
        }else super.onBackPressed();
    }
    void home(){
        exchange.dismissFolderPrompt();
        if(board!=null){board.savePose();restoreSolo();}
        sheet=null;field=null;beforeSolo.clear();
        if(search!=null)keyboard(false);
        base.removeAllViews();board=null;findbar=null;search=null;title=subtitle=hitCount=scale=null;found.clear();filename=null;
        ScrollView scroll=new ScrollView(this);scroll.setFillViewport(true);base.addView(scroll);
        root=col();pad(root,22,16);scroll.addView(root,new ScrollView.LayoutParams(M,W));
        LinearLayout head=row();root.addView(head,lp(M,50));head.addView(new Glyph(this,"mark",SEA),lp(33,33));
        gap(head,9);head.addView(single("바로도면",23,INK,true),flex(0,W));
        head.addView(button("글꼴",SEA,0,fonts::show),lp(50,46));
        head.addView(icon("i","사용법과 라이선스",SUB,this::about),lp(46,46));
        gap(root,12);
        LinearLayout intro=col();intro.setBackground(round(0xff112539,20));pad(intro,12,14);
        root.addView(intro,lp(M,W));
        intro.addView(new Glyph.Blueprint(this),lp(M,112));
        gap(intro,12);
        LinearLayout meta=row();pad(meta,8,0);intro.addView(meta,lp(M,27));
        meta.addView(single("DWG  /  DXF",14,INK,true),flex(0,W));
        meta.addView(single("오프라인  ·  읽기 전용",12,SEA,true),lp(W,W));
        gap(root,16);
        shelf.home(root);
    }
    void clearHistory(){
        new AlertDialog.Builder(this).setTitle("최근 도면 목록 지우기").setMessage("원본 파일은 그대로 남아요.")
            .setNegativeButton("취소",null).setPositiveButton("지우기",(d,w)->{
            ArrayList<String> old=new ArrayList<>();
            for(int i=0;i<12;i++)old.add(prefs.getString("uri"+i,null));
            prefs.edit().clear().apply();for(String s:old)shelf.releaseIfUnused(s);home();
        }).show();
    }
    void release(Uri uri){
        try{getContentResolver().releasePersistableUriPermission(uri,Intent.FLAG_GRANT_READ_URI_PERMISSION);}catch(Exception ignored){}
    }
    void remember(Uri uri,String name){
        if(!shelf.keep(uri))return;
        ArrayList<String> dropped=new ArrayList<>();
        SharedPreferences.Editor e=prefs.edit().clear();
        e.putString("uri0",uri.toString()).putString("name0",name);int j=1;
        for(int i=0;i<12;i++){
            String s=prefs.getString("uri"+i,null);if(s==null)break;
            if(Sources.identity(Uri.parse(s)).equals(Sources.identity(uri))){dropped.add(s);continue;}
            if(j>=12){dropped.add(s);continue;}
            e.putString("uri"+j,s).putString("name"+j,prefs.getString("name"+i,"도면"));j++;
        }e.apply();for(String s:dropped)shelf.releaseIfUnused(s);
    }
    void pick(){
        if(desk.busy())return;
        Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        try{startActivityForResult(i,OPEN);}catch(Exception e){toast("파일을 고를 수 없어요. 내 파일 앱에서 열어 주세요.");}
    }
    @Override protected void onActivityResult(int req,int res,Intent data){
        super.onActivityResult(req,res,data);
        if(res!=RESULT_OK||data==null||data.getData()==null){
            if(req==PDF)exchange.pending=null;if(req==ATTACH)exchange.chosen=null;return;
        }
        Uri u=data.getData();
        if(req==FONT)fonts.receive(u);
        if(req==COMPARE)Revision.compare(this,null,u);
        if(req==OPEN)open(u);
        if(req==TREE)shelf.scan(u,board!=null);
        if(req==ATTACH)exchange.attach(u);
        if(req==PDF)exchange.write(u);
    }
    String display(Uri uri){
        if(uri==null)return "예제 · 전등설비 평면도.dxf";
        try(Cursor q=getContentResolver().query(uri,new String[]{OpenableColumns.DISPLAY_NAME},null,null,null)){
            if(q!=null&&q.moveToFirst()&&q.getString(0)!=null)return q.getString(0);
        }catch(Exception ignored){}
        return "내 도면";
    }
    void cancel(){
        request++;if(loading!=null)loading.cancel(true);loading=null;home();
    }
    void reload(){if(sheet!=null)openAt(sheet.uri,sheet.dwgDemo,"","",sheet.model.selected);}
    void open(final Uri uri){open(uri,false);}
    void open(final Uri uri,boolean dwgDemo){openAt(uri,dwgDemo,"","");}
    void openAt(final Uri uri,boolean dwgDemo,String target,String phrase){
        openAt(uri,dwgDemo,target,phrase,null);
    }
    void openAt(final Uri uri,boolean dwgDemo,String target,String phrase,Set<String> selected){
        if(desk.busy())return;
        if(uri!=null&&!"content".equals(uri.getScheme())){toast("도면 열기에서 파일을 선택해 주세요.");return;}
        if(loading!=null)cancel();
        exchange.dismissFolderPrompt();
        if(board!=null){board.savePose();restoreSolo();hideSearch();board.show(null);board=null;found.clear();}
        sheet=null;field=null;beforeSolo.clear();
        Sources.Directory active=shelf.active;
        int ticket=++request;
        base.removeAllViews();root=col();root.setGravity(Gravity.CENTER);base.addView(root);
        root.addView(new ProgressBar(this),lp(46,46));gap(root,24);
        TextView status=txt("도면 읽는 중",17,INK,true);root.addView(status,lp(W,W));gap(root,20);
        root.addView(button("취소",SEA,MID,this::cancel),lp(104,46));
        loading=worker.submit(()->{
            try{
                String label=dwgDemo?"예제 · 전등설비 평면도.dwg":display(uri);
                // Refresh on open and reload. A folder may have moved since the picker ran.
                Uri hint=uri!=null&&Sources.tree(uri)==null&&active!=null
                        &&active.locations.containsKey(Sources.identity(uri))?active.tree:null;
                Context ctx=getApplicationContext();
                Sources loader=new Sources(ctx,face,s->runOnUiThread(()->{if(ticket==request)status.setText(s);}),
                    (input,output)->Decoder.decode(ctx,input,output));
                Sources.Sheet opened=loader.open(uri,dwgDemo,null,hint,selected);
                if(!target.isEmpty())opened.doc=opened.model.pages.page(opened.model,target);
                fonts.apply(opened);
                if(uri!=null&&selected==null)try{catalog.draw(uri,opened.model.items.isEmpty()?opened.doc:opened.model);}catch(Exception ignored){}
                Notes local=new Notes(ctx,opened.localId(),opened.doc.units);
                runOnUiThread(()->{
                    if(ticket!=request||isDestroyed())return;
                    loading=null;filename=label;sheet=opened;
                    if(uri!=null)try{remember(uri,label);}catch(Exception ignored){}
                    viewer(opened.doc,local);
                    if(!phrase.isEmpty()){
                        boolean changed=false;
                        for(Cad.Item t:opened.doc.texts)if(!t.visible()&&normalized(t.text).contains(normalized(phrase))){
                            changed=true;t.layer.on=true;if(t.parents!=null)for(Cad.Layer z:t.parents)z.on=true;
                        }
                        if(changed){board.refresh(true);toast("결과가 있는 숨김 레이어를 켰어요.");}
                        findbar.setVisibility(View.VISIBLE);search.setText(phrase);
                        Board current=board;
                        current.addOnLayoutChangeListener(new View.OnLayoutChangeListener(){
                            public void onLayoutChange(View v,int l,int t,int r,int b,int ol,int ot,int or,int ob){
                                current.removeOnLayoutChangeListener(this);
                                if(board==current)find();
                            }
                        });
                    }
                });
            }catch(Cad.Limit limit){
                List<String> choices=limit.choices;
                runOnUiThread(()->{
                    if(ticket!=request||isDestroyed())return;
                    loading=null;home();
                    new AlertDialog.Builder(this).setTitle("전체 도면을 표시하지 못했어요")
                        .setMessage(selected==null?"표시 한도에 도달했어요. 필요한 레이어만 골라서 다시 열 수 있어요.":
                           "선택한 레이어에 표시할 객체가 없거나 표시 한도를 넘었어요. 다른 레이어를 골라 주세요.")
                        .setPositiveButton("레이어 선택",(d,i)->LayerUi.choose(this,uri,dwgDemo,choices,selected))
                        .setNegativeButton("닫기",null).show();
                });
            }catch(Throwable e){
                String reason=e instanceof OutOfMemoryError?"도면이 기기 메모리보다 커요.":e instanceof FileNotFoundException||e instanceof SecurityException?
                    "파일이 이동되었거나 읽기 권한이 없어요. 도면 열기에서 다시 선택하세요.":
                    e instanceof IOException&&e.getMessage()!=null&&e.getMessage().matches("(?s).*[가-힣].*")?e.getMessage():"파일을 읽지 못했어요. DWG 또는 ASCII DXF를 확인하세요.";
                runOnUiThread(()->{
                    if(ticket!=request||isDestroyed())return;loading=null;home();
                    new AlertDialog.Builder(this).setTitle("열 수 없는 도면").setMessage(reason).setPositiveButton("확인",null).setNeutralButton("다른 파일 열기",(a,w)->pick()).show();
                });
            }
        });
    }
    void viewer(Cad scene){
        Sources.Sheet temp=new Sources.Sheet();temp.model=temp.doc=scene;temp.id=Sources.key(filename);sheet=temp;
        viewer(scene,new Notes(this,temp.id,scene.units));
    }
    void viewer(Cad scene,Notes local){
        desk.add(sheet);query="";found.clear();
        base.removeAllViews();root=col();base.addView(root);
        LinearLayout bar=row();root.addView(bar,lp(M,59));pad(bar,4,0);
        bar.addView(icon("back","뒤로",INK,this::onBackPressed),lp(46,46));
        LinearLayout file=col();bar.addView(file,flex(0,W));
        title=single(filename,16,INK,true);file.addView(title,lp(M,W));
        boolean caution=scene.selected!=null||scene.warning!=0||!scene.omissions.isEmpty()||!scene.xrefs.isEmpty();
        subtitle=single(Pages.label(scene)+(scene.selected!=null?"  ·  선택 레이어만 표시":caution?"  ·  일부 누락 가능  ⓘ":scene.pageName.isEmpty()?"  ·  읽기 전용":"  ·  종이 좌표"),12,caution?AMBER:SUB,false);
        file.addView(subtitle,lp(M,W));action(file,0,8,this::details);
        if(sheet.uri!=null){
            LinearLayout star=row();bar.addView(star,lp(44,44));shelf.starButton(star,sheet.uri,filename,null);
        }
        bar.addView(icon("i","도면 정보와 제한",caution?AMBER:SUB,this::details),lp(46,46));
        bar.addView(icon("open","도면 열기",SEA,this::pick),lp(46,46));
        desk.row(root,false);
        findbar=row();findbar.setBackgroundColor(CARD);pad(findbar,8,0);root.addView(findbar,lp(M,54));
        search=new EditText(this);search.setHint("문자 찾기");search.setTextSize(16);search.setSingleLine();
        search.setImeOptions(EditorInfo.IME_ACTION_SEARCH);search.setTextColor(INK);search.setHintTextColor(SUB);
        search.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        search.setOnEditorActionListener((v,id,e)->{find();return true;});
        findbar.addView(search,flex(0,48));hitCount=single("",12,SEA,true);findbar.addView(hitCount,lp(W,W));
        findbar.addView(icon("prev","이전 결과",INK,()->step(-1)),lp(43,44));
        findbar.addView(icon("next","다음 결과",INK,()->step(1)),lp(43,44));
        findbar.addView(icon("close","찾기 닫기",SUB,this::hideSearch),lp(44,44));findbar.setVisibility(View.GONE);
        LinearLayout strip=row();root.addView(strip,lp(M,54));
        FrameLayout pane=new FrameLayout(this);root.addView(pane,flex(M,0));
        board=new Board(this,face);board.accelerated=getPreferences(0).getBoolean("accelerated",true);pane.addView(board,new FrameLayout.LayoutParams(M,M));
        Appearance.load(board,getPreferences(0));board.stroke=getPreferences(0).getBoolean("thick",false);
        scale=txt("1.0×",12,INK,true);pad(scale,11,5);scale.setGravity(Gravity.CENTER);scale.setMinWidth(dp(60));
        scale.setBackground(round(0xcb14283c,14));
        FrameLayout.LayoutParams place=new FrameLayout.LayoutParams(W,W,Gravity.BOTTOM|Gravity.START);
        place.setMargins(dp(12),0,0,dp(12));pane.addView(scale,place);
        board.zoomChanged=()->{
            if(board==null||scale==null)return;
            double ratio=board.zoom/board.home;
            String s=String.format(Locale.ROOT,ratio<10?"%.1f×":"%.0f×",ratio);
            if(!s.contentEquals(scale.getText()))scale.setText(s);
        };
        LinearLayout controls=col();controls.setBackground(round(0xdb14283c,16));
        place=new FrameLayout.LayoutParams(W,W,Gravity.BOTTOM|Gravity.END);
        place.setMargins(0,0,dp(12),dp(12));pane.addView(controls,place);
        controls.addView(icon("plus","확대",INK,()->board.change(1.75)),lp(44,44));
        controls.addView(icon("minus","축소",INK,()->board.change(1/1.75)),lp(44,44));
        LinearLayout tools=row();pad(tools,4,0);root.addView(tools,lp(M,68));
        board.show(scene,local);field=new FieldUi(this,strip,tools);
        if(scene.selected!=null)toast("일부 레이어만 표시 중 · 더보기에서 전체 열기");
        if(sheet.incomplete()){
            if(sheet.needsFolder)exchange.offerFolder();
            else if(scene.items.isEmpty())exchange.links();
            else toast("외부참조 누락 · 더보기에서 연결할 수 있어요.");
        }else if(board.empty())toast("보이는 레이어가 없어요. 레이어에서 켜 주세요.");
        else if(!sheet.links.isEmpty()){
            for(Sources.Link link:sheet.links)if(link.recovered){toast("직접 지정한 파일 누락 · 자동으로 다시 연결했어요. 외부참조에서 확인하세요.");return;}
            toast("외부참조 "+sheet.links.size()+"개 연결");
        }
    }
    void more(){
        hideSearch();
        String[] actions={"PDF 내보내기","측정·손글씨 기록   "+board.notes.saved.size(),
            "외부참조   "+sheet.links.size()+(sheet.incomplete()?"   ·   누락 확인":""),
            "화면 설정   ·   배경·색상·참조 밝기","측정 단위   ·   "+Notes.unitLabel(board.notes.factor),"도면 정보 및 표시 설정","신·구 도면 비교","글꼴 관리","모형과 배치","책갈피","원본 다시 읽기","도면 색상   ·   "+Appearance.modes[Appearance.palette(board)],"레이어 골라 열기"};
        new AlertDialog.Builder(this).setTitle("더보기").setItems(actions,(d,i)->{
            switch(i){
                case 0:exchange.pdf();break;
                case 1:field.records();break;
                case 2:exchange.links();break;
                case 3:Appearance.show(this);break;
                case 4:field.units();break;
                case 5:details();break;
                case 6:Revision.choose(this);break;
                case 7:fonts.show();break;
                case 8:desk.pages();break;
                case 9:desk.pins();break;
                case 10:reload();break;
                case 11:colors();break;
                case 12:LayerUi.choose(this,sheet);break;
            }
        }).setNegativeButton("닫기",null).show();
    }
    void colors(){
        new AlertDialog.Builder(this).setTitle("도면 색상")
            .setSingleChoiceItems(new String[]{"CAD 원색 · ACI와 원본 RGB","바로도면 · 가독성 보정","흑백"},Appearance.palette(board),(d,i)->{
                d.dismiss();
                if(board!=null)Appearance.apply(this,board,Appearance.bg(board),i,board.style.deep,board.style.strength);
            }).setNegativeButton("닫기",null).show();
    }
    void keyboard(boolean on){
        InputMethodManager im=(InputMethodManager)getSystemService(INPUT_METHOD_SERVICE);
        if(on)im.showSoftInput(search,InputMethodManager.SHOW_IMPLICIT);
        else im.hideSoftInputFromWindow(base.getWindowToken(),0);
    }
    void hideSearch(){
        if(findbar==null)return;
        findbar.setVisibility(View.GONE);keyboard(false);found.clear();query="";hitCount.setText("");
        if(board!=null){board.selection=null;board.invalidate();}
    }
    void showSearch(){
        if(findbar.getVisibility()==View.VISIBLE){find();return;}
        findbar.setVisibility(View.VISIBLE);search.requestFocus();search.selectAll();
        search.post(()->{if(search!=null)keyboard(true);});
    }
    String query="";
    static String normalized(String s){return s.toUpperCase(Locale.ROOT).replace(" ","").replace("－","-");}
    void find(){
        keyboard(false);found.clear();query=normalized(search.getText().toString());idx=0;
        if(query.length()==0){hitCount.setText("");board.selection=null;board.invalidate();return;}
        for(Cad.Item t:board.doc.texts)if(t.visible()&&normalized(t.text).contains(query))found.add(t);
        if(found.isEmpty()){hitCount.setText("0건");board.selection=null;board.invalidate();toast("켜진 레이어에 일치하는 문자가 없어요.");}
        else step(0);
    }
    void step(int d){
        if(!normalized(search.getText().toString()).equals(query)||found.isEmpty()){find();return;}
        idx=(idx+d+found.size())%found.size();hitCount.setText((idx+1)+" / "+found.size());board.focus(found.get(idx));
    }
    void restoreSolo(){
        for(Map.Entry<Cad.Layer,Boolean> original:beforeSolo.entrySet()){
            original.getKey().on=original.getValue();original.getKey().solo=false;
        }
        beforeSolo.clear();
    }
    void solo(Cad.Layer one){
        boolean restore=one.solo;
        restoreSolo();
        if(!restore)for(Cad.Layer z:board.doc.layers.values()){
            beforeSolo.put(z,z.on);z.on=z.solo=z==one;
        }
        board.refresh(true);
    }
    void layers(){layers("");}
    void layers(String initial){
        hideSearch();
        ArrayList<Cad.Layer> src=new ArrayList<>(board.doc.layers.values());
        src.sort((a,b)->a.name.compareToIgnoreCase(b.name));
        LinearLayout content=col();pad(content,16,4);LinearLayout ops=row();
        EditText filter=new EditText(this);filter.setSingleLine(true);filter.setTextSize(15);filter.setHint("레이어 이름 검색");
        content.addView(filter,lp(M,48));content.addView(ops,lp(M,48));
        ListView list=new ListView(this);list.setDividerHeight(0);content.addView(list,lp(M,Math.min(390,Math.max(112,getResources().getConfiguration().screenHeightDp-310))));
        final ArrayList<Cad.Layer> shown=new ArrayList<>(src);
        BaseAdapter adapter=new BaseAdapter(){
            public int getCount(){return shown.size();}
            public Object getItem(int p){return shown.get(p);}
            public long getItemId(int p){return p;}
            public View getView(int position,View reuse,ViewGroup parent){
                Cad.Layer z=shown.get(position);
                LinearLayout line=row();
                CheckBox check=new CheckBox(Main.this);check.setTextColor(INK);
                check.setTextSize(14);check.setSingleLine();check.setEllipsize(TextUtils.TruncateAt.MIDDLE);
                check.setText("  "+z.name);check.setChecked(z.on);line.addView(check,flex(0,52));
                check.setOnClickListener(v->{boolean on=check.isChecked();restoreSolo();z.on=on;notifyDataSetChanged();board.refresh(true);});
                line.addView(button(z.solo?"복원":"단독",z.solo?BLACK:SEA,z.solo?SEA:MID,()->{solo(z);notifyDataSetChanged();}),lp(57,39));
                return line;
            }
        };
        list.setAdapter(adapter);
        filter.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence t,int a,int b,int c){}
            public void onTextChanged(CharSequence t,int a,int b,int c){}
            public void afterTextChanged(Editable t){
                shown.clear();for(Cad.Layer z:src)if(normalized(z.name).contains(normalized(t.toString())))shown.add(z);
                adapter.notifyDataSetChanged();
            }
        });
        for(int i=0;i<3;i++){
            final int action=i;
            ops.addView(button(new String[]{"모두 켜기","모두 끄기","원래대로"}[i],SEA,0,()->{
                restoreSolo();for(Cad.Layer z:shown)z.on=action==2?z.initial:action==0;
                adapter.notifyDataSetChanged();board.refresh(true);
            }),flex(0,44));
        }
        if(!initial.isEmpty())filter.setText(initial);
        new AlertDialog.Builder(this).setTitle("레이어  "+src.size()).setView(content)
            .setNeutralButton("도형으로 찾기",(d,i)->{if(board!=null){board.pickNext=true;toast("도면에서 원하는 선이나 문자를 한 번 눌러 주세요.");}})
            .setPositiveButton("완료",null).show();
    }
    void details(){
        Cad d=board.doc;
        String s=Pages.label(d)+"   ·   "+d.items.size()+"개 객체\n문자 "+d.texts.size()+"개   ·   레이어 "+d.layers.size()+"개\n"+d.encoding+"   ·   화면 글꼴 설정 적용\n\n";
        s+="도면 단위   ·   "+Notes.unitLabel(board.notes.factor)+(board.notes.calibrated?" (보정)":"")+"\n";
        if(d.selected!=null)s+="선택한 레이어만 표시 중 · 나머지는 검색, 측정, PDF에서 제외됩니다. 더보기 → 레이어 골라 열기에서 전체를 다시 열 수 있어요.\n";
        if(d.clips>0)s+="외부참조·블록 자르기  "+d.clips+"곳\n";
        if(d.shared>0)s+="반복 경로 데이터 재사용 적용\n";
        if(!sheet.links.isEmpty())s+="외부참조   ·   "+sheet.links.size()+"개"+(sheet.incomplete()?"  /  일부 누락":"  /  연결됨")+"\n";
        s+="\n";
        if(!d.omissions.isEmpty())s+="표시하지 못한 항목\n"+TextUtils.join(", ",d.omissions)+"\n\n";
        if(d.warning!=0)s+="DWG 해석 경고 ("+d.warning+")가 있어 일부 객체가 빠질 수 있어요.\n\n";
        if(d.approximated!=0)s+="일부 곡선과 패턴 해치는 단순화해 표시해요.\n\n";
        s+="배치 "+sheet.model.pages.layouts.size()+"개   ·   평면 직사각형 뷰포트 지원\n배치의 측정값은 종이 좌표 기준이에요. 실측은 모형에서 단위를 확인하세요.\n\n";
        s+="원래 글꼴과 문자 폭, 줄바꿈, 선 종류가 다를 수 있어요. 중요한 내용은 승인된 원본과 대조하세요.";
        new AlertDialog.Builder(this).setTitle("도면 정보").setMessage(s).setPositiveButton("닫기",null)
            .setNegativeButton(board.accelerated?"빠른 이동 끄기":"빠른 이동 켜기",(dlg,w)->{
                board.accelerated=!board.accelerated;
                getPreferences(0).edit().putBoolean("accelerated",board.accelerated).apply();board.refresh(false);
            }).setNeutralButton(board.stroke?"기본 선 두께":"선 굵게",(dlg,w)->{
                board.stroke=!board.stroke;getPreferences(0).edit().putBoolean("thick",board.stroke).apply();board.refresh(false);
            }).show();
    }
    void about(){new AboutDialog(this).show();}
    void license(String name){
        try(BufferedReader r=new BufferedReader(new InputStreamReader(getAssets().open(name),"UTF-8"))){
            StringBuilder b=new StringBuilder();String s;while((s=r.readLine())!=null)b.append(s).append('\n');
            new AlertDialog.Builder(this).setTitle(name.equals("Privacy.txt")?"개인정보 처리방침":name.equals("Guide.txt")?"빠른 사용법":name).setMessage(b).setPositiveButton("닫기",null).show();
        }catch(Exception e){toast("라이선스 파일을 찾지 못했어요.");}
    }
}

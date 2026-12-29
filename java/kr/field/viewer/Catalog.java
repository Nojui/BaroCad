// SPDX-License-Identifier: GPL-3.0-or-later
package kr.field.viewer;
import android.app.*;
import android.content.Context;
import android.graphics.*;
import android.net.Uri;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.zip.*;
import static kr.field.viewer.Main.*;

/** Opt-in, local, discardable text index. Records cover a single file revision.
 *  References are reparsed because a child can change independently of its parent. */
final class Catalog {
    final Main a;
    final File root;
    final android.util.LruCache<String,Bitmap> images=new android.util.LruCache<>(32);
    final ExecutorService pictures=Executors.newSingleThreadExecutor();
    Catalog(Main a){this.a=a;root=new File(a.getCacheDir(),"catalog3");root.mkdirs();}
    static final class Match {
        final Sources.Entry item;
        final String page;
        final int count;
        Match(Sources.Entry e,String p,int n){item=e;page=p;count=n;}
    }
    static String id(Uri uri){return Sources.key(Sources.identity(uri));}
    File preview(Uri uri){return new File(root,id(uri)+".png");}
    void bind(ImageView v,Uri uri){
        String key=id(uri);v.setTag(key);v.setImageBitmap(null);
        v.setBackground(a.round(BG,7));Bitmap hit=images.get(key);
        if(hit!=null){v.setImageBitmap(hit);return;}
        if(pictures.isShutdown())return;
        pictures.execute(()->{
            File path=preview(uri);if(!path.isFile())return;
            Bitmap b=BitmapFactory.decodeFile(path.getAbsolutePath());if(b==null)return;
            images.put(key,b);a.runOnUiThread(()->{if(key.equals(v.getTag()))v.setImageBitmap(b);});
        });
    }
    void draw(Uri u,Cad d)throws IOException{
        if(u==null)return;
        root.mkdirs();Bitmap bm=Bitmap.createBitmap(256,168,Bitmap.Config.ARGB_8888);
        File out=preview(u),temp=File.createTempFile("pic",".tmp",root);
        try{
            Cad.Box box=d.extents();if(box.l>box.r)box=d.index;
            double zoom=Math.min(239/Math.max(box.w(),1e-9),153/Math.max(box.h(),1e-9));
            new Plotter(a.face,.95f).paint(new Canvas(bm),d,256,168,(box.l+box.r)/2,(box.b+box.t)/2,zoom,false,false,false);
            try(FileOutputStream w=new FileOutputStream(temp)){
                if(!bm.compress(Bitmap.CompressFormat.PNG,100,w))throw new IOException();
            }
            if(!temp.renameTo(out))throw new IOException();images.remove(id(u));
        }finally{bm.recycle();temp.delete();}
    }
    static void string(DataOutputStream out,String s)throws IOException{
        byte[] bytes=s.getBytes("UTF-8");out.writeInt(bytes.length);out.write(bytes);
    }
    static String string(DataInputStream in)throws IOException{
        int len=in.readInt();if(len<0||len>6000000)throw new IOException();
        byte[] b=new byte[len];in.readFully(b);return new String(b,"UTF-8");
    }
    void save(Sources.Entry e,Sources.Sheet s)throws IOException{
        root.mkdirs();File index=new File(root,id(e.uri)+".txt.gz"),temp=File.createTempFile("idx",".tmp",root);
        try{
            try(DataOutputStream out=new DataOutputStream(new BufferedOutputStream(new GZIPOutputStream(new FileOutputStream(temp))))){
                string(out,s.links.isEmpty()?e.stamp:"");
                ArrayList<Cad> pages=new ArrayList<>();pages.add(s.model);pages.addAll(s.model.pages.layouts.values());
                out.writeInt(pages.size());
                for(Cad page:pages){
                    string(out,page.pageName);out.writeInt(page.texts.size());
                    for(Cad.Item t:page.texts)string(out,normalized(t.text));
                }
            }
            draw(e.uri,s.doc);
            if(!temp.renameTo(index))throw new IOException();
        }finally{temp.delete();}
    }
    boolean read(Sources.Entry e,String q,boolean fresh,List<Match> out){
        File f=new File(root,id(e.uri)+".txt.gz");
        if(!fresh&&(e.stamp.isEmpty()||!f.isFile()||!preview(e.uri).isFile()))return false;
        List<Match> pending=new ArrayList<>();
        try(DataInputStream in=new DataInputStream(new BufferedInputStream(new GZIPInputStream(new FileInputStream(f))))){
            String stamp=string(in);if(!fresh&&!stamp.equals(e.stamp))return false;
            int pages=in.readInt();if(pages<1||pages>101)return false;
            if(q.isEmpty())pending.add(new Match(e,"",0));
            else for(int i=0;i<pages;i++){
                String name=string(in);int total=in.readInt(),count=0;
                if(total<0||total>1000000)return false;
                for(int j=0;j<total;j++){
                    if((j&1023)==0&&Thread.currentThread().isInterrupted())return false;
                    if(string(in).contains(q))count++;
                }
                if(count>0)pending.add(new Match(e,name,count));
            }
        }catch(IOException error){return false;}
        out.addAll(pending);return true;
    }
    void clear(){
        images.evictAll();
        a.worker.submit(()->{File[] ff=root.listFiles();if(ff!=null)for(File f:ff)f.delete();
            a.runOnUiThread(()->{if(!a.isDestroyed()){a.toast("검색 자료와 썸네일을 지웠어요.");if(a.board==null&&a.loading==null)a.home();}});});
    }
    void prompt(Uri tree){
        if(tree==null&&a.shelf.trees.getAll().isEmpty()){
            new AlertDialog.Builder(a).setTitle("폴더 전체 문자 검색")
                .setMessage("도면이 들어 있는 폴더를 선택하세요. 하위 폴더까지 검색할 수 있어요.")
                .setPositiveButton("폴더 추가",(d,i)->a.shelf.pick()).setNegativeButton("취소",null)
                .setNeutralButton("자료 삭제",(d,i)->confirmClear()).show();return;
        }
        LinearLayout box=a.col();a.pad(box,20,8);
        EditText text=new EditText(a);text.setHint("예) L-03, 전기실");text.setSingleLine();box.addView(text,a.lp(M,52));
        box.addView(a.txt("빈칸으로 실행하면 미리보기만 만들어요. 처음에는 하위 폴더까지 읽어 시간이 걸릴 수 있어요. 문자와 썸네일은 이 기기에만 저장돼요.",14,SUB,false),a.lp(M,W));
        CheckBox force=new CheckBox(a);force.setText("기존 자료도 다시 읽기");box.addView(force,a.lp(M,46));
        new AlertDialog.Builder(a).setTitle(tree==null?"모든 폴더에서 문자 찾기":"이 폴더에서 문자 찾기")
            .setView(box).setPositiveButton("실행",(d,i)->scan(tree,text.getText().toString().trim(),force.isChecked()))
            .setNegativeButton("취소",null).setNeutralButton("자료 삭제",(d,i)->confirmClear()).show();
    }
    void confirmClear(){
        new AlertDialog.Builder(a)
                .setTitle("모든 폴더의 검색 자료와 썸네일을 지울까요?").setMessage("도면과 기록은 유지돼요.")
                .setNegativeButton("취소",null).setPositiveButton("삭제",(q,w)->clear()).show();
    }
    void scan(Uri tree,String term,boolean force){
        String q=normalized(term);ArrayList<String> keys=tree==null?a.shelf.ordered(a.shelf.trees):new ArrayList<>(Collections.singletonList(tree.toString()));
        TextView progress=a.txt("파일 목록 확인 중…",15,SUB,false);a.pad(progress,22,14);
        AlertDialog dlg=new AlertDialog.Builder(a).setTitle("도면 검색과 미리보기").setView(progress).setNegativeButton("중단",null).show();
        Future<?> job=a.worker.submit(()->{
            ArrayList<Match> hits=new ArrayList<>();int skipped=0,seen=0,reused=0,partial=0;
            Set<String> scanned=new HashSet<>();Context ctx=a.getApplicationContext();
            for(String k:keys){
                if(Thread.currentThread().isInterrupted())return;
                Sources.Directory dir;
                try{dir=Sources.Directory.scan(ctx,Uri.parse(k));}catch(Exception error){partial++;continue;}
                if(dir.partial)partial++;
                int index=0;
                for(Sources.Entry e:dir.entries){
                    if(Thread.currentThread().isInterrupted())return;
                    index++;if(!scanned.add(Sources.identity(e.uri)))continue;seen++;
                    if(index%10==1||index==dir.entries.size()){
                        String status=dir.name+"   "+index+" / "+dir.entries.size()+"\n"+e.name;
                        a.runOnUiThread(()->progress.setText(status));
                    }
                    if(!force&&read(e,q,false,hits)){reused++;continue;}
                    try{
                        if(root.getUsableSpace()<24000000)throw new IOException();
                        Sources loader=new Sources(ctx,a.face,v->{},(from,to)->Decoder.decode(ctx,from,to));
                        Sources.Sheet s=loader.open(e.uri,false,dir);save(e,s);
                        if(!read(e,q,true,hits))skipped++;
                    }catch(InterruptedIOException|InterruptedException cancelled){return;}
                    catch(Exception|OutOfMemoryError e1){if(Thread.currentThread().isInterrupted())return;skipped++;}
                }
            }
            String report="도면 "+seen+"개  ·  캐시 "+reused+"개  ·  실패 "+skipped+"개"+(partial>0?"\n일부 경로를 읽지 못했어요.":"");
            a.runOnUiThread(()->{if(!dlg.isShowing()||a.isDestroyed())return;dlg.dismiss();results(hits,term,report,tree);});
        });
        dlg.setOnDismissListener(d->job.cancel(true));
    }
    void results(List<Match> hits,String term,String summary,Uri tree){
        LinearLayout panel=a.col();a.pad(panel,16,4);
        panel.addView(a.txt(summary,13,SUB,false),a.lp(M,W));
        ListView list=new ListView(a);list.setTag("catalog-results");
        panel.addView(list,a.lp(M,Math.max(118,Math.min(480,a.getResources().getConfiguration().screenHeightDp-280))));
        list.setAdapter(new BaseAdapter(){
            public int getCount(){return hits.size();}
            public Object getItem(int i){return hits.get(i);}
            public long getItemId(int i){return i;}
            public View getView(int i,View reuse,ViewGroup parent){
                Match h=hits.get(i);
                LinearLayout row=a.row();a.pad(row,0,6);
                ImageView pic=new ImageView(a);row.addView(pic,a.lp(81,58));bind(pic,h.item.uri);a.gap(row,10);
                LinearLayout labels=a.col();row.addView(labels,a.flex(0,W));
                labels.addView(a.single(h.item.name,15,INK,true),a.lp(M,W));
                if(h.count>0)labels.addView(a.single((h.page.isEmpty()?"모형":h.page)+"  ·  "+h.count+"건",13,SEA,true),a.lp(M,W));
                labels.addView(a.single(h.item.path,12,SUB,false),a.lp(M,W));return row;
            }
        });
        AlertDialog d=new AlertDialog.Builder(a).setTitle((term.isEmpty()?"미리보기":"검색 결과")+"  "+hits.size())
            .setView(panel).setNegativeButton("닫기",null).setPositiveButton("다시 검색",(q,w)->prompt(tree)).show();
        list.setOnItemClickListener((v,r,pos,id)->{Match m=hits.get(pos);d.dismiss();a.openAt(m.item.uri,false,m.page,term);});
        d.setOnDismissListener(q->{if(a.board==null&&a.loading==null&&!a.isDestroyed())a.home();});
    }
}

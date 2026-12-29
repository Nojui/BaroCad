// SPDX-License-Identifier: GPL-3.0-or-later
package kr.field.viewer;
import android.app.*;
import android.content.*;
import android.graphics.Typeface;
import android.net.Uri;
import java.io.*;
import java.util.*;
import static kr.field.viewer.Main.*;

/** Font files stay in app-private storage. User filenames are never path components. */
final class Fonts {
    final Main a;final SharedPreferences prefs;final File folder;
    final android.util.LruCache<String,Object> cache=new android.util.LruCache<>(6);
    Fonts(Main a){this.a=a;prefs=a.getSharedPreferences("lettering",0);folder=new File(a.getFilesDir(),"fonts");folder.mkdirs();}
    static final class Faces {
        final Map<String,Object> styles=new HashMap<>();
        Object fallback;
        Object forItem(String style){return styles.getOrDefault(style,fallback);}
    }
    Object decode(File f,String name)throws IOException{
        if(Sources.norm(name).endsWith(".shx"))return new Shx(f);
        Typeface font=new Typeface.Builder(f).build();if(font==null)throw new IOException();return font;
    }
    synchronized String install(InputStream src,String label)throws Exception{
        String name=Sources.norm(label);
        if(!name.endsWith(".ttf")&&!name.endsWith(".shx"))throw new IOException();
        File temp=File.createTempFile("font",".part",folder);
        try{
            java.security.MessageDigest hash=java.security.MessageDigest.getInstance("SHA-256");
            try(FileOutputStream out=new FileOutputStream(temp)){
                int n,total=0;byte[] buf=new byte[32768];
                while((n=src.read(buf))!=-1){if((total+=n)>32*1024*1024)throw new IOException();hash.update(buf,0,n);out.write(buf,0,n);}
            }
            String id=Sources.hex(hash.digest());Object obj=decode(temp,label);
            if(!temp.renameTo(new File(folder,id)))throw new IOException();
            cache.put(id,obj);prefs.edit().putString("file:"+id,label).apply();return id;
        }finally{temp.delete();}
    }
    synchronized Object face(String id){
        if(id.isEmpty())return null;
        Object f=cache.get(id);
        if(f==null&&prefs.contains("file:"+id)){
            try{f=decode(new File(folder,id),prefs.getString("file:"+id,""));cache.put(id,f);}
            catch(Exception ex){return null;}
        }
        return f;
    }
    void apply(Sources.Sheet s){
        Faces set=new Faces();set.fallback=face(prefs.getString(s.id+":*",prefs.getString("default","")));
        Set<String> keys=new HashSet<>(s.model.styles.keySet());
        for(Cad.Item i:s.model.texts)if(i.style!=null)keys.add(i.style);
        for(Cad page:s.model.pages.layouts.values())for(Cad.Item i:page.texts)if(i.style!=null)keys.add(i.style);
        for(String k:keys){
            String id=prefs.getString(s.id+":"+k,null);if(id!=null)set.styles.put(k,face(id));
        }
        s.model.lettering=set;for(Cad d:s.model.pages.layouts.values())d.lettering=set;
    }
    void refresh(){
        for(Sources.Sheet s:a.desk.tabs)apply(s);
        if(a.board!=null)a.board.refresh(false);
    }
    ArrayList<String> ids(){
        ArrayList<String> out=new ArrayList<>();
        for(String s:prefs.getAll().keySet())if(s.startsWith("file:"))out.add(s.substring(5));
        Collections.sort(out,(x,y)->name(x).compareToIgnoreCase(name(y)));return out;
    }
    String name(String id){return prefs.getString("file:"+id,"나눔고딕");}
    String label(String key){return !prefs.contains(key)?"기본 설정 따름":name(prefs.getString(key,""));}
    void show(){
        List<String> keys=new ArrayList<>(),options=new ArrayList<>();
        options.add("＋  TTF / SHX 파일 가져오기");options.add("가져온 글꼴 관리   "+ids().size()+"개");
        keys.add("default");options.add("공통 기본 글꼴   ·   "+name(prefs.getString("default","")));
        if(a.sheet!=null){
            String prefix=a.sheet.id+":";
            keys.add(prefix+"*");options.add("현재 도면 전체   ·   "+label(prefix+"*"));
            Map<String,String> styles=new TreeMap<>(a.sheet.model.styles);
            for(Cad.Item i:a.sheet.doc.texts)if(i.style!=null&&!styles.containsKey(i.style))styles.put(i.style,"");
            for(Map.Entry<String,String> style:styles.entrySet()){
                String k=prefix+style.getKey();keys.add(k);
                options.add(style.getKey()+"   "+style.getValue()+"\n↳  "+label(k));
            }
        }
        new AlertDialog.Builder(a).setTitle("글꼴 관리").setItems(options.toArray(new String[0]),(d,i)->{
            if(i==0){
                try{a.startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"),FONT);}
                catch(Exception ex){a.toast("파일을 선택할 수 없어요.");}
            }else if(i==1)choose(null);else choose(keys.get(i-2));
        }).setNegativeButton("닫기",null).setNeutralButton("지원 범위",(d,i)->new AlertDialog.Builder(a)
            .setTitle("화면용 대체 글꼴").setMessage("사용 권한이 있는 글꼴만 추가하세요. 파일을 가져온 다음 적용할 스타일을 선택하세요.\n\n도면별 스타일 → 도면 전체 → 공통 기본 글꼴 순으로 적용해요. 가로 쓰기 SHX shapes와 unifont 일부를 지원하고, 큰글꼴(bigfont)은 지원하지 않아요. 지원하지 않는 SHX 문자는 나눔고딕으로 표시해요. 문자 폭은 원본과 다를 수 있어요. PDF는 나눔고딕을 사용해요.")
            .setPositiveButton("확인",null).show()).show();
    }
    void choose(String key){
        ArrayList<String> ids=ids(),opts=new ArrayList<>();
        if(key!=null){opts.add("기본 설정 따름");opts.add("나눔고딕");}
        if(key==null&&ids.isEmpty()){a.toast("가져온 글꼴이 없어요.");return;}
        for(String id:ids)opts.add(name(id));
        new AlertDialog.Builder(a).setTitle(key==null?"삭제할 글꼴 선택":"대체 글꼴 선택").setItems(opts.toArray(new String[0]),(d,i)->{
            if(key==null){
                String id=ids.get(i);
                new AlertDialog.Builder(a).setTitle(name(id)+" 삭제").setMessage("가져온 복사본과 연결 설정을 지워요.")
                .setPositiveButton("삭제",(dlg,n)->{
                    SharedPreferences.Editor edit=prefs.edit().remove("file:"+id);
                    for(Map.Entry<String,?> e:prefs.getAll().entrySet())if(id.equals(e.getValue()))edit.remove(e.getKey());
                    edit.apply();new File(folder,id).delete();cache.remove(id);refresh();
                }).setNegativeButton("취소",null).show();return;
            }
            if(i==0)prefs.edit().remove(key).apply();else prefs.edit().putString(key,i==1?"":ids.get(i-2)).apply();
            refresh();a.toast("글꼴을 적용했어요.");
        }).setNegativeButton("취소",null).show();
    }
    void receive(Uri uri){
        a.worker.submit(()->{
            try(InputStream input=a.getContentResolver().openInputStream(uri)){
                install(input,a.display(uri));a.runOnUiThread(()->{if(!a.isDestroyed()){a.toast("적용할 항목을 선택하세요.");show();}});
            }catch(Exception|OutOfMemoryError error){a.runOnUiThread(()->a.toast("지원하지 않는 글꼴이에요. TTF 또는 일반 SHX를 선택하세요."));}
        });
    }
}

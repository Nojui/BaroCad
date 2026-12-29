// SPDX-License-Identifier: GPL-3.0-or-later
package kr.field.viewer;

import android.content.*;
import android.database.Cursor;
import android.graphics.Typeface;
import android.net.Uri;
import android.provider.DocumentsContract;
import android.provider.DocumentsContract.Document;
import java.io.*;
import java.security.MessageDigest;
import java.text.Normalizer;
import java.util.*;
import java.util.function.Consumer;

/** Reading is confined to the user's selected documents and SAF directory grants. */
final class Sources {
    static String hex(byte[] b){
        StringBuilder s=new StringBuilder(b.length*2);
        for(byte a:b)s.append(Character.forDigit((a>>4)&15,16)).append(Character.forDigit(a&15,16));
        return s.toString();
    }
    static String key(String text){
        try{return hex(MessageDigest.getInstance("SHA-256").digest(text.getBytes("UTF-8")));}
        catch(Exception ex){throw new IllegalStateException(ex);}
    }
    static String identity(Uri u){
        if(u==null)return "";
        try{
            String id=DocumentsContract.getDocumentId(u);
            if(id!=null)return u.getAuthority()+"/"+id;
        }catch(Exception ignored){}
        return u.toString();
    }
    static Uri tree(Uri u){
        try{
            if(u!=null&&DocumentsContract.isTreeUri(u))return DocumentsContract.buildTreeDocumentUri(u.getAuthority(),DocumentsContract.getTreeDocumentId(u));
        }catch(Exception ignored){}
        return null;
    }
    static final class Entry {
        final Uri uri;final String name,path;String stamp="";
        Entry(Uri u,String path){uri=u;this.path=path;this.name=path.substring(path.lastIndexOf('/')+1);}
    }
    static String norm(String s){
        return Normalizer.normalize(s.replace('\\','/'),Normalizer.Form.NFC).toLowerCase(Locale.ROOT);
    }
    static String relative(String parent,String path){
        String p=norm(path);
        if(p.contains(":")||p.startsWith("/"))return "";
        ArrayList<String> a=new ArrayList<>();
        String dir=parent.substring(0,parent.lastIndexOf('/')+1);
        for(String s:norm(dir+p).split("/")){
            if(s.length()==0||s.equals("."))continue;
            if(s.equals("..")){if(a.isEmpty())return "";a.remove(a.size()-1);}
            else a.add(s);
        }
        return String.join("/",a);
    }
    static boolean cadName(String name){
        String n=norm(name);return n.endsWith(".dwg")||n.endsWith(".dxf");
    }

    static final class Directory {
        final Uri tree;
        final ArrayList<Entry> entries=new ArrayList<>();
        final Map<String,Entry> locations=new HashMap<>();
        String name;
        boolean partial;
        Directory(Uri u,String text){tree=u;name=text;}
        void add(Entry e){entries.add(e);locations.put(identity(e.uri),e);}
        Entry locate(Uri parent,String expected,String block)throws IOException{
            Entry here=locations.get(identity(parent));
            String from=here==null?"":here.path;
            String p=norm(expected.trim());
            if(p.isEmpty())p=norm(block);
            String file=p.substring(p.lastIndexOf('/')+1);
            String hint=relative(from,p),near=relative(from,file);
            int best=0;Entry match=null;boolean ambiguous=false;
            for(Entry e:entries){
                String path=norm(e.path),n=norm(e.name);
                int score=path.equals(hint)?6:path.equals(near)?5:n.equals(file)?4:0;
                if(!cadName(file)){
                    String stem=n.substring(0,n.length()-4);
                    if(stem.equals(file))score=path.startsWith(from.substring(0,from.lastIndexOf('/')+1))?3:2;
                }
                if(score>best){match=e;best=score;ambiguous=false;}
                else if(score>0&&score==best)ambiguous=true;
            }
            if(ambiguous)throw new IOException("동일한 파일명 여러 개 · 직접 지정");
            return match;
        }
        static Directory scan(Context ctx,Uri tree)throws IOException{
            ContentResolver cr=ctx.getContentResolver();
            String id=DocumentsContract.getTreeDocumentId(tree);
            Directory out=new Directory(tree,id.substring(Math.max(id.lastIndexOf('/'),id.lastIndexOf(':'))+1));
            if(out.name.isEmpty())out.name="도면 폴더";
            Uri root=DocumentsContract.buildDocumentUriUsingTree(tree,id);
            try(Cursor c=cr.query(root,new String[]{Document.COLUMN_DISPLAY_NAME},null,null,null)){
                if(c!=null&&c.moveToFirst()&&!c.isNull(0))out.name=c.getString(0);
            }catch(Exception ignored){}
            ArrayDeque<String[]> queue=new ArrayDeque<>();queue.add(new String[]{id,""});
            HashSet<String> seen=new HashSet<>();
            String[] projection={Document.COLUMN_DOCUMENT_ID,Document.COLUMN_DISPLAY_NAME,Document.COLUMN_MIME_TYPE,Document.COLUMN_LAST_MODIFIED,Document.COLUMN_SIZE};
            while(!queue.isEmpty()){
                if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
                if(seen.size()>=2000||out.entries.size()>=20000){out.partial=true;break;}
                String[] dir=queue.remove();
                if(!seen.add(dir[0]))continue;
                Uri listing=DocumentsContract.buildChildDocumentsUriUsingTree(tree,dir[0]);
                try{
                Cursor listingCursor;
                try{listingCursor=cr.query(listing,projection,null,null,null);}
                catch(RuntimeException ex){listingCursor=cr.query(listing,Arrays.copyOf(projection,3),null,null,null);}
                try(Cursor c=listingCursor){
                    if(c==null)throw new IOException();
                    while(c.moveToNext()){
                        if(out.entries.size()>=20000){out.partial=true;break;}
                        String child=c.getString(0),name=c.getString(1);
                        if(name==null||child==null||name.equals(".")||name.equals(".."))continue;
                        String file=dir[1]+name.replace('/','_');
                        if(Document.MIME_TYPE_DIR.equals(c.getString(2))){
                            if(queue.size()<2000)queue.add(new String[]{child,file+"/"});else out.partial=true;
                        }else if(cadName(name)){
                            Entry e=new Entry(DocumentsContract.buildDocumentUriUsingTree(tree,child),file);
                            if(c.getColumnCount()>=5&&c.getLong(3)>0&&c.getLong(4)>0)e.stamp=c.getLong(3)+"-"+c.getLong(4);
                            out.add(e);
                        }
                    }
                }
                }catch(Exception ex){
                    if(dir[0].equals(id))throw new IOException("폴더를 읽지 못했어요. 폴더 추가에서 다시 선택해 주세요.");
                    out.partial=true;
                }
            }
            out.entries.sort((a,b)->a.path.compareToIgnoreCase(b.path));return out;
        }
    }

    static final class Link {
        final String key,title,expected;
        String detail="파일 지정 필요";
        boolean ok;
        Link(String k,String title,String path){key=k;this.title=title;expected=path;}
    }
    static final class Sheet {
        final ArrayList<Link> links=new ArrayList<>();
        String id;
        Cad doc,model;
        String label;
        String localId(){return doc.pageName.isEmpty()?id:id+"_"+key(doc.pageName);}
        Directory folder;
        Uri uri;
        boolean dwgDemo;
        boolean incomplete(){
            for(Link l:links)if(!l.ok)return true;
            return false;
        }
    }
    interface Convert {int decode(File from,File to)throws Exception;}
    private final Context ctx;
    private final Typeface face;
    private final SharedPreferences mappings;
    private final Consumer<String> status;
    private final Convert converter;
    private final Sheet sheet=new Sheet();
    private long total,records;
    private int loaded;
    private final Set<String> path=new HashSet<>();
    Sources(Context ctx,Typeface face,Consumer<String> status,Convert convert){
        this.ctx=ctx;this.face=face;this.status=status;
        this.converter=convert;this.mappings=ctx.getSharedPreferences("refs",0);
    }
    Sheet open(Uri uri,boolean demo,Directory folder)throws Exception{
        sheet.uri=uri;sheet.dwgDemo=demo;sheet.folder=folder;
        Cad root=read(uri,true);
        if(uri!=null){
            path.add(identity(uri));
            if(!root.usedRefs().isEmpty()&&sheet.folder==null&&tree(uri)!=null){
                status.accept("참조 폴더 읽는 중");
                try{sheet.folder=Directory.scan(ctx,tree(uri));}catch(InterruptedIOException x){throw x;}catch(Exception ignored){}
            }
            resolve(root,uri,"",0);
        }
        status.accept("화면 구성 중");sheet.model=sheet.doc=Plotter.finish(root,face);
        if(sheet.model.items.isEmpty()&&!sheet.model.pages.layouts.isEmpty())sheet.doc=sheet.model.pages.layouts.values().iterator().next();
        return sheet;
    }
    private Cad read(Uri uri,boolean main)throws Exception{
        if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
        File src=File.createTempFile("baro-",".cad",ctx.getCacheDir()),dxf=null;
        try{
            MessageDigest digest=MessageDigest.getInstance("SHA-256");
            try(InputStream raw=uri==null?ctx.getAssets().open(sheet.dwgDemo?"demo.dwg":"demo.dxf"):
                    ctx.getContentResolver().openInputStream(uri); FileOutputStream out=new FileOutputStream(src)){
                if(raw==null)throw new FileNotFoundException();
                byte[] buf=new byte[65536];int n;long size=0;
                while((n=raw.read(buf))!=-1){
                    if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
                    if((size+=n)>80L*1024*1024)throw new IOException("파일 한도는 80 MB예요. 도면을 나눠 주세요.");
                    if((total+=n)>240L*1024*1024)throw new IOException("참조 파일 용량 초과");
                    if(main)digest.update(buf,0,n);out.write(buf,0,n);
                }
            }
            if(main)sheet.id=key((uri==null?"demo"+sheet.dwgDemo:identity(uri))+"|"+hex(digest.digest()));
            byte[] sig=new byte[6];
            try(FileInputStream in=new FileInputStream(src)){if(in.read(sig)<6)throw new IOException("파일이 너무 짧아요.");}
            boolean dwg=sig[0]=='A'&&sig[1]=='C'&&sig[2]=='1'&&sig[3]=='0';
            int flags=0;
            if(dwg){
                if(main)status.accept("DWG 해석 중");
                dxf=File.createTempFile("baro-",".dxf",ctx.getCacheDir());
                flags=converter.decode(src,dxf);
            }
            if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
            Cad raw=Cad.raw(dwg?dxf:src);
            if((records+=raw.readCount)>900000)throw Cad.heavy();
            raw.warning=flags;return raw;
        }finally{src.delete();if(dxf!=null)dxf.delete();}
    }
    private void resolve(Cad host,Uri parent,String prefix,int depth)throws Exception{
        for(Map.Entry<String,Cad.Block> entry:host.usedRefs().entrySet()){
            if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
            String name=entry.getKey();Cad.Block def=entry.getValue();
            if(depth>0&&def.overlay){def.external=false;def.a.clear();continue;}
            String expected=def.path.isEmpty()?name:def.path;
            Link link=new Link(key(sheet.id+"|"+identity(parent)+"|"+name+"|"+expected),prefix+name,expected);
            sheet.links.add(link);
            if(depth>=6||loaded>=32){link.detail="참조 한도 초과";continue;}
            String explicit=mappings.getString(link.key,null);
            try{
                Uri target;
                String label;
                if(explicit!=null){
                    target=Uri.parse(explicit);label="직접 연결";
                }else{
                    Entry match=sheet.folder==null?null:sheet.folder.locate(parent,expected,name);
                    if(match==null){link.detail="파일을 찾지 못함";continue;}
                    target=match.uri;label=match.path;
                }
                if(!"content".equals(target.getScheme()))throw new IOException("읽을 수 없는 경로");
                if(!path.add(identity(target))){link.detail="순환 참조";continue;}
                try{
                    loaded++;status.accept("외부참조 읽는 중  ·  "+loaded);
                    Cad child=read(target,false);
                    resolve(child,target,link.title+" | ",depth+1);
                    if(child.root.a.isEmpty()){link.detail="참조 모형이 비어 있음";continue;}
                    host.attach(name,child);
                    link.ok=true;link.detail=label;
                }finally{path.remove(identity(target));}
            }catch(InterruptedException|InterruptedIOException cancel){throw cancel;}
            catch(Exception x){
                String message=x.getMessage();
                link.detail=message!=null&&message.matches("(?s).*[가-힣].*")?message:"파일을 읽지 못함";
            }
        }
    }
}

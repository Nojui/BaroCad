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
    // A stored Windows path is descriptive only. Never use it as an Android path.
    static String leaf(String path){
        String p=path.trim().replace('\\','/').replace('₩','/').replace('￦','/');
        if(p.length()>=2&&p.startsWith("\"")&&p.endsWith("\""))p=p.substring(1,p.length()-1);
        return p.substring(Math.max(p.lastIndexOf('/'),p.lastIndexOf(':'))+1).trim();
    }
    static String dir(String path){return path.substring(0,path.lastIndexOf('/')+1);}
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
        // Compare folder prefixes exactly (two case-sensitive folders may coexist).
        // Match only the leaf case-insensitively. Never break equal-depth ties by scan order.
        List<Entry> nearest(String base,String file,String skip)throws InterruptedIOException{
            int best=Integer.MAX_VALUE;
            ArrayList<Entry> found=new ArrayList<>();
            for(Entry e:entries){
                if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
                if(!e.path.startsWith(base)||!norm(e.name).equals(file))continue;
                int depth=0;
                for(int i=base.length();i<e.path.length();i++)if(e.path.charAt(i)=='/')depth++;
                if(depth>best||e.uri.toString().equals(skip))continue;
                if(depth<best){found.clear();best=depth;}
                found.add(e);
            }
            return found;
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
        boolean ok,recovered;
        List<Entry> choices=Collections.emptyList();
        String choiceRoot="";
        Link(String k,String title,String path){key=k;this.title=title;expected=path;}
    }
    static final class Sheet {
        final ArrayList<Link> links=new ArrayList<>();
        String id;
        Cad doc,model;
        String label;
        String localId(){return doc.pageName.isEmpty()?id:id+"_"+key(doc.pageName);}
        Directory folder,extra;
        Uri uri;
        boolean dwgDemo;
        // One prompt per open sheet, shared by its model and layout tabs.
        boolean needsFolder,folderPromptShown;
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
        return open(uri,demo,folder,null);
    }
    Sheet open(Uri uri,boolean demo,Directory folder,Uri hint)throws Exception{
        return open(uri,demo,folder,hint,null);
    }
    Sheet open(Uri uri,boolean demo,Directory folder,Uri hint,Set<String> selected)throws Exception{
        sheet.uri=uri;sheet.dwgDemo=demo;sheet.folder=folder;
        Cad root=read(uri,true);
        if(uri!=null){
            path.add(identity(uri));
            if(!root.usedRefs().isEmpty())prepareFolders(uri,hint);
            resolve(root,uri,"",0);
        }
        root.setSelection(selected);status.accept("화면 구성 중");sheet.model=sheet.doc=Plotter.finish(root,face);
        if(sheet.model.items.isEmpty()&&!sheet.model.pages.layouts.isEmpty())sheet.doc=sheet.model.pages.layouts.values().iterator().next();
        return sheet;
    }
    private Directory scan(Uri grant)throws InterruptedIOException{
        if(grant==null)return null;
        status.accept("참조 폴더 읽는 중");
        try{return Directory.scan(ctx,grant);}
        catch(InterruptedIOException x){throw x;}
        catch(Exception ignored){return null;}
    }
    private void prepareFolders(Uri uri,Uri hint)throws InterruptedIOException{
        String id=identity(uri);
        String assigned=ctx.getSharedPreferences("refdirs",0).getString(key(id),null);
        Uri extra=assigned==null?null:tree(Uri.parse(assigned));
        Uri own=tree(uri);
        if(own==null)own=hint;
        // A single-document picker may return the very same document without its tree.
        // The ID prefix is only a hint. Confirm membership from the provider's listing.
        if(own==null&&sheet.folder==null){
            int length=0;
            for(String raw:ctx.getSharedPreferences("trees",0).getAll().keySet()){
                Uri t=tree(Uri.parse(raw));
                if(t==null)continue;
                String prefix=t.getAuthority()+"/"+DocumentsContract.getTreeDocumentId(t)+"/";
                if(prefix.length()>length&&id.startsWith(prefix)){own=t;length=prefix.length();}
            }
        }
        if(sheet.folder==null)sheet.folder=scan(own);
        if(extra!=null&&(sheet.folder==null||!extra.equals(sheet.folder.tree))){
            Directory selected=scan(extra);
            if(selected!=null&&selected.locations.containsKey(id)){
                if(sheet.folder==null||!sheet.folder.locations.containsKey(id))sheet.folder=selected;
            }else sheet.extra=selected;
        }
    }
    private List<Entry> candidates(Directory scope,Uri owner,String file,String skip,Link link)
            throws InterruptedIOException{
        if(scope==null)return Collections.emptyList();
        Entry root=scope.locations.get(identity(sheet.uri));
        if(root==null&&scope!=sheet.extra)return Collections.emptyList();
        String base=root==null?"":dir(root.path);
        Entry child=scope.locations.get(identity(owner));
        String local=child==null?base:dir(child.path);
        link.choiceRoot=scope.name+"/";
        if(!local.equals(base)&&local.startsWith(base)){
            List<Entry> nearby=scope.nearest(local,file,skip);
            if(!nearby.isEmpty())return nearby;
        }
        return scope.nearest(base,file,skip);
    }
    private Entry lookup(Uri parent,String block,Link link,String skip)throws InterruptedIOException{
        String file=norm(leaf(link.expected));
        if(file.isEmpty())file=norm(leaf(block));
        if(file.isEmpty())return null;
        if(!file.contains("."))file+=".dwg";
        if(!cadName(file))return null;
        if(sheet.folder==null&&sheet.extra==null){
            // Only a supported, unresolved automatic lookup needs a folder.
            sheet.needsFolder=true;
            return null;
        }
        boolean secondary=sheet.extra!=null&&sheet.extra.locations.containsKey(identity(parent));
        List<Entry> list=candidates(secondary?sheet.extra:sheet.folder,parent,file,skip,link);
        if(list.isEmpty())list=candidates(secondary?sheet.folder:sheet.extra,parent,file,skip,link);
        if(list.size()==1)return list.get(0);
        link.choices=list;
        return null;
    }
    private String location(Uri u){
        for(Directory d:new Directory[]{sheet.folder,sheet.extra}){
            if(d==null)continue;
            Entry e=d.locations.get(identity(u));
            if(e!=null)return d.name+"/"+e.path;
        }
        try{
            String id=DocumentsContract.getDocumentId(u);
            if(id.contains("/"))return id;
        }catch(Exception ignored){}
        try(Cursor c=ctx.getContentResolver().query(u,new String[]{Document.COLUMN_DISPLAY_NAME},null,null,null)){
            if(c!=null&&c.moveToFirst()&&!c.isNull(0))return u.getAuthority()+"/"+c.getString(0);
        }catch(Exception ignored){}
        return u.getAuthority()+" / 직접 지정 파일";
    }
    private static final class MissingReference extends IOException{}
    private InputStream stream(Uri uri,boolean main)throws IOException{
        if(uri==null)return ctx.getAssets().open(sheet.dwgDemo?"demo.dwg":"demo.dxf");
        try{
            InputStream input=ctx.getContentResolver().openInputStream(uri);
            if(input==null)throw new FileNotFoundException();
            return input;
        }catch(FileNotFoundException|SecurityException e){
            if(main)throw e;
            throw new MissingReference();
        }
    }
    private Cad read(Uri uri,boolean main)throws Exception{
        if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
        File src=File.createTempFile("baro-",".cad",ctx.getCacheDir()),dxf=null;
        try{
            MessageDigest digest=MessageDigest.getInstance("SHA-256");
            try(InputStream raw=stream(uri,main);FileOutputStream out=new FileOutputStream(src)){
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
                boolean manual=explicit!=null;
                String missing="";
                while(true){
                    Uri target;
                    if(manual)target=Uri.parse(explicit);
                    else{
                        Entry match=lookup(parent,name,link,missing);
                        if(match==null){
                            String reason=link.choices.isEmpty()?
                                (sheet.folder==null&&sheet.extra==null?"참조 폴더 선택 필요":"파일을 찾지 못함"):
                                "같은 이름 "+link.choices.size()+"개 · 경로 선택 필요";
                            link.detail=(missing.isEmpty()?"":"직접 연결 끊김 · ")+reason;
                            break;
                        }
                        target=match.uri;
                    }
                    if(!"content".equals(target.getScheme()))throw new IOException("읽을 수 없는 경로");
                    String id=identity(target);
                    if(!path.add(id)){link.detail="순환 참조";break;}
                    try{
                        status.accept("외부참조 읽는 중  ·  "+(loaded+1));
                        Cad child;
                        try{child=read(target,false);}
                        catch(MissingReference lost){
                            if(!manual)throw lost;
                            // Keep a user's override for removable volumes. A damaged drawing
                            // or unsupported format must not be silently replaced by another.
                            manual=false;missing=target.toString();continue;
                        }
                        loaded++;
                        resolve(child,target,link.title+" | ",depth+1);
                        if(child.root.a.isEmpty()){link.detail="참조 모형이 비어 있음";break;}
                        host.attach(name,child);
                        link.ok=true;link.recovered=!missing.isEmpty();
                        link.detail=(manual?"직접 연결 · ":link.recovered?"직접 연결 끊김 · 자동 대체 · ":"자동 연결 · ")+location(target);
                        break;
                    }finally{path.remove(id);}
                }
            }catch(InterruptedException|InterruptedIOException cancel){throw cancel;}
            catch(Exception x){
                String message=x.getMessage();
                link.detail=message!=null&&message.matches("(?s).*[가-힣].*")?message:"파일을 읽지 못함";
            }
        }
    }
}

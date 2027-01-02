// SPDX-License-Identifier: GPL-3.0-or-later
package kr.field.viewer;
import android.app.AlertDialog;
import android.content.*;
import android.graphics.*;
import android.net.Uri;
import android.os.*;
import android.view.*;
import android.provider.DocumentsContract;
import android.database.*;
import java.io.*;
import java.nio.file.Files;
import java.util.*;
import org.robolectric.*;
import org.robolectric.annotation.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.shadows.ShadowAlertDialog;
import org.junit.*;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=34,manifest=Config.NONE,qualifiers="ko-rKR-w390dp-h800dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class FieldTest {
    static final String AUTH="kr.field.fake";
    final Uri tree=DocumentsContract.buildTreeDocumentUri(AUTH,"root");
    Uri file(String name){return DocumentsContract.buildDocumentUriUsingTree(tree,"root/set/"+name);}
    public static class Provider extends ContentProvider {
        public boolean onCreate(){return true;}
        public Cursor query(Uri uri,String[] cols,String s,String[] args,String order){
            MatrixCursor data=new MatrixCursor(cols);
            if("children".equals(uri.getLastPathSegment())){
                if(DocumentsContract.getDocumentId(uri).equals("root"))data.addRow(Arrays.copyOf(new Object[]{"root/set","시설",DocumentsContract.Document.MIME_TYPE_DIR,100L,0L},cols.length));
                else for(String file:new String[]{"Lighting.dwg","Lighting.dxf","Base.dwg","Base.dxf","not-a-cad.pdf"})
                    data.addRow(Arrays.copyOf(new Object[]{"root/set/"+file,file,"application/octet-stream",200L,1024L},cols.length));
            }else {
                String name=DocumentsContract.getDocumentId(uri);data.addRow(new Object[]{name.substring(name.lastIndexOf('/')+1)});
            }
            return data;
        }
        public String getType(Uri u){return "application/octet-stream";}
        public int update(Uri u,ContentValues v,String s,String[] args){return 0;}
        public int delete(Uri u,String s,String[] args){return 0;}
        public Uri insert(Uri u,ContentValues v){return null;}
    }
    ActivityController<Main> controller;
    Main a;
    @Before public void init()throws Exception {
        String apk=new File("kit/out/BaroCad.apk").getAbsolutePath();
        assertTrue(RuntimeEnvironment.getApplication().getAssets().addAssetPath(apk)>0);
        controller=Robolectric.buildActivity(Main.class);a=controller.get();
        a.getAssets().addAssetPath(apk);a.setTheme(android.R.style.Theme_Material_NoActionBar);
        controller.setup();
        Robolectric.setupContentProvider(Provider.class,AUTH);
        for(String file:new String[]{"Lighting.dwg","Lighting.dxf","Base.dwg","Base.dxf"}){
            byte[] bytes=Files.readAllBytes(new File("kit/tests/Plans",file).toPath());
            Shadows.shadowOf(a.getContentResolver()).registerInputStreamSupplier(file(file),()->new ByteArrayInputStream(bytes));
        }
    }
    @After public void close(){controller.pause().stop().destroy();}
    void show(Sources.Sheet sheet)throws Exception{
        a.filename="Lighting.dxf";a.sheet=sheet;
        a.viewer(sheet.doc,new Notes(a,sheet.id,sheet.doc.units));ScreenTest.snap(a,"linked");
    }
    Sources.Sheet load(String ext)throws Exception{
        Sources.Directory folder=Sources.Directory.scan(a,tree);
        assertEquals(4,folder.entries.size());
        assertTrue(folder.entries.get(0).path.startsWith("시설/"));
        Sources loader=new Sources(a,a.face,s->{},(in,out)->{
            File reader=new File(System.getProperty("reader","./reader"));
            int ok=new ProcessBuilder(reader.getAbsolutePath(),in.getAbsolutePath(),out.getAbsolutePath()).inheritIO().start().waitFor();
            assertEquals(0,ok);return 0;
        });
        return loader.open(file("Lighting."+ext),false,folder);
    }
    @Test public void treeAndRefs()throws Exception{
        for(String fmt:new String[]{"dwg","dxf"}){
            Sources.Sheet s=load(fmt);
            assertEquals(4,s.doc.units);assertEquals(1,s.links.size());assertTrue(s.links.get(0).detail,s.links.get(0).ok);
            assertFalse(s.incomplete());assertTrue(s.doc.xrefs.isEmpty());
            assertEquals(4,s.doc.texts.size());assertTrue(s.doc.texts.stream().anyMatch(m->m.text.contains("전기실")));
            Cad.Layer ref=s.doc.layers.get("ARCH|기준사각형");assertNotNull(ref);
            Cad.Item v=s.doc.items.stream().filter(x->x.layer==ref).findFirst().get();
            assertEquals(1000,v.l,.0001);assertEquals(1000,v.b,.0001);assertEquals(6000,v.w(),.0001);assertEquals(4000,v.h(),.0001);
            show(s);a.solo(ref);
            for(Cad.Item i:s.doc.items)assertEquals(i==v,i.visible());
            a.solo(ref);assertTrue(s.doc.items.stream().allMatch(Cad.Item::visible));
            a.shelf.toggle(s.uri,"Lighting."+fmt);
            assertNotNull(a.shelf.bookmark(s.uri));a.home();
            assertNotNull(a.shelf.bookmark(s.uri));
            a.shelf.toggle(s.uri,"Lighting."+fmt);assertNull(a.shelf.bookmark(s.uri));
            s.folder.entries.removeIf(item->item.name.startsWith("Base."));
            Sources.Sheet missing=new Sources(a,a.face,x->{},(i,o)->0).open(file("Lighting.dxf"),false,s.folder);
            assertTrue(missing.incomplete());assertEquals(2,missing.doc.texts.size());
            Sources.Link l=missing.links.get(0);a.getSharedPreferences("refs",0).edit().putString(l.key,file("Base.dxf").toString()).apply();
            Sources.Sheet manual=new Sources(a,a.face,x->{},(i,o)->0).open(file("Lighting.dxf"),false,s.folder);
            assertFalse(manual.incomplete());assertEquals(4,manual.doc.texts.size());
            a.getSharedPreferences("refs",0).edit().clear().apply();
        }
    }
    long clock=1000;
    float x(double wx){return (float)(a.board.getWidth()*.5+(wx-a.board.cx)*a.board.zoom);}
    float y(double wy){return (float)(a.board.getHeight()*.5-(wy-a.board.cy)*a.board.zoom);}
    void tap(double wx,double wy){
        PanTest.move(a.board,0,clock,clock,x(wx),y(wy));PanTest.move(a.board,1,clock,clock+16,x(wx),y(wy));clock+=500;
    }
    void measure()throws Exception{
        a.field.start(Notes.DIST);ScreenTest.snap(a,"distance-start");
        tap(1012,1007);tap(6991,1009);Notes n=a.board.notes;
        assertEquals(6000,n.draft.length(),.00001);assertEquals("6 m",Notes.result(n.draft,n.factor));
        assertTrue(a.field.save());
        a.field.start(Notes.AREA);
        tap(1000,1000);tap(7000,1000);tap(7000,5000);tap(1000,5000);
        assertEquals(24000000,n.draft.area(),.0001);assertEquals("24 m²",Notes.result(n.draft,n.factor));
        ScreenTest.snap(a,"area");assertTrue(a.field.save());
        a.field.start(Notes.PEN);ScreenTest.snap(a,"pen");
        PanTest.move(a.board,0,clock,clock,x(5350),y(4200));
        for(int j=0;j<=45;j++){
            double t=j*2*Math.PI/45;
            PanTest.move(a.board,2,clock,clock+16+j*12,x(6080-730*Math.cos(t)),y(4200+465*Math.sin(t)));
        }
        PanTest.move(a.board,1,clock,clock+660,x(5350),y(4200));clock+=900;
        assertEquals(3,n.saved.size());n.undo();assertEquals(2,n.saved.size());n.redo();assertEquals(3,n.saved.size());
        a.field.start(Notes.RUBBER);tap(5350,4200);assertEquals(2,n.saved.size());n.redo();assertEquals(3,n.saved.size());
        a.field.start(Notes.VIEW);ScreenTest.snap(a,"ink");
    }
    @Test public void toolsAndPose()throws Exception{
        Sources.Sheet s=load("dxf");show(s);measure();
        a.board.change(2.3);a.board.cx+=238;a.board.cy-=831;
        double x=a.board.cx,y=a.board.cy,z=a.board.zoom;
        a.home();show(s);
        assertEquals(x,a.board.cx,.0001);assertEquals(y,a.board.cy,.0001);assertEquals(z,a.board.zoom,.0001);
        Notes n=a.board.notes;assertEquals(3,n.saved.size());assertEquals("24 m²",Notes.result(n.saved.get(1),n.factor));
        n.units(.002,true);a.home();show(s);assertEquals("96 m²",Notes.result(a.board.notes.saved.get(1),a.board.notes.factor));
        a.board.notes.clear();
        Notes.Mark bow=new Notes.Mark(2,0);bow.point(0,0);bow.point(100,100);bow.point(100,0);bow.point(0,100);assertTrue(bow.crossed());
    }
    @Test public void controlsAndFilePicker()throws Exception{
        Sources.Sheet s=load("dxf");show(s);
        assertTrue(a.field.tools.getChildAt(3).performClick());
        assertEquals(Notes.DIST,a.board.notes.mode);
        assertTrue(a.field.tools.getChildAt(1).performClick());
        assertEquals(Notes.AREA,a.board.notes.mode);
        ScreenTest.snap(a,"controls");
        tap(1000,1000);tap(7000,1000);tap(7000,5000);tap(1000,5000);
        a.field.tools.getChildAt(5).performClick();
        assertEquals(1,a.board.notes.saved.size());
        a.onBackPressed();assertEquals(Notes.VIEW,a.board.notes.mode);
        a.exchange.pdf();
        android.app.AlertDialog dialog=org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
        assertTrue(dialog.isShowing());
        dialog.getButton(-1).performClick();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertNotNull(a.exchange.pending);
        assertTrue(a.exchange.pending.whole);assertEquals(1,a.exchange.pending.marks.size());
        Uri out=file("print.pdf");ByteArrayOutputStream file=new ByteArrayOutputStream();
        Shadows.shadowOf(a.getContentResolver()).registerOutputStreamSupplier(out,()->file);
        a.onActivityResult(Main.PDF,Main.RESULT_OK,new Intent().setData(out));
        a.worker.submit(()->{}).get(10,java.util.concurrent.TimeUnit.SECONDS);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertNull(a.exchange.pending);assertTrue(file.size()>10000);
        byte[] bytes=file.toByteArray();
        assertEquals("%PDF-1.7",new String(bytes,0,8,"US-ASCII"));
        assertEquals("%%EOF\n",new String(bytes,bytes.length-6,6,"US-ASCII"));
        // The original plan is never a PDF output destination.
        a.exchange.pending=new Export(a.board,a.face,true,true,false);
        a.exchange.write(s.uri);assertNull(a.exchange.pending);
    }
    @Test public void export()throws Exception{
        Sources.Sheet s=load("dxf");show(s);measure();
        for(boolean full:new boolean[]{true,false}){
            if(!full)a.board.change(2.3);
            try(FileOutputStream out=new FileOutputStream(full?"whole.pdf":"viewport.pdf")){
                new Export(a.board,a.face,full,full,full).write(out);
            }
            assertTrue(new File(full?"whole.pdf":"viewport.pdf").length()>200);
        }
    }

    void stream(Uri u,byte[] bytes){
        Shadows.shadowOf(a.getContentResolver()).registerInputStreamSupplier(u,()->new ByteArrayInputStream(bytes));
    }
    Sources.Directory folder(String stored,String... files)throws Exception{
        Sources.Directory dir=new Sources.Directory(tree,"현장");
        dir.add(new Sources.Entry(file("Lighting.dxf"),"A/Lighting.dxf"));
        byte[] light=Files.readAllBytes(new File("kit/tests/Plans/Lighting.dxf").toPath());
        stream(file("Lighting.dxf"),new String(light,"UTF-8").replace("./Base.dxf",stored).getBytes("UTF-8"));
        byte[] bytes=Files.readAllBytes(new File("kit/tests/Plans/Base.dxf").toPath());
        for(String path:files){
            Uri u=file(path);dir.add(new Sources.Entry(u,path));stream(u,bytes);
        }
        return dir;
    }
    Sources.Sheet run(Sources.Directory d)throws Exception{
        return new Sources(a,a.face,s->{},(i,o)->0).open(file("Lighting.dxf"),false,d);
    }
    @Test public void oldPathsHaveNoPriority()throws Exception{
        String[] names={"B/Base.dxf","A/old/sub/Base.dxf","A/old/Base.dxf","A/Base.dwg","A/BASE.DXF"};
        for(String stored:new String[]{"old/Base.dxf","../B/Base.dxf","X:\\B\\Base.dxf","\\\\network\\B\\Base.dxf","\"X:₩B₩Base.dxf\""}){
            Sources.Sheet s=run(folder(stored,names));
            assertFalse(s.incomplete());assertTrue(s.links.get(0).detail,s.links.get(0).detail.endsWith("현장/A/BASE.DXF"));
        }
        Sources.Sheet child=run(folder("old/sub/Base.dxf",Arrays.copyOf(names,4)));
        assertTrue(child.links.get(0).detail.endsWith("현장/A/old/Base.dxf"));
        assertTrue(run(folder("../B/Base.dxf","B/Base.dxf","A/Base.dwg")).incomplete());
        assertTrue(run(folder("Base.dwg","A/Base.dxf")).incomplete());
        assertTrue(run(folder("Base.dxf","a/Base.dxf")).incomplete());
        assertFalse(run(folder("X:\\전기\\배선.dxf","A/"+java.text.Normalizer.normalize("배선.DXF",java.text.Normalizer.Form.NFD))).incomplete());
    }
    @Test public void equalDepthChoicesAndManualRecovery()throws Exception{
        Sources.Directory d=folder("./east/Base.dxf","A/east/Base.dxf","A/west/Base.dxf","A/old/east/Base.dxf");
        Sources.Sheet s=run(d);Sources.Link l=s.links.get(0);
        assertTrue(s.incomplete());assertEquals(2,l.choices.size());assertEquals(2,s.doc.texts.size());
        a.sheet=s;a.exchange.links();
        android.app.AlertDialog list=org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
        assertEquals(1,list.getListView().getCount());
        list.getListView().performItemClick(null,0,0);
        android.app.AlertDialog choices=org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
        assertEquals(2,choices.getListView().getCount());
        assertEquals("현장/A/west/Base.dxf",choices.getListView().getItemAtPosition(1));choices.dismiss();
        SharedPreferences refs=a.getSharedPreferences("refs",0);
        Uri west=l.choices.get(1).uri;
        refs.edit().putString(l.key,west.toString()).apply();
        l=run(d).links.get(0);assertTrue(l.ok);assertTrue(l.detail.contains("직접 연결"));assertTrue(l.detail.endsWith("west/Base.dxf"));
        Shadows.shadowOf(a.getContentResolver()).registerInputStreamSupplier(west,()->{throw new SecurityException();});
        l=run(d).links.get(0);assertTrue(l.detail,l.ok&&l.recovered);assertTrue(l.detail.endsWith("east/Base.dxf"));
        stream(west,new byte[]{1,2,3});l=run(d).links.get(0);
        assertFalse("Do not substitute a corrupt drawing",l.ok);
    }
    Uri standalone(String name)throws Exception{
        Uri u=DocumentsContract.buildDocumentUri(AUTH,"root/set/"+name);
        stream(u,Files.readAllBytes(new File("kit/tests/Plans",name).toPath()));return u;
    }
    void finishUiJob()throws Exception{
        a.worker.submit(()->{}).get(12,java.util.concurrent.TimeUnit.SECONDS);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }
    AlertDialog openSingle(Uri u)throws Exception{
        a.open(u);finishUiJob();
        assertNotNull(a.board);assertTrue(a.sheet.needsFolder);
        AlertDialog dialog=ShadowAlertDialog.getLatestAlertDialog();
        assertNotNull(dialog);assertTrue(dialog.isShowing());
        assertEquals("폴더 등록",dialog.getButton(AlertDialog.BUTTON_POSITIVE).getText().toString());
        assertEquals("그냥 열기",dialog.getButton(AlertDialog.BUTTON_NEGATIVE).getText().toString());
        assertTrue(Shadows.shadowOf(dialog).getMessage().toString().contains("외부참조"));
        return dialog;
    }
    @Test public void skipKeepsDrawingAndDoesNotPromptOnTabSwitch()throws Exception{
        AlertDialog prompt=openSingle(standalone("Lighting.dxf"));
        Sources.Sheet first=a.sheet;
        prompt.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertFalse(prompt.isShowing());assertSame(first.doc,a.board.doc);
        assertFalse(first.doc.items.isEmpty());assertTrue(first.incomplete());
        assertTrue(a.shelf.trees.getAll().isEmpty());
        assertNull(Shadows.shadowOf(a).getNextStartedActivity());
        a.open(standalone("Base.dxf"));finishUiJob();
        assertFalse(a.sheet.needsFolder);assertTrue(a.sheet.links.isEmpty());
        a.desk.activate(first,first.model);
        assertSame(prompt,ShadowAlertDialog.getLatestAlertDialog());assertFalse(prompt.isShowing());
        a.exchange.links();
        AlertDialog manual=ShadowAlertDialog.getLatestAlertDialog();
        assertEquals("참조 폴더 선택",manual.getButton(AlertDialog.BUTTON_NEUTRAL).getText().toString());
        manual.dismiss();
    }
    @Test public void grantFolderReloadsAndReopeningNeedsNoAlert()throws Exception{
        Uri u=standalone("Lighting.dxf");AlertDialog prompt=openSingle(u);
        prompt.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        Intent pick=Shadows.shadowOf(a).getNextStartedActivity();
        assertEquals(Intent.ACTION_OPEN_DOCUMENT_TREE,pick.getAction());
        assertTrue((pick.getFlags()&Intent.FLAG_GRANT_READ_URI_PERMISSION)!=0);
        assertEquals(0,pick.getFlags()&Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        assertFalse(prompt.isShowing());
        a.onActivityResult(Main.TREE,Main.RESULT_OK,new Intent().setData(tree));
        finishUiJob();finishUiJob();
        assertTrue(a.shelf.trees.contains(tree.toString()));assertEquals(u,a.sheet.uri);
        assertFalse(a.sheet.incomplete());assertFalse(a.sheet.needsFolder);
        assertEquals(4,a.board.doc.texts.size());assertEquals(1,a.desk.tabs.size());
        AlertDialog prior=ShadowAlertDialog.getLatestAlertDialog();assertFalse(prior.isShowing());
        a.open(u);finishUiJob();
        assertSame(prior,ShadowAlertDialog.getLatestAlertDialog());assertFalse(a.sheet.incomplete());
    }
    @Test public void pickerCancelAndNewDocument()throws Exception{
        Uri u=standalone("Lighting.dxf");AlertDialog prompt=openSingle(u);
        Sources.Sheet first=a.sheet;
        prompt.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        a.onActivityResult(Main.TREE,Main.RESULT_CANCELED,null);
        assertFalse(prompt.isShowing());assertSame(first.doc,a.board.doc);
        assertTrue(a.shelf.trees.getAll().isEmpty());
        AlertDialog reopened=openSingle(u);
        a.onNewIntent(new Intent(Intent.ACTION_VIEW).setDataAndType(standalone("Base.dxf"),"application/dxf"));
        finishUiJob();assertFalse(reopened.isShowing());assertFalse(a.sheet.incomplete());
    }
    @Test public void folderHelpOnlyWhenRegistrationCanHelp()throws Exception{
        Sources.Sheet missing=run(folder("Base.dxf","A/unrelated.dxf"));
        assertTrue(missing.incomplete());assertFalse(missing.needsFolder);
        Sources.Sheet ambiguous=run(folder("Base.dxf","A/east/Base.dxf","A/west/Base.dxf"));
        assertEquals(2,ambiguous.links.get(0).choices.size());assertFalse(ambiguous.needsFolder);
        Uri u=standalone("Lighting.dxf");
        Sources.Sheet first=new Sources(a,a.face,x->{},(i,o)->0).open(u,false,null);
        assertTrue(first.needsFolder);
        Uri override=file("Base.dxf");
        a.getSharedPreferences("refs",0).edit().putString(first.links.get(0).key,override.toString()).apply();
        Sources.Sheet manual=new Sources(a,a.face,x->{},(i,o)->0).open(u,false,null);
        assertFalse(manual.incomplete());assertFalse(manual.needsFolder);
        stream(override,new byte[]{1,2,3});
        Sources.Sheet damaged=new Sources(a,a.face,x->{},(i,o)->0).open(u,false,null);
        assertTrue(damaged.incomplete());assertFalse(damaged.needsFolder);
    }
    @Test public void pickerAndReopen()throws Exception{
        Uri single=DocumentsContract.buildDocumentUri(AUTH,"root/set/Lighting.dxf");
        stream(single,Files.readAllBytes(new File("kit/tests/Plans/Lighting.dxf").toPath()));
        assertTrue(new Sources(a,a.face,x->{},(i,o)->0).open(single,false,null).incomplete());
        a.shelf.trees.edit().putString(tree.toString(),"현장").apply();
        assertFalse(new Sources(a,a.face,x->{},(i,o)->0).open(single,false,null).incomplete());
        assertFalse(run(null).incomplete());
    }
    @Test public void nestedLocalAndCycle()throws Exception{
        Sources.Directory d=folder("Base.dxf","A/set/Base.dxf","A/set/Local.dxf","A/Local.dxf");
        String drawing=new String(Files.readAllBytes(new File("kit/tests/Plans/Lighting.dxf").toPath()),"UTF-8");
        stream(file("A/set/Base.dxf"),drawing.replace("./Base.dxf","../Local.dxf").getBytes("UTF-8"));
        Sources.Sheet s=run(d);
        assertEquals(2,s.links.size());assertTrue(s.links.get(1).detail.endsWith("A/set/Local.dxf"));
        stream(file("A/set/Base.dxf"),drawing.replace("./Base.dxf","Lighting.dxf").getBytes("UTF-8"));
        s=run(d);assertTrue(s.incomplete());assertEquals("순환 참조",s.links.get(1).detail);
    }
    @Test public void exactPaletteAndUi()throws Exception{
        Plotter p=new Plotter(a.face,1);
        int[] base={Color.WHITE,Color.RED,Color.YELLOW,Color.GREEN,Color.CYAN,Color.BLUE,Color.MAGENTA,
            Color.WHITE,0xff808080,0xffc0c0c0,Color.RED,0xffff7f7f,0xffa50000};
        for(int i=0;i<base.length;i++)assertEquals("ACI "+i,base[i],p.ink(i));
        assertEquals(0xffff7f00,p.ink(30));assertEquals(Color.GREEN,p.ink(90));
        assertEquals(Color.CYAN,p.ink(130));assertEquals(Color.BLUE,p.ink(170));
        assertEquals(Color.MAGENTA,p.ink(210));assertEquals(0xff123456,p.ink(0xff123456));
        assertEquals(0xff010203,p.ink(0xff010203));assertEquals(0xff010203,p.pdfInk(0xff010203));
        assertEquals(Color.BLACK,p.ink(7));assertEquals(Color.WHITE,p.ink(0xffffffff));
        assertEquals(0xffff6264,new Plotter(a.face,1,true).ink(1));
        show(load("dxf"));assertFalse(a.board.legacyColors);
        for(int wanted:new int[]{1,0}){
            a.colors();
            android.app.AlertDialog choice=org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
            choice.getListView().performItemClick(null,wanted,wanted);
            assertEquals(wanted==1,a.board.legacyColors);
            assertEquals(wanted==1,a.getPreferences(0).getBoolean("legacyColors",wanted==0));
        }
    }
    static String swatch(int x,String color){
        return "0\nSOLID\n8\nC\n"+color+"10\n"+x+"\n20\n0\n11\n"+(x+10)+"\n21\n0\n12\n"+x+"\n22\n10\n13\n"+(x+10)+"\n23\n10\n";
    }
    @Test public void colorsReachCanvas()throws Exception{
        String text="0\nSECTION\n2\nTABLES\n0\nLAYER\n2\nC\n62\n3\n0\nENDSEC\n0\nSECTION\n2\nBLOCKS\n0\nBLOCK\n2\nref\n"+
            swatch(0,"62\n0\n")+"0\nENDBLK\n0\nENDSEC\n0\nSECTION\n2\nENTITIES\n"+
            swatch(0,"62\n1\n")+swatch(10,"62\n256\n")+swatch(20,"62\n5\n420\n66051\n")+swatch(30,"62\n7\n")+
            "0\nINSERT\n2\nref\n62\n4\n10\n40\n20\n0\n0\nENDSEC\n0\nEOF\n";
        stream(file("Lighting.dxf"),text.getBytes("UTF-8"));
        Cad d=run(null).doc;assertEquals(5,d.items.size());
        Bitmap raster=Bitmap.createBitmap(500,100,Bitmap.Config.ARGB_8888);
        for(boolean light:new boolean[]{false,true}){
            new Plotter(a.face,1).paint(new Canvas(raster),d,500,100,25,5,10,light,false,false);
            int[] expected={Color.RED,Color.GREEN,0xff010203,light?Color.BLACK:Color.WHITE,Color.CYAN};
            for(int i=0;i<5;i++)assertEquals("column "+i,expected[i],raster.getPixel(i*100+50,50));
        }
        raster.recycle();
    }

    @Test public void sampleSheetsAndCachedColors()throws Exception{
        File root=new File("kit/tests/Display");
        Sources.Directory dir=new Sources.Directory(tree,"Display");
        try(java.util.stream.Stream<java.nio.file.Path> files=Files.walk(root.toPath())){
            for(Iterator<java.nio.file.Path> it=files.iterator();it.hasNext();){
                java.nio.file.Path f=it.next();
                String name=root.toPath().relativize(f).toString().replace('\\','/');
                if(!Sources.cadName(name))continue;
                Uri u=file(name);dir.add(new Sources.Entry(u,name));stream(u,Files.readAllBytes(f));
            }
        }
        for(int i=1;i<=3;i++){
            Uri main=file("0"+i+"/Main-"+i+".dxf");
            Sources.Sheet s=new Sources(a,a.face,v->{},(x,y)->0).open(main,false,dir);
            assertEquals(1,s.links.size());Sources.Link link=s.links.get(0);
            if(i<3){
                assertTrue(link.detail,link.ok);
                assertTrue(link.detail.endsWith(i==1?"01/Base.dxf":"02/floor/Base.dxf"));
                String label=i==1?"현재 폴더":"하위 한 단계";
                assertTrue(s.doc.texts.stream().anyMatch(e->e.text.equals(label)));
            }else{
                assertFalse(link.ok);assertEquals(2,link.choices.size());
            }
        }
        Sources.Sheet colors=new Sources(a,a.face,v->{},(x,y)->0).open(file("Colors.dxf"),false,dir);
        assertTrue(colors.doc.items.size()>255);
        a.sheet=colors;a.filename="Colors.dxf";a.viewer(colors.doc,new Notes(a,colors.id,colors.doc.units));
        a.board.setMode(RenderMode.PRECISE);ScreenTest.snap(a,"colors");
        Board b=PanTest.prepare(colors.doc);
        Bitmap bitmap=Bitmap.createBitmap(PanTest.WIDTH,PanTest.HEIGHT,Bitmap.Config.ARGB_8888);
        Canvas c=new Canvas(bitmap);
        try{
            for(boolean legacy:new boolean[]{false,true,false}){
                b.legacyColors=legacy;b.refresh(false);b.zoom=8;b.cx=8.5;b.cy=183.5;
                PanTest.settle(b,c);
                assertTrue(b.mode==RenderMode.BALANCED);
                assertEquals(legacy?0xffff6264:Color.RED,bitmap.getPixel(PanTest.WIDTH/2,PanTest.HEIGHT/2));
                b.cx+=22;PanTest.settle(b,c);b.cx-=22;PanTest.settle(b,c);
                assertEquals(legacy?0xffff6264:Color.RED,bitmap.getPixel(PanTest.WIDTH/2,PanTest.HEIGHT/2));
            }
        }finally{b.show(null);bitmap.recycle();}
    }
}

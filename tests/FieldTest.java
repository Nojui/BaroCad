// SPDX-License-Identifier: GPL-3.0-or-later
package kr.field.viewer;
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
}

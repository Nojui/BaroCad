// SPDX-License-Identifier: GPL-3.0-or-later
package kr.field.viewer;
import android.app.AlertDialog;
import android.graphics.*;
import android.view.*;
import android.content.*;
import android.net.Uri;
import android.os.Looper;
import java.io.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import org.robolectric.*;
import org.robolectric.annotation.*;
import org.robolectric.shadows.ShadowAlertDialog;
import org.robolectric.android.controller.ActivityController;
import org.junit.*;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=34,manifest=Config.NONE,qualifiers="ko-rKR-w390dp-h800dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class AboutUiTest {
    ActivityController<Main> controller;Main a;
    @Before public void setup()throws Exception{
        String apk=new File("kit/out/BaroCad.apk").getAbsolutePath();
        assertTrue(RuntimeEnvironment.getApplication().getAssets().addAssetPath(apk)>0);
        controller=Robolectric.buildActivity(Main.class);a=controller.get();a.getAssets().addAssetPath(apk);
        a.setTheme(android.R.style.Theme_Material_NoActionBar);controller.setup();
    }
    @After public void close(){controller.pause().stop().destroy();}
    static File plan(String file){return new File("kit/tests/Plans",file);}
    public static class Folder extends FieldTest.Provider {
        @Override public android.database.Cursor query(Uri u,String[] cols,String s,String[] params,String order){
            android.database.MatrixCursor c=new android.database.MatrixCursor(cols);
            if("children".equals(u.getLastPathSegment())){
                for(String file:new String[]{"Office_A.dxf","Office_B.dxf"}){
                    c.addRow(Arrays.copyOf(new Object[]{"root/"+file,file,"application/dxf",1000L,1234L},cols.length));
                }
            }else c.addRow(new Object[]{"도면"});
            return c;
        }
    }
    @Test public void folderSearchAndReuse()throws Exception{
        String auth="kr.barocad.test.docs";Robolectric.setupContentProvider(Folder.class,auth);
        Uri tree=android.provider.DocumentsContract.buildTreeDocumentUri(auth,"root");
        for(String name:new String[]{"Office_A.dxf","Office_B.dxf"}){
            Uri child=android.provider.DocumentsContract.buildDocumentUriUsingTree(tree,"root/"+name);
            byte[] bytes=java.nio.file.Files.readAllBytes(plan(name).toPath());
            Shadows.shadowOf(a.getContentResolver()).registerInputStreamSupplier(child,()->new ByteArrayInputStream(bytes));
        }
        a.shelf.trees.edit().putString(tree.toString(),"도면").apply();
        for(String term:new String[]{"전기실","L-04",""}){
            a.catalog.scan(null,term,false);
            a.worker.submit(()->{}).get(15,TimeUnit.SECONDS);
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            AlertDialog results=ShadowAlertDialog.getLatestAlertDialog();
            android.widget.ListView list=results.getWindow().getDecorView().findViewWithTag("catalog-results");
            assertNotNull(list);assertEquals(term.isEmpty()?2:term.equals("L-04")?2:6,list.getCount());
            if(!term.equals("전기실")){
                android.widget.TextView report=(android.widget.TextView)((ViewGroup)list.getParent()).getChildAt(0);
                assertTrue(report.getText().toString().contains("캐시 2개"));
            }
            results.dismiss();Shadows.shadowOf(Looper.getMainLooper()).idle();
        }
    }
    @Test public void privacyAndSource()throws Exception{
        AboutDialog info=new AboutDialog(a);info.show();
        AlertDialog d=ShadowAlertDialog.getLatestAlertDialog();
        assertEquals(5,d.getListView().getAdapter().getCount());
        String str=d.getListView().getAdapter().getItem(1).toString();assertTrue(str.contains("라이선스"));d.dismiss();
        for(String name:new String[]{"GPL.txt","OFL.txt","Privacy.txt","Guide.txt"}){
            try(InputStream in=a.getAssets().open(name)){assertTrue(in.available()>500);}
        }
        info.licenses();d=ShadowAlertDialog.getLatestAlertDialog();assertEquals(4,d.getListView().getCount());d.dismiss();
        info.source();d=ShadowAlertDialog.getLatestAlertDialog();assertTrue(d.isShowing());d.dismiss();
        info.release.setProperty("commit","0123456789abcdef0123456789abcdef01234567");info.source();
        d=ShadowAlertDialog.getLatestAlertDialog();d.getButton(-1).performClick();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertEquals(AboutDialog.REPO+"/archive/"+info.commit()+".zip",Shadows.shadowOf(a).getNextStartedActivity().getDataString());
    }
    @Test public void tabsViewsAndCompare()throws Exception{
        Cad c=Plotter.read(plan("Office_A.dxf"),a.face),d=Plotter.read(plan("Office_B.dxf"),a.face);
        Cad fromDwg=ScreenTest.decodeDWG(plan("Office_A.dwg"));
        assertEquals(2,c.pages.layouts.size());assertEquals(c.pages.layouts.keySet(),fromDwg.pages.layouts.keySet());
        for(String name:c.pages.layouts.keySet()){
            Cad p=c.pages.layouts.get(name);assertEquals(p.items.size(),fromDwg.pages.layouts.get(name).items.size());
            assertFalse(p.texts.isEmpty());assertTrue(p.items.size()>10);
        }
        assertEquals(2,c.pages.layouts.get("Detail").texts.size());
        assertTrue(c.pages.layouts.get("Detail").items.stream().anyMatch(i->i.crop!=null));
        a.filename="도면 A";a.viewer(c);ScreenTest.snap(a,"model");
        Sources.Sheet first=a.sheet;
        a.board.change(2);a.board.cx+=444;String pos=Desk.pose(a.board);
        a.board.notes.pref.edit().putString("pin:전기실",pos).apply();a.board.fit();
        a.desk.go(pos);assertEquals(pos,Desk.pose(a.board));
        a.desk.activate(first,c.pages.layouts.get("Detail"));ScreenTest.snap(a,"layout");
        assertFalse(a.board.notes.pref.contains("pin:전기실"));
        try(FileOutputStream out=new FileOutputStream("detail.pdf")){new Export(a.board,a.face,true,true,false).write(out);}
        a.filename="도면 B";a.viewer(d);ScreenTest.snap(a,"tabs");assertEquals(2,a.desk.tabs.size());
        a.desk.activate(first,c);ScreenTest.snap(a,"restored");assertEquals(pos,Desk.pose(a.board));
        assertEquals(pos,a.board.notes.pref.getString("pin:전기실",""));
        Revision delta=new Revision(c,d);assertEquals(c.items.size(),delta.del.count+delta.same.count);
        assertEquals(d.items.size(),delta.add.count+delta.same.count);
        assertTrue(delta.add.count>0&&delta.del.count>0&&delta.same.count>80);
        assertEquals(0,new Revision(c,c).del.count);
        delta.add.on=false;assertEquals(delta.add.count,delta.result.items.stream().filter(i->!i.visible()).count());
        a.desk.close(first);assertEquals(1,a.desk.tabs.size());assertSame(d,a.board.doc);
    }
    @Test public void searchCacheAndJump()throws Exception{
        Uri uri=Uri.parse("content://plans/floor1.dxf");
        byte[] input=java.nio.file.Files.readAllBytes(plan("Office_A.dxf").toPath());
        Shadows.shadowOf(a.getContentResolver()).registerInputStreamSupplier(uri,()->new ByteArrayInputStream(input));
        Sources.Entry e=new Sources.Entry(uri,"floor1.dxf");e.stamp="abc";
        Sources.Sheet s=new Sources(a,a.face,x->{},(i,o)->0).open(uri,false,null);a.catalog.save(e,s);
        List<Catalog.Match> hits=new ArrayList<>();
        assertTrue(a.catalog.read(e,"L-03",false,hits));assertEquals(2,hits.size());
        assertTrue(a.catalog.preview(uri).length()>200);e.stamp="abc2";assertFalse(a.catalog.read(e,"L-03",false,hits));
        a.openAt(uri,false,"Detail","전기실");a.loading.get(10,TimeUnit.SECONDS);
        Shadows.shadowOf(Looper.getMainLooper()).idle();ScreenTest.snap(a,"target");
        assertEquals("Detail",a.board.doc.pageName);assertTrue(a.found.size()>0);assertNotNull(a.board.selection);
    }
    static byte[] shx()throws Exception{
        ByteArrayOutputStream b=new ByteArrayOutputStream();b.write("AutoCAD-86 shapes 1.0\r\n".getBytes("US-ASCII"));
        b.write(new byte[]{26,0,0,65,0,2,0,0,0,5,0,65,0,12,0,0,10,2,0,0,
                0,1,8,5,10,8,5,-10,2,32,1,0});return b.toByteArray();
    }
    @Test public void fontImport()throws Exception{
        a.filename="Office_A";a.viewer(Plotter.read(plan("Office_A.dxf"),a.face));
        String s=a.fonts.install(new ByteArrayInputStream(shx()),"sample.shx");
        Shx f=(Shx)a.fonts.face(s);assertTrue(f.glyph(65).valid);assertFalse(f.glyph('한').valid);
        String ttf;try(InputStream in=a.getAssets().open("NanumGothic-Regular.ttf")){ttf=a.fonts.install(in,"test.ttf");}
        assertTrue(a.fonts.face(ttf) instanceof Typeface);
        a.fonts.prefs.edit().putString("default",ttf).putString(a.sheet.id+":LABEL",s).apply();a.fonts.refresh();
        Fonts.Faces set=(Fonts.Faces)a.board.doc.lettering;assertSame(f,set.forItem("LABEL"));
        assertTrue(set.forItem("STANDARD") instanceof Typeface);ScreenTest.snap(a,"font");
        try{a.fonts.install(new ByteArrayInputStream(new byte[48]),"invalid.shx");fail();}catch(IOException expected){}
    }
}

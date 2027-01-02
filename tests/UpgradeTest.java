// SPDX-License-Identifier: GPL-3.0-or-later
package kr.field.viewer;

import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.*;
import android.view.*;
import android.widget.TextView;
import java.io.*;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.TimeUnit;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import org.robolectric.shadows.ShadowAlertDialog;
import static org.junit.Assert.*;

/** Only synthetic fixtures. No project drawings or external services required. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk=34,manifest=Config.NONE,qualifiers="ko-rKR-w390dp-h800dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class UpgradeTest {
    final AboutUiTest fixture=new AboutUiTest();
    Main a;
    @Before public void setup()throws Exception{fixture.setup();a=fixture.a;}
    @After public void close(){fixture.close();}

    static Cad.Record record(Object... tags)throws IOException{
        Cad.Record r=new Cad.Record();
        for(int i=0;i<tags.length;i+=2)r.put((int)tags[i],String.valueOf(tags[i+1]));
        return r;
    }
    static String tags(Object... values){
        StringBuilder s=new StringBuilder();
        for(Object value:values)s.append(value).append('\n');
        return s.toString();
    }
    static String section(String name,String body){
        return tags(0,"SECTION",2,name)+body+tags(0,"ENDSEC");
    }
    static String line(String layer,int x,int y,int u,int v){
        return tags(0,"LINE",8,layer,10,x,20,y,11,u,21,v);
    }
    static Cad drawing(String blocks,String shapes,String objects)throws Exception{
        String text=section("BLOCKS",blocks)+section("ENTITIES",shapes)+section("OBJECTS",objects)+tags(0,"EOF");
        File tmp=File.createTempFile("barocad-regression",".dxf");
        try{Files.write(tmp.toPath(),text.getBytes("US-ASCII"));return Cad.raw(tmp);}
        finally{tmp.delete();}
    }
    static String place(String id,int x){
        return tags(0,"INSERT",5,id,102,"{ACAD_XDICTIONARY",360,id+"A",102,"}",8,"0",2,"SITE",10,x,20,0);
    }
    static String clip(String id,int x){
        String m=tags(40,1,40,0,40,0,40,0,40,0,40,1,40,0,40,0,40,0,40,0,40,1,40,0);
        return tags(0,"DICTIONARY",5,id+"A",330,id,3,"ACAD_FILTER",360,id+"B",
            0,"DICTIONARY",5,id+"B",330,id+"A",3,"SPATIAL",350,id+"C",
            0,"SPATIAL_FILTER",5,id+"C",330,id+"B",70,2,10,x,20,0,10,x+30,20,40,71,1,72,0,73,0)+m+m;
    }
    @Test public void clockwiseBulgeAndBrokenHatch()throws Exception{
        Cad doc=new Cad();Cad.Item h=new Cad.Item();
        Boundary.hatch(doc,record(70,1,92,1,93,3,72,2,10,0,20,0,40,10,50,0,51,90,73,0,
            72,1,10,10,20,0,11,0,21,0,72,1,10,0,20,-10,11,0,21,0),h);
        assertTrue(h.fill);assertTrue(h.path.length>10);
        for(int j=0;j<h.path.length;j+=2){assertTrue(h.path[j]>=-1e-6);assertTrue(h.path[j+1]<=1e-6);}
        Cad.Item open=new Cad.Item();
        Boundary.hatch(doc,record(70,1,92,1,93,2,72,1,10,0,20,0,11,1,21,1,72,1,10,1,20,1,11,2,21,1),open);
        assertEquals(0,open.path.length);assertFalse(doc.omissions.isEmpty());
        Cad.Item arc=new Cad.Item();
        Boundary.hatch(doc,record(70,1,92,3,72,1,73,1,93,3,10,0,20,0,42,.5,10,10,20,0,10,5,20,5),arc);
        assertTrue(arc.fill);assertTrue(arc.path.length>10);
    }
    @Test public void justificationDoesNotCloseMultiline()throws Exception{
        Cad.Item i=new Cad.Item();
        Boundary.multi(new Cad(),record(70,2,71,1,73,2,
            11,0,21,0,13,0,23,1,74,1,41,1,75,0,74,1,41,-1,75,0,
            11,10,21,0,13,-1,23,1,74,1,41,1,75,0,74,1,41,-1,75,0,
            11,10,21,10,13,-1,23,0,74,1,41,1,75,0,74,1,41,-1,75,0),i);
        assertArrayEquals(new double[]{0,1,9,1,9,10,Double.NaN,Double.NaN,0,-1,11,-1,11,10},i.path,1e-7);
    }
    @Test public void instancesSharePointsButNotClippingOrHits()throws Exception{
        String block=tags(0,"BLOCK",2,"SITE",70,0,10,0,20,0)+line("W",-20,20,120,20)+tags(0,"ENDBLK");
        Cad c=drawing(block,place("11",0)+place("12",200),clip("11",0)+clip("12",65)).finish(null);
        assertEquals(2,c.items.size());assertEquals(2,c.clips);
        Cad.Item first=c.items.get(0),last=c.items.get(1);
        assertSame(first.path,last.path);assertEquals(200,last.world(0)-first.world(0),1e-6);
        assertEquals(1,Pick.at(c,15,20,1,5).size());assertTrue(Pick.at(c,75,20,1,5).isEmpty());
        assertEquals(1,Pick.at(c,275,20,1,5).size());assertTrue(Pick.at(c,215,20,1,5).isEmpty());
        assertNotSame(first.crop,last.crop);
        Cad changed=drawing(block,place("11",0)+place("12",200),clip("11",15)+clip("12",65)).finish(null);
        Revision changes=new Revision(c,changed);
        assertEquals(1,changes.add.count);assertEquals(1,changes.del.count);assertEquals(1,changes.same.count);
    }
    @Test public void concaveWindowAndAncestorBothLimitHits()throws Exception{
        Clip outer=new Clip(new double[]{0,0,10,0,10,10,0,10},null);
        Clip window=new Clip(new double[]{-1,-1,12,-1,12,3,3,3,3,12,-1,12},outer);
        assertTrue(Clip.accepts(window,2,9));assertTrue(Clip.accepts(window,9,2));
        assertFalse(Clip.accepts(window,8,8));assertFalse(Clip.accepts(window,-.5,2));
        Cad.Item mask=new Cad.Item();mask.add(7,4);mask.add(9,5);
        assertFalse(window.apply(mask));
        Cad.Item line=new Cad.Item();line.add(-2,5);line.add(8,5);
        assertTrue(window.apply(line));assertSame(window,line.crop);
    }
    @Test public void selectedLayersAndRetry()throws Exception{
        String lines=line("POWER",0,0,10,0)+line("WALL",0,2,10,2);
        Cad c=drawing("",lines,"");c.setSelection(Collections.singleton("POWER"));c.finish(null);
        assertEquals(1,c.items.size());assertEquals("POWER",c.items.get(0).layer.name);
        Cad empty=drawing("",lines,"");empty.setSelection(Collections.singleton("NOT_HERE"));
        try{empty.finish(null);fail("expected retry");}
        catch(Cad.Limit limit){assertTrue(limit.choices.containsAll(Arrays.asList("WALL","POWER")));}
    }
    @Test public void monochromeAndNestedStrengthPersist()throws Exception{
        a.filename="display.dxf";a.viewer(drawing("",line("W",0,0,10,0),"").finish(null));
        Appearance.apply(a,a.board,2,2,true,50);
        Board other=new Board(a,a.face);Appearance.load(other,a.getPreferences(0));
        assertEquals(2,Appearance.bg(other));assertEquals(2,Appearance.palette(other));
        Appearance p=other.style;
        assertEquals(Color.BLACK,p.surface(false,false));assertEquals(Color.WHITE,p.surface(true,false));
        assertEquals(Color.RED,p.ink(Color.RED,0,Color.BLACK));assertEquals(Color.RED,p.ink(Color.RED,1,Color.BLACK));
        assertEquals(0xff800000,p.ink(Color.RED,2,Color.BLACK));
        Appearance.apply(a,a.board,0,0,false,100);
    }
    static TextView find(View v,String label){
        if(v instanceof TextView&&label.contentEquals(((TextView)v).getText()))return (TextView)v;
        if(v instanceof ViewGroup){
            ViewGroup g=(ViewGroup)v;
            for(int i=0;i<g.getChildCount();i++){
                TextView t=find(g.getChildAt(i),label);if(t!=null)return t;
            }
        }
        return null;
    }
    @Test public void holdCycleHideAndRestore()throws Exception{
        Cad c=drawing("",line("A",0,10,20,10)+line("B",10,0,10,20),"").finish(null);
        a.filename="cross.dxf";a.viewer(c);ScreenTest.snap(a,"pick");
        Board b=a.board;
        long t=SystemClock.uptimeMillis();float x=b.getWidth()/2f,y=b.getHeight()/2f;
        MotionEvent down=MotionEvent.obtain(t,t,MotionEvent.ACTION_DOWN,x,y,0);b.onTouchEvent(down);down.recycle();
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(1,TimeUnit.SECONDS);
        AlertDialog panel=ShadowAlertDialog.getLatestAlertDialog();assertNotNull(panel);
        View view=panel.getWindow().getDecorView();assertNotNull(b.selection);
        Cad.Layer first=b.selection.layer;find(view,"다음  ›").performClick();
        Cad.Layer second=b.selection.layer;assertNotSame(first,second);
        find(view,"레이어 끄기").performClick();assertFalse(second.on);assertTrue(first.on);
        assertEquals(1,Pick.at(c,10,10,1,10).size());
        find(view,"다시 켜기").performClick();assertTrue(second.on);panel.dismiss();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertNull(b.selection);
    }
    @Test public void openingSubsetAndReturningToFullDrawing()throws Exception{
        Uri uri=Uri.parse("content://plans/pieces.dxf");
        byte[] raw=(section("ENTITIES",line("A",0,0,0,20)+line("B",5,10,20,10))+tags(0,"EOF")).getBytes("US-ASCII");
        Shadows.shadowOf(a.getContentResolver()).registerInputStreamSupplier(uri,()->new ByteArrayInputStream(raw));
        a.openAt(uri,false,"","",Collections.singleton("A"));a.loading.get(10,TimeUnit.SECONDS);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertEquals(1,a.board.doc.items.size());assertNotNull(a.board.doc.selected);
        LayerUi.choose(a,a.sheet);AlertDialog popup=ShadowAlertDialog.getLatestAlertDialog();
        popup.getButton(AlertDialog.BUTTON_NEUTRAL).performClick();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        if(a.loading!=null)a.loading.get(10,TimeUnit.SECONDS);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertNull(a.board.doc.selected);assertEquals(2,a.board.doc.items.size());assertEquals(1,a.desk.tabs.size());
    }
    @Test public void viewIntentWhenAlreadyRunning()throws Exception{
        byte[] data=Files.readAllBytes(AboutUiTest.plan("Office_A.dxf").toPath());
        for(String file:new String[]{"first.dxf","second.dxf"}){
            Uri uri=Uri.parse("content://plans/"+file);
            Shadows.shadowOf(a.getContentResolver()).registerInputStreamSupplier(uri,()->new ByteArrayInputStream(data));
            a.onNewIntent(new Intent(Intent.ACTION_VIEW).setDataAndType(uri,"application/x-dxf").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
            a.loading.get(12,TimeUnit.SECONDS);Shadows.shadowOf(Looper.getMainLooper()).idle();
            assertNotNull(a.board);assertSame(a.sheet.model,a.board.doc);assertEquals(uri,a.sheet.uri);
        }
    }
}

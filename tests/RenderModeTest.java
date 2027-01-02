// SPDX-License-Identifier: GPL-3.0-or-later
package kr.field.viewer;

import android.app.AlertDialog;
import android.graphics.*;
import android.os.Looper;
import android.view.MotionEvent;
import java.io.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import org.robolectric.shadows.ShadowAlertDialog;
import static org.junit.Assert.*;
import static kr.field.viewer.PanTest.*;
import static kr.field.viewer.CacheTest.finger;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=34,manifest=Config.NONE,qualifiers="ko-rKR-w390dp-h800dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class RenderModeTest {
    // Most entities are outside the central view. At 60x only the central wire is visible.
    static Cad wires() throws Exception{
        File f=File.createTempFile("wires",".dxf");
        try(PrintWriter p=new PrintWriter(f,"UTF-8")){
            p.println("0\nSECTION\n2\nENTITIES");
            for(int i=0;i<1000;i++)
                p.println("0\nLINE\n8\nneutral\n62\n7\n10\n"+i*10+"\n20\n0\n11\n"+i*10+"\n21\n20");
            p.println("0\nLINE\n8\nneutral\n62\n7\n10\n0\n20\n9990\n11\n9990\n21\n9990");
            for(int x:new int[]{4535,4635,4995,5415})
                p.println("0\nLINE\n8\nred\n62\n1\n10\n"+x+"\n20\n500\n11\n"+x+"\n21\n9490");
            p.println("0\nENDSEC\n0\nEOF");
        }
        try{return Cad.read(f);}finally{f.delete();}
    }
    static int redWidth(Bitmap image,int x){
        int count=0;
        for(int i=x-18;i<=x+18;i++){
            int pixel=image.getPixel(i,960);
            if(Color.red(pixel)-Color.green(pixel)>40)count++;
        }
        return count;
    }
    static int[] widths(Bitmap img){
        return new int[]{redWidth(img,80),redWidth(img,180),redWidth(img,540),redWidth(img,960)};
    }
    static void begin(Board b){
        move(b,MotionEvent.ACTION_DOWN,1000,1000,240,960);
        finger(b,MotionEvent.ACTION_POINTER_DOWN|(1<<8),1016,540,960,600);
    }
    static void end(Board b,float d){
        finger(b,MotionEvent.ACTION_POINTER_UP|(1<<8),1840,540,960,d);
        move(b,MotionEvent.ACTION_UP,1000,1856,540-d/2,960);
    }
    @Test public void firstFrameAndStoppedWires()throws Exception{
        Cad doc=wires();
        Bitmap img=Bitmap.createBitmap(WIDTH,HEIGHT,Bitmap.Config.ARGB_8888);
        Canvas c=new Canvas(img);
        try{
            int fast=0;
            for(RenderMode mode:RenderMode.values()){
                Board b=prepare(doc);
                try{
                    b.setMode(mode);b.change(60);settle(b,c);
                    assertEquals(0,redWidth(img,80));assertEquals(2,redWidth(img,540));
                    begin(b);finger(b,MotionEvent.ACTION_MOVE,1032,540,960,100);b.draw(c);
                    int[] during=widths(img);
                    end(b,100);settle(b,c);
                    int[] stopped=widths(img);
                    System.out.println("60x -> 10x "+mode+" first "+Arrays.toString(during)+" stopped "+Arrays.toString(stopped));
                    assertArrayEquals(new int[]{2,2,2,2},stopped);
                    if(mode==RenderMode.FAST)fast=during[0];
                    else for(int width:during)assertTrue("missing or blurred wire in "+mode,width>0&&width<=4&&width<fast);
                    assertEquals(mode,b.mode);
                }finally{b.show(null);}
            }
        }finally{img.recycle();}
    }
    @Test public void liveRefreshBeforeRelease()throws Exception{
        Cad doc=wires();
        Bitmap img=Bitmap.createBitmap(WIDTH,HEIGHT,Bitmap.Config.ARGB_8888);
        Canvas c=new Canvas(img);Board b=prepare(doc);
        try{
            b.change(15);settle(b,c);begin(b);
            finger(b,MotionEvent.ACTION_MOVE,1032,540,960,100);b.draw(c);
            assertFalse(b.settled());
            // Keep fingers in motion. No ACTION_UP or idle timeout should be needed for detail.
            for(int i=0;i<100;i++){
                finger(b,MotionEvent.ACTION_MOVE,1048+i*6,540,960,100);
                Thread.sleep(5);idle();b.draw(c);
                int width=redWidth(img,425);
                if(width>0&&width<=3)break;
            }
            int w=redWidth(img,425);
            assertTrue("detail never arrived while touching, width="+w,w>0&&w<=3);
            end(b,100);settle(b,c);
            assertEquals(RenderMode.BALANCED,b.mode);
        }finally{b.show(null);img.recycle();}
    }
    @Test public void zoomBeforeFirstFrameIsReady()throws Exception{
        Cad doc=wires();Board b=prepare(doc);
        Bitmap img=Bitmap.createBitmap(WIDTH,HEIGHT,Bitmap.Config.ARGB_8888);
        Canvas c=new Canvas(img);
        try{
            // Do not wait for an overview, warm neighbours or extra zoom levels.
            b.draw(c);b.change(47);b.draw(c);begin(b);
            float distance=6000f/47;
            for(int i=0;i<80;i++){
                finger(b,MotionEvent.ACTION_MOVE,1032+i*10,540,960,distance);
                Thread.sleep(8);idle();b.draw(c);
                if(Arrays.equals(widths(img),new int[]{2,2,2,2}))break;
            }
            assertArrayEquals(new int[]{2,2,2,2},widths(img));
            end(b,distance);settle(b,c);
            assertArrayEquals(new int[]{2,2,2,2},widths(img));
            assertEquals(RenderMode.BALANCED,b.mode);
        }finally{b.show(null);img.recycle();}
    }
    @Test public void switchAndChangeLayersWithPendingTiles()throws Exception{
        Cad doc=wires();Board b=prepare(doc);
        Bitmap img=Bitmap.createBitmap(WIDTH,HEIGHT,Bitmap.Config.ARGB_8888);
        Canvas c=new Canvas(img);
        try{
            b.change(60);settle(b,c);begin(b);
            for(int i=0;i<12;i++){
                finger(b,MotionEvent.ACTION_MOVE,1032+60*i,540,960,i%2==0?160:410);
                b.draw(c);Shadows.shadowOf(Looper.getMainLooper()).idleFor(60,TimeUnit.MILLISECONDS);
            }
            end(b,410);
            for(RenderMode mode:new RenderMode[]{RenderMode.FAST,RenderMode.BALANCED,RenderMode.PRECISE,RenderMode.BALANCED}){
                b.setMode(mode);b.draw(c);
            }
            doc.layer("red").on=false;b.refresh(true);b.fit();b.change(10);settle(b,c);
            assertArrayEquals(new int[4],widths(img));assertEquals(RenderMode.BALANCED,b.mode);
            doc.layer("red").on=true;b.refresh(true);settle(b,c);
            assertArrayEquals(new int[]{2,2,2,2},widths(img));
        }finally{b.show(null);img.recycle();}
    }
    @Test public void defaultPersistenceAndInstantSwitch()throws Exception{
        AboutUiTest ui=new AboutUiTest();ui.setup();
        try{
            Main a=ui.a;
            a.getPreferences(0).edit().clear().putBoolean("accelerated",false).apply();
            a.filename="synthetic.dxf";Cad doc=wires();a.viewer(doc);idle();ScreenTest.snap(a,"settings-default");idle();
            a.board.change(7);Board b=a.board;
            Notes n=b.notes;double x=b.cx,y=b.cy,z=b.zoom;
            assertEquals(RenderMode.BALANCED,b.mode);
            for(RenderMode wanted:new RenderMode[]{RenderMode.FAST,RenderMode.PRECISE,RenderMode.BALANCED}){
                a.more();AlertDialog menu=ShadowAlertDialog.getLatestAlertDialog();
                assertTrue(menu.getListView().getItemAtPosition(4).toString().contains("도면 표시 성능"));
                menu.getListView().performItemClick(null,4,4);idle();
                AlertDialog chooser=ShadowAlertDialog.getLatestAlertDialog();
                assertEquals(b.mode.ordinal(),chooser.getListView().getCheckedItemPosition());
                chooser.getListView().performItemClick(null,wanted.ordinal(),wanted.ordinal());idle();
                assertSame(b,a.board);assertSame(doc,b.doc);assertSame(n,b.notes);
                assertEquals(z,b.zoom,1e-8);assertEquals(x,b.cx,1e-8);assertEquals(y,b.cy,1e-8);
                assertEquals(wanted,b.mode);assertEquals(wanted,RenderMode.load(a.getPreferences(0)));
            }
            a.details();AlertDialog dialog=ShadowAlertDialog.getLatestAlertDialog();
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();idle();
            AlertDialog chooser=ShadowAlertDialog.getLatestAlertDialog();
            chooser.getListView().performItemClick(null,0,0);idle();
            a.home();a.filename="second.dxf";a.viewer(doc);
            assertEquals(RenderMode.FAST,a.board.mode);
        }finally{ui.close();}
    }
}

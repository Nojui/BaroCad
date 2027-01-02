// SPDX-License-Identifier: GPL-3.0-or-later
package kr.field.viewer;
import android.graphics.*;
import android.view.*;
import java.io.*;
import java.util.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import static org.junit.Assert.*;

/** Resident and asynchronous rendering checks using real Android native graphics. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk=34,manifest=Config.NONE,qualifiers="ko-rKR-w390dp-h800dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class CacheTest {
    static final int W=PanTest.WIDTH,H=PanTest.HEIGHT;
    static void finger(Board b,int action,int time,float x,float y,float distance){
        MotionEvent.PointerProperties[] pp=new MotionEvent.PointerProperties[2];
        MotionEvent.PointerCoords[] cc=new MotionEvent.PointerCoords[2];
        for(int i=0;i<2;i++){
            pp[i]=new MotionEvent.PointerProperties();pp[i].id=i;pp[i].toolType=MotionEvent.TOOL_TYPE_FINGER;
            cc[i]=new MotionEvent.PointerCoords();cc[i].x=x+(i-.5f)*distance;cc[i].y=y;cc[i].pressure=1;
        }
        MotionEvent event=MotionEvent.obtain(1000,time,action,2,pp,cc,0,0,1,1,0,0,android.view.InputDevice.SOURCE_TOUCHSCREEN,0);
        b.onTouchEvent(event);event.recycle();
    }
    static Cad scene() throws Exception{
        File f=File.createTempFile("tilecheck",".dxf");
        try(PrintWriter p=new PrintWriter(new OutputStreamWriter(new FileOutputStream(f),"UTF-8"))){
            p.println("0\nSECTION\n2\nHEADER\n9\n$ACADVER\n1\nAC1027\n0\nENDSEC\n0\nSECTION\n2\nBLOCKS\n0\nBLOCK\n2\nLight\n0\nCIRCLE\n10\n2\n20\n1\n40\n10\n0\nENDBLK\n0\nENDSEC\n0\nSECTION\n2\nENTITIES");
            p.println("0\nINSERT\n2\nLight\n10\n400\n20\n900\n41\n2\n42\n2\n50\n90\n0\nINSERT\n2\nLight\n10\n540\n20\n900\n41\n2\n42\n3");
            for(int j=0;j<1000;j++){
                int x=2*j,y=4*j;
                p.println("0\nLINE\n8\n배선\n62\n4\n10\n"+x+"\n20\n0\n11\n"+x+"\n21\n4000");
                if(j%4==0)p.println("0\nLINE\n8\n벽\n62\n8\n10\n0\n20\n"+y+"\n11\n2000\n21\n"+y);
            }
            p.println("0\nLINE\n8\n전원\n62\n1\n10\n0\n20\n1932\n11\n2000\n21\n1932");
            p.println("0\nLINE\n8\n전원\n62\n1\n10\n987\n20\n0\n11\n987\n21\n4000");
            p.println("0\nTEXT\n8\n라벨\n10\n960\n20\n2000\n40\n21\n1\n전등 분전반 L-03");
            p.println("0\nTEXT\n8\n라벨\n10\n900\n20\n1900\n40\n14\n50\n31\n1\n기계실 전기 분전반");
            p.println("0\nTEXT\n8\n라벨\n10\n730\n20\n2200\n40\n32\n1\nWWWWWWWWWWWWWWWWWWWW");
            p.println("0\nCIRCLE\n8\n원\n10\n990\n20\n2000\n40\n110");
            p.println("0\nENDSEC\n0\nEOF");
        }
        try{
            assertTrue(RuntimeEnvironment.getApplication().getAssets().addAssetPath(new File("kit/out/BaroCad.apk").getAbsolutePath())>0);
            return Plotter.read(f,Typeface.createFromAsset(RuntimeEnvironment.getApplication().getAssets(),"NanumGothic-Regular.ttf"));
        }finally{f.delete();}
    }
    static int[] pixels(Bitmap b){
        int[] x=new int[W*H];b.getPixels(x,0,W,0,0,W,H);return x;
    }
    static void assertSeams(Bitmap cached,Bitmap vector){
        int[] a=pixels(cached),b=pixels(vector);int diff=0,seams=0;
        for(int i=0;i<a.length;i++){
            int x=i%W,y=i/W;
            if(absDelta(a[i],b[i])>32){
                diff++;
                if(x%512<3||x%512>508||y%512<3||y%512>508)seams++;
            }
        }
        System.out.println("Direct vs tiled, >32 channel difference: "+diff+"/"+a.length+" (near seams: "+seams+")");
        assertTrue("unexpected missing or extra geometry",diff<a.length*.001);
        assertTrue("seams",seams<100);
    }
    static int absDelta(int a,int b){
        return Math.max(Math.abs(Color.red(a)-Color.red(b)),Math.max(Math.abs(Color.green(a)-Color.green(b)),Math.abs(Color.blue(a)-Color.blue(b))));
    }
    @Test public void seamsAndState()throws Exception{
        Cad d=scene();
        assertTrue(d.items.get(0).circle);assertEquals(398,d.items.get(0).x,.00001);assertEquals(904,d.items.get(0).y,.00001);
        assertEquals(20,d.items.get(0).size,.00001);
        assertFalse(d.items.get(1).circle);assertEquals(40,d.items.get(1).w(),.00001);assertEquals(60,d.items.get(1).h(),.05);
        Board b=PanTest.prepare(d);
        Bitmap tile=Bitmap.createBitmap(W,H,Bitmap.Config.ARGB_8888),direct=Bitmap.createBitmap(W,H,Bitmap.Config.ARGB_8888);
        Canvas c=new Canvas(tile);
        b.zoom=2;b.cx=1000;b.cy=2000;
        PanTest.settle(b,c);assertTrue(b.mode==RenderMode.BALANCED);
        b.setMode(RenderMode.PRECISE);b.draw(new Canvas(direct));assertSeams(tile,direct);
        b.setMode(RenderMode.BALANCED);PanTest.settle(b,c);
        // Skia splits the stroke coverage between adjacent pixels at integral
        // coordinates. Require coverage on both sides of every shared edge, and
        // compare against the directly plotted line instead of its solid colour.
        for(int x=0;x<W;x++){
            int va=tile.getPixel(x,1096),vb=direct.getPixel(x,1096);
            assertTrue("horizontal gap at "+x,Color.red(va)>95&&Color.red(va)>=Color.red(vb)-25);
        }
        for(int y=0;y<H;y++){
            int va=tile.getPixel(514,y),vb=direct.getPixel(514,y);
            assertTrue("vertical gap at "+y,Color.red(va)>95&&Color.red(va)>=Color.red(vb)-25);
        }
        // Rapidly replace generations while jobs are pending. No stale pixels.
        for(int i=0;i<9;i++){
            b.light=i%2==0;b.stroke=i%3==2;d.layer("배선").on=i%2!=0;
            b.refresh(true);b.draw(c);
        }
        PanTest.settle(b,c);assertTrue(b.mode==RenderMode.BALANCED&&b.light&&b.stroke);
        assertEquals(Plotter.background(true),tile.getPixel(300,10));
        b.setMode(RenderMode.PRECISE);b.draw(new Canvas(direct));assertSeams(tile,direct);
        b.setMode(RenderMode.BALANCED);
        for(Cad.Layer layer:d.layers.values())layer.on=false;
        b.refresh(true);b.draw(c);assertTrue(b.empty());
        for(int value:pixels(tile))if(value!=Plotter.background(true))fail("stale layer");
        for(Cad.Layer layer:d.layers.values())layer.on=true;
        b.refresh(true);b.fit();PanTest.settle(b,c);
        assertTrue(!b.empty()&&b.settled());
        // A two-finger pan and zoom keeps the world point below the midpoint.
        double z=b.zoom;
        double beforeX=b.cx+(440-W*.5)/z,beforeY=b.cy-(700-H*.5)/z;
        PanTest.move(b,MotionEvent.ACTION_DOWN,1000,1000,340,700);
        finger(b,MotionEvent.ACTION_POINTER_DOWN|(1<<8),1016,440,700,200);
        finger(b,MotionEvent.ACTION_MOVE,1032,490,650,400);b.draw(c);
        finger(b,MotionEvent.ACTION_POINTER_UP|(1<<8),1048,490,650,400);
        assertEquals(2*z,b.zoom,.00001);
        assertEquals(beforeX,b.cx+(490-W*.5)/b.zoom,.00001);
        assertEquals(beforeY,b.cy-(650-H*.5)/b.zoom,.00001);
        PanTest.move(b,MotionEvent.ACTION_UP,1000,1064,290,650);
        PanTest.settle(b,c);assertTrue(b.mode==RenderMode.BALANCED);
        b.focus(d.texts.get(0));PanTest.settle(b,c);assertTrue(b.mode==RenderMode.BALANCED&&b.settled());
        double k=b.zoom;
        PanTest.move(b,0,2000,2000,1000,300);
        for(int i=1;i<=60;i++){
            PanTest.move(b,2,2000,2000+i*12,1000-(i*197)%930,300+(i*61)%1200);b.draw(c);PanTest.idle();
        }
        PanTest.move(b,1,2000,2800,0,0);PanTest.settle(b,c);
        assertEquals(k,b.zoom,.00001);assertTrue(b.mode==RenderMode.BALANCED);
        b.change(1.5);b.draw(c);b.show(null);PanTest.idle();
        b.draw(c);assertEquals(Plotter.background(true),tile.getPixel(W/2,H/2));
        tile.recycle();direct.recycle();
    }
}

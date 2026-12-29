// SPDX-License-Identifier: GPL-3.0-or-later
package kr.field.viewer;
import android.app.Application;
import android.graphics.*;
import android.os.Looper;
import android.view.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import org.robolectric.*;
import org.robolectric.annotation.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

/** Reproducible CPU draw comparison, NOT an estimate of phone frame rate. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk=34,manifest=Config.NONE,qualifiers="ko-rKR-w390dp-h800dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class PanTest {
    static final int WIDTH=1080,HEIGHT=1920;
    static Cad make() throws Exception {
        File f=File.createTempFile("electrical_",".dxf");
        try (PrintWriter p=new PrintWriter(new BufferedWriter(new OutputStreamWriter(new FileOutputStream(f),"UTF-8")))){
            p.println("0\nSECTION\n2\nHEADER\n9\n$ACADVER\n1\nAC1027\n0\nENDSEC\n0\nSECTION\n2\nBLOCKS\n0\nBLOCK\n2\nROOM");
            p.println("0\nLWPOLYLINE\n8\n벽\n62\n8\n70\n1\n10\n1\n20\n1\n10\n199\n20\n1\n10\n199\n20\n149\n10\n1\n20\n149");
            for(int y:new int[]{38,110})for(int x:new int[]{25,95,165}){
                p.println("0\nCIRCLE\n8\n전등\n62\n2\n10\n"+x+"\n20\n"+y+"\n40\n10");
                for(int d:new int[]{-7,7})p.println("0\nLINE\n8\n전등\n62\n2\n10\n"+(x-7)+"\n20\n"+(y+d)+"\n11\n"+(x+7)+"\n21\n"+(y-d));
            }
            for(int i=0;i<5;i++)p.println("0\nLINE\n8\n배선\n62\n4\n10\n25\n20\n"+(32+i*18)+"\n11\n165\n21\n"+(38+i*18));
            p.println("0\nTEXT\n8\n라벨\n10\n12\n20\n58\n40\n18\n1\n전등 분전반 L-03");
            p.println("0\nENDBLK\n0\nENDSEC\n0\nSECTION\n2\nENTITIES");
            for(int j=0;j<80;j++)for(int i=0;i<50;i++)
                p.println("0\nINSERT\n2\nROOM\n10\n"+(200*i+3000000)+"\n20\n"+(150*j+7000000));
            p.println("0\nENDSEC\n0\nEOF");
        }
        try{return Cad.read(f);}finally{f.delete();}
    }
    static Board prepare(Cad d) throws Exception{
        Application app=RuntimeEnvironment.getApplication();
        assertTrue(app.getAssets().addAssetPath(new File(System.getProperty("test.apk","kit/out/BaroCad.apk")).getAbsolutePath())>0);
        Board b=new Board(app,Typeface.createFromAsset(app.getAssets(),"NanumGothic-Regular.ttf"));
        b.measure(View.MeasureSpec.makeMeasureSpec(WIDTH,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(HEIGHT,View.MeasureSpec.EXACTLY));
        b.layout(0,0,WIDTH,HEIGHT);b.show(d);return b;
    }
    static void move(Board b,int action,long start,long now,float x,float y){
        MotionEvent e=MotionEvent.obtain(start,now,action,x,y,0);
        b.onTouchEvent(e);e.recycle();
    }
    static void idle()throws Exception{
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }
    static void settle(Board b,Canvas c)throws Exception{
        b.draw(c);
        long start=System.nanoTime();
        java.lang.reflect.Method check=null;
        try{check=Board.class.getDeclaredMethod("settled");check.setAccessible(true);}
        catch(NoSuchMethodException oldVersion){return;}
        while(!(boolean)check.invoke(b)){
            if(System.nanoTime()-start>TimeUnit.SECONDS.toNanos(18))throw new AssertionError("Cache did not settle");
            Thread.sleep(6);idle();b.draw(c);
        }
        b.draw(c);
    }
    @Test public void pan()throws Exception {
        Cad d=make();System.out.printf(Locale.ROOT,"scene %d marks, %d vertices, %d labels%n",d.items.size(),d.vertices,d.texts.size());
        Board b=prepare(d);
        Bitmap image=Bitmap.createBitmap(WIDTH,HEIGHT,Bitmap.Config.ARGB_8888);Canvas c=new Canvas(image);
        long start=1000;
        for(int z:new int[]{1,3,10}){
            b.fit();if(z>1)b.change(z);
            long startup=System.nanoTime();settle(b,c);
            double initial=(System.nanoTime()-startup)/1e6;
            int n=Integer.getInteger("steps",48);
            double[] times=new double[n];double origX=b.cx,origY=b.cy;
            move(b,MotionEvent.ACTION_DOWN,start,start,875,1120);
            for(int i=1;i<=n;i++){
                long now=System.nanoTime();idle();
                move(b,MotionEvent.ACTION_MOVE,start,start+i*16,875-720f*i/n,1120-250f*i/n);
                b.draw(c);
                double ms=(System.nanoTime()-now)/1e6;times[i-1]=ms;
                if(ms<16)Thread.sleep((long)(16-ms));
            }
            assertEquals(720,(b.cx-origX)*b.zoom,.01);
            assertEquals(250,(origY-b.cy)*b.zoom,.01);
            move(b,MotionEvent.ACTION_UP,start,start+(n+1)*16,155,870);
            long finish=System.nanoTime();settle(b,c);
            double release=(System.nanoTime()-finish)/1e6;
            Arrays.sort(times);System.out.printf(Locale.ROOT,"x%d, %d samples, median %.3f ms, p95 %.3f ms, max %.3f ms, prep %.1f ms, release %.1f ms%n",z,n,times[n/2],times[(int)Math.floor(n*.95)],times[n-1],initial,release);
            if(Boolean.getBoolean("write.images"))try(FileOutputStream out=new FileOutputStream("pan-"+z+".png")){image.compress(Bitmap.CompressFormat.PNG,100,out);}
            start+=3000;
        }
        b.show(null);image.recycle();
    }
}

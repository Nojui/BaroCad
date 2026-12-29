package kr.field.viewer;
import android.graphics.*;
import android.os.Looper;
import android.view.*;
import android.content.res.*;
import java.io.*;
import java.util.concurrent.TimeUnit;
import org.robolectric.*;
import org.robolectric.annotation.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;
@RunWith(RobolectricTestRunner.class)
@Config(sdk=34,manifest=Config.NONE,qualifiers="ko-rKR-w390dp-h800dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class ScreenTest {
    static void snap(Main app,String name) throws Exception {
        View v=app.base;int w=780,h=1600;
        v.measure(View.MeasureSpec.makeMeasureSpec(w,1073741824),View.MeasureSpec.makeMeasureSpec(h,1073741824));
        v.layout(0,0,w,h);v.measure(View.MeasureSpec.makeMeasureSpec(w,1073741824),View.MeasureSpec.makeMeasureSpec(h,1073741824));v.layout(0,0,w,h);v.getViewTreeObserver().dispatchOnPreDraw();Bitmap image=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
        v.draw(new Canvas(image));
        try(FileOutputStream out=new FileOutputStream(name+".png")){image.compress(Bitmap.CompressFormat.PNG,100,out);}
        image.recycle();
    }
    static Cad decodeDWG(File source)throws Exception {
        org.robolectric.android.controller.ServiceController<Decoder> dc=Robolectric.buildService(Decoder.class).create();
        Decoder service=dc.get();
        android.os.Messenger m=new android.os.Messenger(service.onBind(new android.content.Intent()));
        android.os.Message job=android.os.Message.obtain(null,1);
        android.os.Bundle b=new android.os.Bundle();
        File to=File.createTempFile("hostRead", ".dxf");
        b.putParcelable("i",android.os.ParcelFileDescriptor.open(source,android.os.ParcelFileDescriptor.MODE_READ_ONLY));
        b.putParcelable("o",android.os.ParcelFileDescriptor.open(to,android.os.ParcelFileDescriptor.MODE_WRITE_ONLY));
        job.setData(b);
        java.util.concurrent.atomic.AtomicInteger status=new java.util.concurrent.atomic.AtomicInteger(-20);
        job.replyTo=new android.os.Messenger(new android.os.Handler(Looper.getMainLooper(),reply->{status.set(reply.arg1);return true;}));
        m.send(job);
        for(int i=0;i<500&&status.get()==-20;i++){
            Shadows.shadowOf(Looper.getMainLooper()).idle();Thread.sleep(10);
        }
        assertEquals(0,status.get());dc.destroy();
        Cad ret=Cad.read(to);to.delete();return ret;
    }
    @Test public void screen() throws Exception{
        String apk=new File("kit/out/BaroCad.apk").getAbsolutePath();
        android.app.Application app=RuntimeEnvironment.getApplication();
        int cookie=app.getAssets().addAssetPath(apk);assertTrue(cookie>0);

        org.robolectric.android.controller.ActivityController<Main> controller=Robolectric.buildActivity(Main.class);
        Main a=controller.get();
        a.getAssets().addAssetPath(apk);
        a.setTheme(android.R.style.Theme_Material_NoActionBar);
        controller.setup();
        snap(a,"home");
        a.open(null);a.loading.get(20,TimeUnit.SECONDS);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertNotNull(a.board);snap(a,"demo");
        assertEquals(16,a.board.doc.texts.size());
        double zoom=a.board.zoom;
        a.showSearch();a.search.setText("분전반");a.find();snap(a,"search");
        assertEquals(1,a.found.size());assertTrue(a.board.zoom>zoom);
        a.hideSearch();a.board.fit();a.board.doc.layer("05_분전반").on=false;
        a.showSearch();a.search.setText("분전반");a.find();assertEquals(0,a.found.size());
        a.hideSearch();a.board.change(2);assertTrue(a.board.zoom>zoom);
        assertEquals(16,decodeDWG(new File("kit/assets/demo.dwg")).texts.size());
        a.filename="HangulCheck.dwg";a.viewer(decodeDWG(new File("kit/tests/HangulCheck.dwg")));snap(a,"korean");
        a.showSearch();a.search.setText("전등분전반");a.find();assertEquals(6,a.found.size());a.step(-1);assertEquals(5,a.idx);
        a.layers();a.home();
        controller.pause().stop().destroy();
    }

}

// SPDX-License-Identifier: GPL-3.0-or-later
package kr.field.viewer;
import android.graphics.*;
import android.view.*;
import android.widget.*;
import android.net.Uri;
import java.io.*;
import org.robolectric.*;
import org.robolectric.annotation.*;
import org.robolectric.android.controller.ActivityController;
import org.junit.*;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;
import static kr.field.viewer.Main.*;

/** Actual views from the application with fictional local CAD samples. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk=34,manifest=Config.NONE,qualifiers="ko-rKR-w360dp-h640dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class StoreTest {
    void save(Bitmap b,String path)throws Exception{
        try(OutputStream w=new FileOutputStream("store/"+path+".png")){assertTrue(b.compress(Bitmap.CompressFormat.PNG,100,w));}
        b.recycle();
    }
    void screen(View view,String name)throws Exception{
        int w=1080,h=1920;
        for(int i=0;i<2;i++){
            view.measure(View.MeasureSpec.makeMeasureSpec(w,1073741824),View.MeasureSpec.makeMeasureSpec(h,1073741824));
            view.layout(0,0,w,h);
        }
        view.getViewTreeObserver().dispatchOnPreDraw();
        Bitmap b=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
        Canvas c=new Canvas(b);c.drawColor(BG);view.draw(c);save(b,name);
    }
    static void icon(Canvas c){
        Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(7);p.setStrokeCap(Paint.Cap.SQUARE);p.setColor(SEA);
        Path q=new Path();q.moveTo(64,27);q.lineTo(27,27);q.lineTo(27,81);q.lineTo(46,81);
        q.moveTo(65,81);q.lineTo(81,81);q.lineTo(81,45);q.moveTo(27,54);q.lineTo(51,54);q.lineTo(51,30);
        q.moveTo(51,54);q.lineTo(60,54);c.drawPath(q,p);
        p.setStyle(Paint.Style.FILL);p.setColor(Color.WHITE);c.drawRect(69,16,79,42,p);c.drawRect(61,24,87,34,p);
        q.reset();q.moveTo(46,81);q.lineTo(46,63);q.quadTo(64,64,65,81);p.setStrokeWidth(3);
        p.setStrokeCap(Paint.Cap.BUTT);p.setStyle(Paint.Style.STROKE);c.drawPath(q,p);
    }
    void artwork(Main a)throws Exception{
        Bitmap b=Bitmap.createBitmap(512,512,Bitmap.Config.ARGB_8888);Canvas c=new Canvas(b);c.drawColor(0xff102839);
        c.scale(512f/108,512f/108);icon(c);save(b,"Icon");
        b=Bitmap.createBitmap(1024,500,Bitmap.Config.ARGB_8888);c=new Canvas(b);
        Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setShader(new LinearGradient(0,0,1024,500,0xff081522,0xff113444,Shader.TileMode.CLAMP));c.drawPaint(p);p.setShader(null);
        c.save();c.translate(77,105);c.scale(.82f,.82f);icon(c);c.restore();
        p.setTypeface(Typeface.create(a.face,Typeface.BOLD));p.setTextSize(76);p.setColor(Color.WHITE);
        c.drawText("바로도면",88,273,p);
        p.setTypeface(a.face);p.setColor(SEA);p.setTextSize(28);
        c.drawText("DWG · DXF  오프라인 뷰어",91,341,p);
        Glyph.Blueprint plan=new Glyph.Blueprint(a);plan.layout(0,0,531,229);c.save();c.translate(446,134);
        plan.draw(c);c.restore();save(b,"Feature");
    }
    @Test public void assets()throws Exception{
        new File("store").mkdirs();
        String apk=new File("kit/out/BaroCad.apk").getAbsolutePath();
        assertTrue(RuntimeEnvironment.getApplication().getAssets().addAssetPath(apk)>0);
        ActivityController<Main> controller=Robolectric.buildActivity(Main.class);Main a=controller.get();
        a.getAssets().addAssetPath(apk);a.setTheme(android.R.style.Theme_Material_NoActionBar);controller.setup();
        artwork(a);
        Cad demo=Plotter.read(new File("kit/assets/demo.dxf"),a.face);
        Cad old=Plotter.read(AboutUiTest.plan("Office_A.dxf"),a.face),now=Plotter.read(AboutUiTest.plan("Office_B.dxf"),a.face);
        Uri first=Uri.parse("content://sample/E-301"),second=Uri.parse("content://sample/E-101");
        a.catalog.draw(first,demo);a.catalog.draw(second,old);
        a.catalog.images.put(Catalog.id(first),BitmapFactory.decodeFile(a.catalog.preview(first).getAbsolutePath()));
        a.catalog.images.put(Catalog.id(second),BitmapFactory.decodeFile(a.catalog.preview(second).getAbsolutePath()));
        a.prefs.edit().putString("uri0",first.toString()).putString("name0","3층 전등설비 평면도.dxf")
            .putString("uri1",second.toString()).putString("name1","전기실 상세도.dxf").apply();
        a.home();screen(a.base,"02-home");
        a.filename="예제 · 전등설비 평면도.dxf";a.viewer(demo);screen(a.base,"01-plan");
        a.showSearch();a.search.setText("분전반");a.find();a.board.change(.45);screen(a.base,"03-search");
        a.hideSearch();a.desk.tabs.clear();
        a.filename="조명 A.dxf";a.viewer(old);Sources.Sheet s=a.sheet;
        a.filename="조명 B.dxf";a.viewer(now);screen(a.base,"04-tabs");
        a.field.start(Notes.AREA);Notes.Mark m=a.board.notes.draft;
        m.point(500,500);m.point(7900,500);m.point(7900,7100);m.point(500,7100);a.field.status();
        a.board.change(2.1);a.board.cx=4200;a.board.cy=4350;
        screen(a.base,"05-measure");
        a.field.start(Notes.VIEW);
        a.desk.activate(s,old.pages.layouts.get("Detail"));screen(a.base,"06-layout");
        LinearLayout view=new Revision(old,now).panel(a,"조명 A.dxf","조명 B.dxf");
        view.addView(a.button("비교 닫기",SEA,CARD,()->{}),a.lp(M,48));a.base.removeAllViews();a.base.addView(view);screen(a.base,"07-compare");
        controller.pause().stop().destroy();
    }
}

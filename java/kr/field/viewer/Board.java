// SPDX-License-Identifier: GPL-3.0-or-later
package kr.field.viewer;

import android.content.Context;
import android.graphics.*;
import android.view.*;
import android.widget.Toast;
import static java.lang.Math.*;

final class Board extends View {
    private final float density;
    private final Typeface face;
    private final GestureDetector taps;
    private final Paint overlay=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint label=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF badge=new RectF();
    private final Runnable finishPinch=()->{pinching=false;invalidate();};
    private Cad.Box bounds;
    private Plotter direct;
    private PanCache cache;
    private boolean pending=true,drag,pinching;
    private float prevX,prevY,prevDist;
    private long lastRatio=-1;
    Cad doc;
    Notes notes;
    boolean restoreOnLayout;
    double worldX(float screen){return cx+(screen-getWidth()*.5)/zoom;}
    double worldY(float screen){return cy-(screen-getHeight()*.5)/zoom;}
    void savePose(){if(notes!=null&&!pending&&!restoreOnLayout)notes.savePose(this);}
    void jump(Notes.Mark m){
        cx=(m.l+m.r)*.5;cy=(m.b+m.t)*.5;
        if(max(m.w(),m.h())>1e-12)zoom=max(home,min(home*1e9,
                .67*min(getWidth()/max(1e-12,m.w()),getHeight()/max(1e-12,m.h()))));
        pending=false;redraw();
    }
    Cad.Item selection;
    Appearance style=Appearance.DEFAULT;
    boolean pickNext,held;
    final Path activeOutline=new Path();
    void pick(MotionEvent e){
        if(doc==null||!(getContext() instanceof Main)||notes==null||notes.mode!=Notes.VIEW)return;
        Main host=(Main)getContext();if(host.board!=this)return;
        pickNext=false;
        LayerUi.identify(host,this,worldX(e.getX()),worldY(e.getY()),12*density/zoom);
    }
    double cx,cy,zoom=1,home=1;
    boolean light,stroke,legacyColors;
    RenderMode mode=RenderMode.BALANCED;
    Runnable zoomChanged;

    Board(Context context,Typeface face){
        super(context);
        this.face=face;
        density=getResources().getDisplayMetrics().density;
        label.setTextSize(12*density);label.setTypeface(face);label.setTextAlign(Paint.Align.CENTER);
        label.setColor(0xffbeeee4);
        setContentDescription("도면 영역. 두 손가락으로 확대하고 한 손가락으로 이동하세요.");
        taps=new GestureDetector(context,new GestureDetector.SimpleOnGestureListener(){
            @Override public boolean onDown(MotionEvent e){return true;}
            @Override public boolean onDoubleTap(MotionEvent e){moveZoom(2.3,e.getX(),e.getY());return true;}
            @Override public boolean onSingleTapConfirmed(MotionEvent e){if(pickNext)pick(e);else performClick();return true;}
            @Override public void onLongPress(MotionEvent e){
                if(!pinching&&doc!=null&&notes!=null&&notes.mode==Notes.VIEW){
                    held=true;performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);pick(e);
                }
            }
        });
    }

    void show(Cad d){show(d,null);}
    void show(Cad d,Notes local){
        release();held=pickNext=false;notes=local;restoreOnLayout=local!=null;doc=d;selection=null;pending=true;lastRatio=-1;
        bounds=d==null?null:d.extents();
        if(getWidth()>0&&getHeight()>0&&d!=null)fit();
        invalidate();
    }
    boolean empty(){return bounds==null||bounds.l>bounds.r;}
    void release(){
        removeCallbacks(finishPinch);drag=pinching=false;prevDist=0;
        if(cache!=null){cache.close();cache=null;}
        direct=null;
    }
    @Override protected void onDetachedFromWindow(){
        savePose();release();super.onDetachedFromWindow();
    }
    void refresh(boolean layersChanged){
        release();
        if(layersChanged&&doc!=null)bounds=doc.extents();
        invalidate();
    }
    void setMode(RenderMode next){
        if(mode==next)return;
        mode=next;
        if(cache!=null&&mode!=RenderMode.PRECISE){
            // A speed change does not invalidate exact tiles, the camera, or the current tools.
            cache.balance(mode==RenderMode.BALANCED);
            invalidate();
        }else refresh(false);
    }
    void cacheFailed(PanCache which){
        if(cache!=which)return;
        mode=RenderMode.PRECISE;release();
        Toast.makeText(getContext(),"이 도면은 정밀 모드로 전환했어요.",Toast.LENGTH_SHORT).show();
        invalidate();
    }

    private void redraw(){
        invalidate();
        if(zoomChanged==null)return;
        double ratio=zoom/home;
        long value=ratio<10?round(ratio*10):1000+round(ratio);
        if(lastRatio!=value){lastRatio=value;zoomChanged.run();}
    }
    void fit(){
        if(doc==null||getWidth()==0||getHeight()==0)return;
        Cad.Box b=empty()?doc.index:bounds;
        home=zoom=.925*min(getWidth()/max(1e-9,b.w()),getHeight()/max(1e-9,b.h()));
        cx=(b.l+b.r)/2;cy=(b.b+b.t)/2;pending=false;
        if(restoreOnLayout){restoreOnLayout=false;notes.restore(this);}
        redraw();
    }
    void focus(Cad.Item a){
        selection=a;cx=a.cx();cy=a.cy();
        zoom=max(home,min(min(.7*getWidth()/max(1e-9,a.w()),.58*getHeight()/max(1e-9,a.h())),30*density/max(1e-12,a.size)));
        pending=false;redraw();
    }
    @Override protected void onSizeChanged(int w,int h,int ow,int oh){
        if(w==0||h==0)return;
        if(pending||ow==0||oh==0)fit();
        else if(doc!=null&&!empty()){
            boolean wasFit=abs(zoom-home)<home*.0001&&abs(cx-(bounds.l+bounds.r)*.5)*zoom<1&&abs(cy-(bounds.b+bounds.t)*.5)*zoom<1;
            home=.925*min(w/max(1e-9,bounds.w()),h/max(1e-9,bounds.h()));
            if(wasFit)zoom=home;
            redraw();
        }
    }
    void change(double factor){moveZoom(factor,getWidth()*.5,getHeight()*.5);}
    void moveZoom(double factor,double x,double y){
        double next=max(home*.04,min(max(zoom,home*1e9),zoom*factor));
        cx+=(x-getWidth()*.5)*(1/zoom-1/next);cy-=(y-getHeight()*.5)*(1/zoom-1/next);
        zoom=next;redraw();
    }
    @Override public boolean performClick(){super.performClick();return true;}
    @Override public boolean onTouchEvent(MotionEvent e){
        if(doc==null)return false;
        if(e.getActionMasked()==MotionEvent.ACTION_DOWN)held=false;
        if(notes!=null&&notes.mode!=Notes.VIEW){
            pickNext=false;
            if(notes.touch(this,e))return true;
        }else taps.onTouchEvent(e);
        int action=e.getActionMasked();
        if(held&&action==MotionEvent.ACTION_MOVE)return true;
        if(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL){
            removeCallbacks(finishPinch);drag=pinching=false;prevDist=0;invalidate();return true;
        }
        int gone=action==MotionEvent.ACTION_POINTER_UP?e.getActionIndex():-1;
        int a=gone==0?1:0,b=gone==1||gone==0?2:1;
        float x=e.getX(a),y=e.getY(a),dist=0;
        if(e.getPointerCount()>b){
            dist=(float)hypot(x-e.getX(b),y-e.getY(b));
            x=(x+e.getX(b))*.5f;y=(y+e.getY(b))*.5f;
        }
        if(action==MotionEvent.ACTION_MOVE){
            drag=true;
            cx-=(x-prevX)/zoom;cy+=(y-prevY)/zoom;
            if(dist>5&&prevDist>5){
                // A pause or release always requests the exact final scale.
                pinching=true;removeCallbacks(finishPinch);postDelayed(finishPinch,90);
                moveZoom(dist/prevDist,x,y);
            }else postInvalidateOnAnimation();
        }else if(action==MotionEvent.ACTION_POINTER_UP||action==MotionEvent.ACTION_DOWN){
            removeCallbacks(finishPinch);pinching=false;invalidate();
        }
        prevX=x;prevY=y;prevDist=dist;return true;
    }

    boolean settled(){return cache==null||cache.settled();}
    private void accent(Canvas canvas,int w,int h){
        Cad.Item e=selection;
        if(e==null||!e.visible())return;
        if(e.text==null&&(e.path!=null||e.circle)){
            overlay.setColor(0xffffbc41);overlay.setStrokeWidth(max(2,2.2f*density));
            overlay.setStyle(Paint.Style.STROKE);activeOutline.rewind();activeOutline.setFillType(Path.FillType.EVEN_ODD);
            if(e.circle)activeOutline.addCircle((float)((e.x-cx)*zoom+w*.5),(float)((cy-e.y)*zoom+h*.5),(float)(e.size*zoom),Path.Direction.CW);
            else{
                boolean begin=true;
                for(int j=0;j<e.path.length;j+=2){
                    if(Double.isNaN(e.path[j])){begin=true;continue;}
                    float u=(float)((e.world(j)-cx)*zoom+w*.5),v=(float)((cy-e.world(j+1))*zoom+h*.5);
                    if(begin)activeOutline.moveTo(u,v);else activeOutline.lineTo(u,v);
                    begin=false;
                }
            }
            if(e.crop!=null){
                if(direct==null)direct=new Plotter(face,density,legacyColors).appearance(style);
                direct.clip(canvas,e.crop,cx,cy,w*.5,h*.5,zoom);
            }
            canvas.drawPath(activeOutline,overlay);
            if(e.fill){overlay.setColor(0x66ffbb33);overlay.setStyle(Paint.Style.FILL);canvas.drawPath(activeOutline,overlay);}
            if(e.crop!=null)canvas.restore();
            return;
        }
        float x=(float)((e.l-cx)*zoom+w*.5)-6,y=(float)((cy-e.t)*zoom+h*.5)-6;
        float r=(float)((e.r-cx)*zoom+w*.5)+6,b=(float)((cy-e.b)*zoom+h*.5)+6;
        overlay.setStyle(Paint.Style.FILL);overlay.setColor(0x36ffb53d);
        canvas.drawRect(x,y,r,b,overlay);
        overlay.setStyle(Paint.Style.STROKE);overlay.setStrokeWidth(max(1,density*.8f));
        overlay.setColor(0xffffaa34);canvas.drawRect(x,y,r,b,overlay);
    }
    @Override protected void onDraw(Canvas canvas){
        if(doc==null||empty()){canvas.drawColor(style.surface(light,legacyColors));return;}
        if(pending)fit();
        final int w=getWidth(),h=getHeight();
        // Tiny drawings are cheaper to plot directly; dense sheets use cached pixels.
        if(mode!=RenderMode.PRECISE&&(doc.items.size()>900||doc.vertices>14000||doc.texts.size()>90)){
            if(cache==null){
                double fit=.925*min(w/max(1e-9,bounds.w()),h/max(1e-9,bounds.h()));
                cache=new PanCache(this,doc,bounds,face,density,light,stroke,fit);
            }
            boolean ready=cache.draw(canvas,cx,cy,zoom,w,h,pinching,drag);
            if(!ready&&!drag){
                badge.set(w*.5f-density*51,10*density,w*.5f+density*51,38*density);
                overlay.setColor(0xea152b3b);overlay.setStyle(Paint.Style.FILL);
                canvas.drawRoundRect(badge,14*density,14*density,overlay);
                canvas.drawText("도면 표시 중",w*.5f,28*density,label);
            }
        }else{
            if(direct==null)direct=new Plotter(face,density,legacyColors).appearance(style);
            direct.paint(canvas,doc,w,h,cx,cy,zoom,light,stroke,drag);
        }
        accent(canvas,w,h);
        if(notes!=null)notes.draw(this,canvas);
    }
}

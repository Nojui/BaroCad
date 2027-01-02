// SPDX-License-Identifier: GPL-3.0-or-later
package kr.field.viewer;

import android.graphics.*;
import android.os.Handler;
import android.os.Looper;
import java.util.ArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import static java.lang.Math.*;

/**
 * One view and one appearance generation. All cache bookkeeping belongs to the
 * main thread. Workers only receive immutable drawing parameters. A completed
 * bitmap is published once, then never painted into or recycled by this cache.
 * This also keeps Android's display lists safe while a tile is being replaced.
 */
final class PanCache {
    private static final int SIDE=512, EDGE=6, WIDTH=SIDE+2*EDGE;
    private static final long COST=4L*WIDTH*WIDTH, MIB=1024L*1024L;
    private final Board owner;
    private final Cad model;
    private final Cad.Box bounds;
    private final boolean light,thick,legacyColors;
    private final Appearance style;
    private final Handler ui=new Handler(Looper.getMainLooper());
    private final ExecutorService pool;
    private final ThreadLocal<Plotter> brushes;
    private final Paint smooth=new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint fast=new Paint();
    private final RectF dest=new RectF();
    private final Page whole;
    private final int capacity;
    private volatile boolean closed;
    private int jobs;
    private boolean ready;
    private Grid front,previous;
    private long epoch;
    private static final int THREADS=2;

    private static final class Page {
        final long col,row;
        final int w,h;
        final double cx,cy,z;
        volatile boolean cancelled;
        boolean busy,onscreen;
        double priority;
        long used;
        Bitmap image;
        Page(long col,long row,int w,int h,double cx,double cy,double z){
            this.col=col;this.row=row;this.w=w;this.h=h;
            this.cx=cx;this.cy=cy;this.z=z;
        }
    }
    private final class Grid {
        final double ox,oy,z;
        final ArrayList<Page> tiles=new ArrayList<>();
        long left=Long.MAX_VALUE,right,top,bottom;
        int lastW,lastH;
        Grid(double x,double y,double z,int w,int h){
            this.z=z;
            ox=x-floor(w*.5)/z;oy=y+floor(h*.5)/z;
        }
        Page lookup(long x,long y){
            for(int i=0;i<tiles.size();i++){
                Page p=tiles.get(i);
                if(p.col==x&&p.row==y)return p;
            }
            return null;
        }
        void forget(int i){
            Page p=tiles.remove(i);p.cancelled=true;p.image=null;
        }
        void dispose(){for(int i=tiles.size()-1;i>=0;i--)forget(i);}
        // Retain sharp pixels as a temporary backdrop while the new scale fills.
        void freeze(int spare){
            for(int i=tiles.size()-1;i>=0;i--){
                Page p=tiles.get(i);
                if(!p.onscreen||p.image==null)forget(i);
            }
            while(tiles.size()>spare)forget(tiles.size()-1);
        }
        void request(double cx,double cy,int w,int h){
            double x=(cx-ox)*z,y=(oy-cy)*z;
            long l=(long)floor((x-w*.5-.5)/SIDE),r=(long)floor((x+w*.5+.5)/SIDE);
            long t=(long)floor((y-h*.5-.5)/SIDE),b=(long)floor((y+h*.5+.5)/SIDE);
            if(l==left&&r==right&&t==top&&b==bottom&&w==lastW&&h==lastH)return;
            left=l;right=r;top=t;bottom=b;lastW=w;lastH=h;
            long now=++epoch;
            // Prioritize the visible rectangle and keep a ring of adjacent tiles.
            // There is no task queue full of obsolete views during a fast swipe.
            for(long j=t-1;j<=b+1;j++)for(long i=l-1;i<=r+1;i++){
                double mx=ox+(i+.5)*SIDE/z,my=oy-(j+.5)*SIDE/z;
                double span=(SIDE*.5+32)/z;
                if(!bounds.overlaps(mx-span,my-span,mx+span,my+span))continue;
                Page p=lookup(i,j);
                if(p==null){
                    p=new Page(i,j,WIDTH,WIDTH,mx,my,z);tiles.add(p);
                }
                p.used=now;
                p.onscreen=i>=l&&i<=r&&j>=t&&j<=b;
                double dx=((i+.5)*SIDE-x)/w,dy=((j+.5)*SIDE-y)/h;
                p.priority=(p.onscreen?0:100)+dx*dx+dy*dy;
            }
            for(int i=tiles.size()-1;i>=0;i--){
                Page p=tiles.get(i);
                if(p.used!=now){
                    if(p.image==null)forget(i);
                    else {p.onscreen=false;p.priority=1000+now-p.used;}
                }
            }
            tiles.sort((a,c)->Double.compare(a.priority,c.priority));
            int needed=0;
            while(needed<tiles.size()&&tiles.get(needed).onscreen)needed++;
            int limit=max(capacity,needed);
            while(tiles.size()>limit)forget(tiles.size()-1);
            if(previous!=null)previous.freeze(max(0,limit-max(needed,tiles.size()/2)));
        }
        boolean complete(){
            for(int i=0;i<tiles.size();i++){
                Page p=tiles.get(i);
                if(!p.onscreen)break;
                if(p.image==null)return false;
            }
            return true;
        }
        boolean anyImage(){
            for(int i=0;i<tiles.size();i++)if(tiles.get(i).image!=null)return true;
            return false;
        }
        void draw(Canvas c,double cx,double cy,double zoom,int w,int h){
            double scale=zoom/z;
            double baseX=(ox-cx)*zoom+.5*w,baseY=(cy-oy)*zoom+.5*h;
            for(int i=0;i<tiles.size();i++){
                Page p=tiles.get(i);if(p.image==null)continue;
                double x=baseX+p.col*(SIDE*scale),y=baseY+p.row*(SIDE*scale);
                if(x>w+.5||y>h+.5||x+SIDE*scale<-.5||y+SIDE*scale<-.5)continue;
                // Clip to integral shared edges. A gutter on each side supplies
                // filtered samples during a pinch without seams or repeated alpha.
                int l=(int)round(x),t=(int)round(y);
                int r=(int)round(x+SIDE*scale),b=(int)round(y+SIDE*scale);
                c.save();c.clipRect(l,t,r,b);
                if(scale==1)c.drawBitmap(p.image,l-EDGE,t-EDGE,fast);
                else{
                    dest.set((float)(x-EDGE*scale),(float)(y-EDGE*scale),
                            (float)(x+(SIDE+EDGE)*scale),(float)(y+(SIDE+EDGE)*scale));
                    c.drawBitmap(p.image,null,dest,smooth);
                }
                c.restore();
            }
        }
    }

    PanCache(Board owner,Cad doc,Cad.Box bounds,Typeface face,float density,
             boolean light,boolean thick,double fit){
        this.owner=owner;style=owner.style;legacyColors=owner.legacyColors;model=doc;this.bounds=bounds;this.light=light;this.thick=thick;
        Runtime memory=Runtime.getRuntime();
        long heap=memory.maxMemory(),remaining=heap-memory.totalMemory()+memory.freeMemory();
        long budget=max(12*MIB,min(remaining/3,min(72*MIB,max(20*MIB,heap/7))));
        double w=max(1e-8,bounds.w()),h=max(1e-8,bounds.h());
        double maxPixels=min(3700000.0,budget/16.0);
        double z=min(fit,min(3500/max(w,h),sqrt(maxPixels/(w*h))));
        int sw=(int)ceil(w*z)+48,sh=(int)ceil(h*z)+48;
        whole=new Page(0,0,sw,sh,(bounds.l+bounds.r)*.5,(bounds.b+bounds.t)*.5,z);
        capacity=(int)max(8,(budget-4L*sw*sh)/COST);
        brushes=new ThreadLocal<Plotter>(){
            @Override protected Plotter initialValue(){return new Plotter(face,density,legacyColors).appearance(style);}
        };
        pool=Executors.newFixedThreadPool(THREADS,r->{
            Thread th=new Thread(r,"BaroRaster");th.setDaemon(true);
            th.setPriority(Thread.NORM_PRIORITY-1);return th;
        });
    }

    private void submit(Page p){
        jobs++;p.busy=true;
        pool.execute(()->{
            Bitmap bitmap=null;boolean error=false;
            try{
                if(!closed&&!p.cancelled){
                    bitmap=Bitmap.createBitmap(p.w,p.h,Bitmap.Config.ARGB_8888);
                    bitmap.setDensity(Bitmap.DENSITY_NONE);
                    Canvas c=new Canvas(bitmap);
                    brushes.get().paint(c,model,p.w,p.h,p.cx,p.cy,p.z,light,thick,false);
                    c.setBitmap(null);
                    if(!closed&&!p.cancelled)bitmap.prepareToDraw();
                }
            }catch(OutOfMemoryError|RuntimeException e){error=true;}
            if(closed)return;
            final Bitmap result=bitmap;
            final boolean failed=error;
            ui.post(()->{
                jobs--;p.busy=false;
                if(closed)return;
                if(!p.cancelled){
                    if(failed||result==null){owner.cacheFailed(this);return;}
                    p.image=result;
                    if(p==whole||p.onscreen)owner.postInvalidateOnAnimation();
                }
                pump();
            });
        });
    }
    private void pump(){
        if(closed||jobs>=THREADS)return;
        if(whole.image==null&&!whole.busy)submit(whole);
        if(front==null)return;
        for(int i=0;i<front.tiles.size()&&jobs<THREADS;i++){
            Page p=front.tiles.get(i);
            if(p.image==null&&!p.busy)submit(p);
        }
    }
    private void backdrop(Canvas c,double cx,double cy,double zoom,int w,int h){
        if(whole.image==null)return;
        double scale=zoom/whole.z;
        double x=(whole.cx-cx)*zoom+w*.5-whole.w*.5*scale;
        double y=(cy-whole.cy)*zoom+h*.5-whole.h*.5*scale;
        if(scale==1)c.drawBitmap(whole.image,(float)round(x),(float)round(y),fast);
        else{
            dest.set((float)x,(float)y,(float)(x+whole.w*scale),(float)(y+whole.h*scale));
            c.drawBitmap(whole.image,null,dest,smooth);
        }
    }

    // UI frames only composite ready bitmaps. Pending work is always asynchronous.
    boolean draw(Canvas c,double cx,double cy,double zoom,int w,int h,boolean pinching){
        c.drawColor(style.surface(light,legacyColors));
        boolean atOverview=abs(zoom/whole.z-1)<1e-7;
        if(!pinching){
            if(atOverview){
                if(previous!=null){previous.dispose();previous=null;}
                if(front!=null){front.dispose();front=null;}
            }else{
                if(front==null||front.z!=zoom){
                    if(front!=null&&front.anyImage()){
                        if(previous!=null)previous.dispose();
                        previous=front;previous.freeze(capacity/2);
                    }else if(front!=null)front.dispose();
                    front=new Grid(cx,cy,zoom,w,h);
                }
                front.request(cx,cy,w,h);
            }
        }
        pump();
        ready=atOverview?whole.image!=null:front!=null&&front.z==zoom&&!pinching&&front.complete();
        if(!ready||atOverview)backdrop(c,cx,cy,zoom,w,h);
        if(!atOverview){
            if(!ready&&previous!=null)previous.draw(c,cx,cy,zoom,w,h);
            if(front!=null)front.draw(c,cx,cy,zoom,w,h);
        }
        if(ready&&previous!=null){previous.dispose();previous=null;}
        return ready;
    }
    boolean settled(){return ready&&jobs==0;}
    void close(){
        if(closed)return;
        closed=true;pool.shutdownNow();whole.image=null;
        if(front!=null)front.dispose();
        if(previous!=null)previous.dispose();
    }
}

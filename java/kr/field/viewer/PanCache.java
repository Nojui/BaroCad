// SPDX-License-Identifier: GPL-3.0-or-later
package kr.field.viewer;

import android.graphics.*;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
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

    // In balanced mode a rapid pinch can cross many scales before another tile is ready.
    // Keep up to two wider, local views. All pixels, including the margins, share one budget.
    private static final long STEP_MS=56;
    private static final double[] SPANS={2.5,6};
    private final Page[] wider=new Page[SPANS.length];
    private final Level[] order=new Level[3+SPANS.length];
    private boolean balanced,previewsFailed,moving,gesturing;
    private long lastStep;
    private int reserved;
    private static class Level {
        final double z;
        Level(double z){this.z=z;}
        double mismatch(double zoom){return max(zoom/z,z/zoom);}
    }
    private static final class Page extends Level {
        final long col,row;
        final int w,h;
        final double cx,cy;
        volatile boolean cancelled;
        boolean busy,onscreen;
        double priority;
        long used;
        Bitmap image;
        Page(long col,long row,int w,int h,double cx,double cy,double z){
            super(z);this.col=col;this.row=row;this.w=w;this.h=h;
            this.cx=cx;this.cy=cy;
        }
        boolean covers(double x,double y,double zoom,int width,int height){
            return (abs(x-cx)*2+width/zoom)*z<=w-1&&(abs(y-cy)*2+height/zoom)*z<=h-1;
        }
        void drop(){cancelled=true;image=null;}
    }
    private final class Grid extends Level {
        final double ox,oy;
        final ArrayList<Page> tiles=new ArrayList<>();
        long left=Long.MAX_VALUE,right,top,bottom;
        int lastW,lastH;
        Grid(double x,double y,double z,int w,int h){
            super(z);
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
            tiles.remove(i).drop();
        }
        void dispose(){for(int i=tiles.size()-1;i>=0;i--)forget(i);}
        // Retain sharp pixels as a temporary backdrop while the new scale fills.
        void freeze(int spare){
            for(int i=tiles.size()-1;i>=0;i--){
                Page p=tiles.get(i);
                // Keep recent neighbours for a small zoom-out when memory permits.
                if(p.image==null||!p.onscreen&&(!balanced||p.priority>=1000))forget(i);
            }
            while(tiles.size()>spare)forget(tiles.size()-1);
        }
        boolean hasDetail(double mx,double my){
            Page p=lookup((long)floor((mx-ox)*z/SIDE),(long)floor((oy-my)*z/SIDE));
            return p!=null&&p.image!=null;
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
                // Prefer newly exposed tiles over areas with a usable previous tile.
                if(balanced&&p.onscreen&&previous!=null&&previous.hasDetail(mx,my))p.priority+=8;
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
            if(balanced&&capacity-reserved<needed)dropWider();
            int limit=max(capacity-reserved,needed);
            if(previous!=null){
                previous.freeze(max(0,limit-max(needed,tiles.size()/2)));
                if(balanced)limit-=previous.tiles.size();
            }
            while(tiles.size()>limit)forget(tiles.size()-1);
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
        balanced=owner.mode==RenderMode.BALANCED;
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

    void balance(boolean enable){
        if(enable==balanced)return;
        balanced=enable;lastStep=0;
        if(!enable)dropWider();
        if(front!=null)front.lastW=-1;
    }
    private void dropWider(){
        for(int i=0;i<wider.length;i++){
            if(wider[i]!=null)wider[i].drop();
            wider[i]=null;
        }
        reserved=0;
    }
    // Only use spare space after the current viewport is sharp. Never replace a fallback
    // while it is still providing coverage for a zoom transition.
    private void prepareWider(double cx,double cy,double zoom,int w,int h){
        int count=0;
        while(count<SPANS.length&&zoom>=whole.z*(1.28*SPANS[count]))count++;
        int visible=0;
        for(Page p:front.tiles)if(p.onscreen)visible++;
        int spare=min(16,min(capacity/3,capacity-visible-3));
        if(count==0||spare<2||previewsFailed){dropWider();return;}
        if(spare<6)count=1;
        long pixels=(spare/count)*COST/4;
        double scale=min(1,min(3000.0/max(w+16,h+16),sqrt(pixels/((w+16.0)*(h+16.0)))));
        if(scale<.45){dropWider();return;}
        int sw=(int)((w+16)*scale),sh=(int)((h+16)*scale);
        int slots=(int)((4L*sw*sh+COST-1)/COST);
        reserved=0;
        for(int i=0;i<wider.length;i++){
            Page page=wider[i];
            double z=zoom*scale/SPANS[i];
            if(i>=count||z<whole.z*1.2){
                if(page!=null)page.drop();
                wider[i]=null;continue;
            }
            if(page==null||page.w!=sw||page.h!=sh||page.mismatch(z)>1.18||
                    abs(page.cx-cx)*z>.16*sw||abs(page.cy-cy)*z>.16*sh){
                if(page!=null)page.drop();
                wider[i]=new Page(0,0,sw,sh,cx,cy,z);
            }
            reserved+=slots;
        }
        while(front.tiles.size()>capacity-reserved)front.forget(front.tiles.size()-1);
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
                    brushes.get().paint(c,model,p.w,p.h,p.cx,p.cy,p.z,light,thick,false,()->p.cancelled||closed);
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
                    if(failed||result==null){
                        if(p==wider[0]||p==wider[1]){
                            previewsFailed=true;dropWider();pump();return;
                        }
                        owner.cacheFailed(this);return;
                    }
                    p.image=result;
                    if(p==whole||p.onscreen||balanced&&!ready)owner.postInvalidateOnAnimation();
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
            if(balanced&&gesturing&&!p.onscreen)break;
            if(p.image==null&&!p.busy)submit(p);
        }
        if(balanced&&ready&&!moving&&jobs==0){
            // At most one speculative job. Keep the other worker free for new detail.
            for(Page page:wider)if(page!=null&&page.image==null&&!page.busy){submit(page);break;}
        }
    }
    private void backdrop(Page page,Canvas c,double cx,double cy,double zoom,int w,int h){
        if(page.image==null)return;
        double scale=zoom/page.z;
        double x=(page.cx-cx)*zoom+w*.5-page.w*.5*scale;
        double y=(cy-page.cy)*zoom+h*.5-page.h*.5*scale;
        if(scale==1)c.drawBitmap(page.image,(float)round(x),(float)round(y),fast);
        else{
            dest.set((float)x,(float)y,(float)(x+page.w*scale),(float)(y+page.h*scale));
            c.drawBitmap(page.image,null,dest,smooth);
        }
    }
    // Draw the closest available scale last, even while zooming out. A low-resolution
    // full drawing must never cover better pixels just because it finished later.
    private int insert(int count,Level item,double zoom){
        if(item==null||item instanceof Page&&((Page)item).image==null)return count;
        int i=count;
        while(i>0&&order[i-1].mismatch(zoom)<item.mismatch(zoom)){
            order[i]=order[i-1];i--;
        }
        order[i]=item;
        return count+1;
    }
    private void composite(Canvas c,double cx,double cy,double zoom,int w,int h){
        int n=insert(0,whole,zoom);
        for(Page p:wider)n=insert(n,p,zoom);
        n=insert(n,previous,zoom);n=insert(n,front,zoom);
        int first=0;
        for(int i=n-1;i>0;i--){
            if(order[i] instanceof Page&&((Page)order[i]).covers(cx,cy,zoom,w,h)){
                first=i;break;
            }
        }
        for(int i=0;i<n;i++){
            Level level=order[i];order[i]=null;
            if(i<first)continue;
            if(level instanceof Page)backdrop((Page)level,c,cx,cy,zoom,w,h);
            else ((Grid)level).draw(c,cx,cy,zoom,w,h);
        }
    }
    private void request(double cx,double cy,double zoom,int w,int h){
        long now=SystemClock.uptimeMillis();
        boolean change=front==null||front.z!=zoom;
        if(gesturing&&front!=null&&change){
            // Reuse tiles between samples. Never request an unbounded grid for a scale jump.
            change=front.mismatch(zoom)>1.2&&(lastStep==0||now-lastStep>=STEP_MS);
            if(!change&&front.mismatch(zoom)>1.28)return;
        }
        if(change){
            if(front!=null&&front.anyImage()){
                if(previous!=null)previous.dispose();
                previous=front;previous.freeze((capacity-reserved)/2);
            }else if(front!=null)front.dispose();
            front=new Grid(cx,cy,zoom,w,h);
            if(gesturing)lastStep=now;
        }
        if(front.z==zoom)front.request(cx,cy,w,h);
        else front.request(cx,cy,(int)ceil(w*front.z/zoom),(int)ceil(h*front.z/zoom));
    }

    // UI frames only composite ready bitmaps. Pending work is always asynchronous.
    boolean draw(Canvas c,double cx,double cy,double zoom,int w,int h,boolean pinching,boolean drag){
        c.drawColor(style.surface(light,legacyColors));
        boolean atOverview=abs(zoom/whole.z-1)<1e-7;
        gesturing=pinching;moving=drag;
        if(!pinching)lastStep=0;
        if(!pinching||balanced){
            if(atOverview){
                if(!pinching){
                    if(previous!=null){previous.dispose();previous=null;}
                    if(front!=null){front.dispose();front=null;}
                    dropWider();
                }
            }else request(cx,cy,zoom,w,h);
        }
        boolean exact=!atOverview&&front!=null&&front.z==zoom&&front.complete();
        ready=atOverview?whole.image!=null:exact&&!pinching;
        if(ready&&previous!=null){
            previous.dispose();previous=null;
            if(balanced&&exact){
                // Refill any neighbours discarded while two tile grids shared the budget.
                front.lastW=-1;front.request(cx,cy,w,h);
            }
        }
        if(balanced&&ready&&!atOverview&&!drag)prepareWider(cx,cy,zoom,w,h);
        pump();
        if(balanced&&exact)front.draw(c,cx,cy,zoom,w,h);
        else if(balanced&&!atOverview)composite(c,cx,cy,zoom,w,h);
        else{
            if(!ready||atOverview)backdrop(whole,c,cx,cy,zoom,w,h);
            if(!atOverview){
                if(!ready&&previous!=null)previous.draw(c,cx,cy,zoom,w,h);
                if(front!=null)front.draw(c,cx,cy,zoom,w,h);
            }
        }
        return ready;
    }
    boolean settled(){return ready&&jobs==0;}
    void close(){
        if(closed)return;
        closed=true;pool.shutdownNow();whole.image=null;dropWider();
        if(front!=null)front.dispose();
        if(previous!=null)previous.dispose();
    }
}

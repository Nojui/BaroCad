// SPDX-License-Identifier: GPL-3.0-or-later
package kr.field.viewer;

import android.graphics.*;
import android.util.SparseArray;
import java.util.ArrayList;
import java.util.function.BooleanSupplier;
import static java.lang.Math.*;

/** Thread-confined paint state. Only the model and immutable style inputs are shared. */
final class Plotter {
    private static final int[] PRIMARY={
        0xffedf5ff,0xffff6264,0xffffdd54,0xff68ea98,0xff42daee,
        0xff719bff,0xffff84ea,0xffedf5ff,0xff7c94ac,0xffb4bdce
    };
    private final boolean legacy;
    private final int[] palette;
    private static final int[] CAD=aci();

    // ACI on a dark model background. Build the 24 hue groups using integer
    // channels, rather than platform-dependent HSV rounding. 0 = ByBlock fallback.
    private static int[] aci(){
        int[] colors=new int[256];
        int[] primary={0xffffff,0xff0000,0xffff00,0x00ff00,0x00ffff,0x0000ff,
                       0xff00ff,0xffffff,0x808080,0xc0c0c0};
        int[] levels={255,165,127,76,38};
        int[] gray={0,101,102,153,204,255};
        for(int i=0;i<10;i++)colors[i]=0xff000000|primary[i];
        for(int i=10;i<250;i++){
            int h=i/10-1,v=levels[(i%10)/2];
            boolean tint=(i&1)==1;
            colors[i]=Color.rgb(channel(h,v,tint),channel((h+16)%24,v,tint),channel((h+8)%24,v,tint));
        }
        for(int i=0;i<gray.length;i++)colors[250+i]=Color.rgb(gray[i],gray[i],gray[i]);
        return colors;
    }
    private static int channel(int h,int v,boolean tint){
        int part=min(4,max(0,abs(h-12)-4));
        int n=tint?4+part:2*part;
        return (v*n+(v==165&&n>=6?4:0))/8;
    }
    private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint font=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.SUBPIXEL_TEXT_FLAG);
    private final Path path=new Path();
    private final ArrayList<Cad.Item> visible=new ArrayList<>();
    private final SparseArray<Batch> batches=new SparseArray<>();
    private final float density;
    private final Typeface baseFace;
    private final Paint wire=new Paint(Paint.ANTI_ALIAS_FLAG);
    private boolean light;
    private Appearance style=Appearance.DEFAULT;
    Plotter appearance(Appearance display){style=display;return this;}
    int itemInk(Cad.Item i){
        int raw=ink(i.color);
        if(print||style.strength==100)return raw;
        return style.ink(raw,i.layer.depth,style.surface(light,legacy));
    }
    boolean print;

    private static final class Batch {
        final float[] lines=new float[4096];
        int size;
        void push(Canvas c,Paint p,int color,float x,float y,float u,float v){
            if(size==lines.length)draw(c,p,color);
            lines[size++]=x;lines[size++]=y;lines[size++]=u;lines[size++]=v;
        }
        void draw(Canvas c,Paint p,int color){
            if(size!=0){p.setColor(color);c.drawLines(lines,0,size,p);size=0;}
        }
    }

    // Use actual label advance before creating the spatial index. Wide text
    // that starts in one tile must also be queried by its neighbour.
    static Cad read(java.io.File file,Typeface face)throws java.io.IOException{
        return finish(Cad.raw(file),face);
    }
    static Cad finish(Cad raw,Typeface face)throws java.io.IOException{
        Paint measure=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.SUBPIXEL_TEXT_FLAG);
        measure.setTextSize(64);measure.setTypeface(face);
        android.util.LruCache<String,Float> widths=new android.util.LruCache<>(1024);
        return raw.finish(s->{
            Float w=widths.get(s);
            if(w==null){w=measure.measureText(s)/54f;widths.put(s,w);}
            return w;
        });
    }
    Plotter(Typeface face,float density){this(face,density,false);}
    Plotter(Typeface face,float density,boolean useLegacy){
        legacy=useLegacy;palette=legacy?new int[256]:CAD;
        this.density=density;this.baseFace=face;
        font.setTypeface(face);font.setTextSize(64);
        p.setStrokeCap(Paint.Cap.ROUND);
        if(legacy)for(int i=0;i<256;i++){
            if(i<10)palette[i]=PRIMARY[i];
            else if(i>=250){int shade=(i-250)*28+92;palette[i]=Color.rgb(shade,shade,shade);}
            else palette[i]=Color.HSVToColor(new float[]{(i/10-1)*15,i%2==0?.76f:.36f,1f-((i%10)/2)*.11f});
        }
    }
    static int background(boolean light){return background(light,false);}
    static int background(boolean light,boolean legacy){
        return legacy?(light?0xfff9fbff:0xff080f19):(light?Color.WHITE:0xff212830);
    }
    int pdfInk(int color){light=true;return ink(color);}
    int ink(int color){
        if(style.mono)return light?Color.BLACK:Color.WHITE;
        if(!legacy){
            if(color==7||color==0)return light?Color.BLACK:Color.WHITE;
            return color<0?color:palette[color&255];
        }
        int raw=color<0?color:palette[color&255];
        if(!light)return Color.red(raw)+Color.green(raw)+Color.blue(raw)<100?PRIMARY[7]:raw;
        if(color==7||color==0||raw==Color.WHITE)return 0xff132331;
        float f=.64f;
        return Color.rgb((int)(f*Color.red(raw)),(int)(f*Color.green(raw)),(int)(f*Color.blue(raw)));
    }
    private Batch batch(int color){
        Batch q=batches.get(color);
        if(q==null){
            // Bound native draw buffers. Never change the requested colour.
            if(batches.size()>=96)return null;
            batches.put(color,q=new Batch());
        }
        return q;
    }

    /** Paint one region at one scale. Screen coordinates stay local, even for large map origins. */
    void paint(Canvas canvas,Cad doc,int w,int h,double cx,double cy,double zoom,
               boolean light,boolean thick,boolean simplify){
        paint(canvas,doc,w,h,cx,cy,zoom,light,thick,simplify,null);
    }
    private static boolean cancelled(BooleanSupplier stale){
        return Thread.currentThread().isInterrupted()||stale!=null&&stale.getAsBoolean();
    }
    // A pinch can supersede a slow region long before it finishes. Poll at batch
    // boundaries so obsolete work does not hold up the next visible region.
    void paint(Canvas canvas,Cad doc,int w,int h,double cx,double cy,double zoom,
               boolean light,boolean thick,boolean simplify,BooleanSupplier stale){
        this.light=light;
        if(!print)canvas.drawColor(style.surface(light,legacy));
        final double hw=.5*w,hh=.5*h;
        final float weight=max(1,density*(thick?1.15f:.62f));
        // Extra margin keeps caps and glyphs continuous between adjacent regions.
        final double rx=(hw+12+weight)/zoom,ry=(hh+12+weight)/zoom;
        visible.clear();
        doc.index.query(visible,cx-rx,cy-ry,cx+rx,cy+ry,(print?0:simplify?1.25:.22)/zoom);
        final int count=visible.size();
        p.setStyle(Paint.Style.FILL);
        for(int i=0;i<count;i++){
            if((i&2047)==0&&cancelled(stale)){discard();return;}
            Cad.Item e=visible.get(i);
            if(!e.fill)continue;
            path.rewind();path.setFillType(Path.FillType.EVEN_ODD);
            boolean start=true;
            for(int j=0;j<e.path.length;j+=2){
                if(Double.isNaN(e.path[j])){path.close();start=true;continue;}
                float x=(float)((e.world(j)-cx)*zoom+hw);
                float y=(float)((cy-e.world(j+1))*zoom+hh);
                if(start){path.moveTo(x,y);start=false;}else path.lineTo(x,y);
            }
            if(e.crop!=null)clip(canvas,e.crop,cx,cy,hw,hh,zoom);
            path.close();p.setColor(itemInk(e));canvas.drawPath(path,p);
            if(e.crop!=null)canvas.restore();
        }
        p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(weight);
        final double right=w+weight,bottom=h+weight;
        for(int i=0;i<count;i++){
            if((i&2047)==0&&cancelled(stale)){discard();return;}
            Cad.Item e=visible.get(i);
            if(e.circle){
                float radius=(float)(e.size*zoom);
                p.setColor(itemInk(e));
                if(e.crop!=null)clip(canvas,e.crop,cx,cy,hw,hh,zoom);
            canvas.drawCircle((float)((e.x-cx)*zoom+hw),(float)((cy-e.y)*zoom+hh),radius,p);
            if(e.crop!=null)canvas.restore();
                continue;
            }
            double[] points=e.path;
            if(points==null||e.fill)continue;
            int color=itemInk(e);
            if(e.crop!=null)clip(canvas,e.crop,cx,cy,hw,hh,zoom);
            Batch q=e.crop==null?batch(color):null;
            float x=0,y=0;boolean start=true;
            for(int j=0;j<points.length;j+=2){
                if(Double.isNaN(points[j])){start=true;continue;}
                float u=(float)((e.world(j)-cx)*zoom+hw),v=(float)((cy-e.world(j+1))*zoom+hh);
                if(!start){
                    // Do not decimate sharp corners, or cross rings, at stop quality.
                    if(simplify&&abs(x-u)+abs(y-v)<.9f&&j<points.length-2&&!Double.isNaN(points[j+2]))continue;
                    if(!(x < -weight&&u < -weight || y < -weight&&v < -weight ||
                            x>right&&u>right||y>bottom&&v>bottom)){
                        if(q!=null)q.push(canvas,p,color,x,y,u,v);
                        else{p.setColor(color);canvas.drawLine(x,y,u,v,p);}
                    }
                }
                x=u;y=v;start=false;
            }
            if(e.crop!=null)canvas.restore();
        }
        for(int i=0;i<batches.size();i++)batches.valueAt(i).draw(canvas,p,batches.keyAt(i));
        for(int i=0;i<count;i++){
            if((i&1023)==0&&cancelled(stale)){discard();return;}
            Cad.Item e=visible.get(i);if(e.text==null)continue;
            double height=e.size*zoom;
            if(height<(print?.01:simplify?6:2.25)||height>120000)continue;
            if(e.crop!=null)clip(canvas,e.crop,cx,cy,hw,hh,zoom);
            Object map=doc.lettering;
            Object replacement=map instanceof Fonts.Faces?((Fonts.Faces)map).forItem(e.style):null;
            Shx shx=replacement instanceof Shx?(Shx)replacement:null;
            font.setTypeface(replacement instanceof Typeface?(Typeface)replacement:baseFace);
            font.setColor(itemInk(e));
            font.setTextAlign(e.align==0?Paint.Align.LEFT:e.align==1?Paint.Align.CENTER:Paint.Align.RIGHT);
            float sc=(float)(height/54.0);
            float nativeWidth=e.fit>0?font.measureText(e.text):1;
            float xs=e.fit>0?(float)(e.fit*zoom/max(1f,shx==null?nativeWidth:shx.show(null,e.text,font,wire,0,0))):sc*(float)e.ratio;
            canvas.save();
            canvas.translate((float)((e.x-cx)*zoom+hw),(float)((cy-e.y)*zoom+hh));
            if(e.angle!=0)canvas.rotate((float)-toDegrees(e.angle));
            canvas.scale(xs,sc);
            float base=e.vertical==3?54:e.vertical==2?26:0;
            if(shx!=null)shx.show(canvas,e.text,font,wire,base,e.align);
            else canvas.drawText(e.text,0,base,font);
            canvas.restore();if(e.crop!=null)canvas.restore();
        }
        visible.clear();
    }
    private final Path mask=new Path();
    void clip(Canvas c,Cad.Box b,double cx,double cy,double hw,double hh,double z){
        c.save();c.clipRect((float)((b.l-cx)*z+hw),(float)((cy-b.t)*z+hh),
                            (float)((b.r-cx)*z+hw),(float)((cy-b.b)*z+hh));
        if(b instanceof Clip)for(Clip cut=(Clip)b;cut!=null;cut=cut.parent)if(!cut.rect){
            mask.rewind();mask.setFillType(Path.FillType.EVEN_ODD);
            double[] r=cut.ring;
            for(int j=0;j<r.length;j+=2){
                float x=(float)((r[j]-cx)*z+hw),y=(float)((cy-r[j+1])*z+hh);
                if(j==0)mask.moveTo(x,y);else mask.lineTo(x,y);
            }
            mask.close();c.clipPath(mask);
        }
    }
    private void discard(){
        visible.clear();
        for(int i=0;i<batches.size();i++)batches.valueAt(i).size=0;
    }
}

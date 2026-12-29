// SPDX-License-Identifier: GPL-3.0-or-later
package kr.field.viewer;

import android.content.*;
import android.graphics.*;
import android.view.*;
import java.util.*;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import org.json.*;
import static java.lang.Math.*;

/** Per-document annotations live in drawing coordinates, separate from the CAD model. */
final class Notes {
    static final int VIEW=0,DIST=1,AREA=2,PEN=3,RUBBER=4;
    static final int[] COLORS={0xffff504c,0xffffbf27,0xff1bd0b3,0xff4c9dff};
    static final double[] SCALES={0,.001,.01,1,.0254,.3048};
    static final String[] UNITS={"도면 단위 그대로","밀리미터 (mm)","센티미터 (cm)","미터 (m)","인치 (in)","피트 (ft)"};
    static final class Mark extends Cad.Box {
        long id;
        int type,color;
        double width;
        int n;
        double[] xy=new double[32];
        Mark(int type,int color){this.type=type;this.color=color;}
        void point(double x,double y){
            if(n==xy.length)xy=Arrays.copyOf(xy,n*2);
            xy[n++]=x;xy[n++]=y;add(x,y);
        }
        void pop(){
            if(n>=2)n-=2;
            l=b=Double.POSITIVE_INFINITY;r=t=-l;
            for(int i=0;i<n;i+=2)add(xy[i],xy[i+1]);
        }
        double length(){
            double v=0;
            for(int i=2;i<n;i+=2)v+=hypot(xy[i]-xy[i-2],xy[i+1]-xy[i-1]);
            if(type==AREA&&n>=6)v+=hypot(xy[0]-xy[n-2],xy[1]-xy[n-1]);
            return v;
        }
        double area(){
            // Translate to the first point to preserve precision at survey coordinates.
            double twice=0;
            for(int i=2;i+3<n;i+=2)twice+=(xy[i]-xy[0])*(xy[i+3]-xy[1])-(xy[i+1]-xy[1])*(xy[i+2]-xy[0]);
            return abs(twice)*.5;
        }
        double orient(int i,int j,int k){
            return (xy[j]-xy[i])*(xy[k+1]-xy[i+1])-(xy[j+1]-xy[i+1])*(xy[k]-xy[i]);
        }
        boolean crossed(){
            for(int i=0;i<n;i+=2){
                int j=(i+2)%n;
                for(int k=i+4;k<n;k+=2){
                    int m=(k+2)%n;if(m==i)continue;
                    if(max(xy[i],xy[j])<min(xy[k],xy[m])||max(xy[k],xy[m])<min(xy[i],xy[j])||
                        max(xy[i+1],xy[j+1])<min(xy[k+1],xy[m+1])||max(xy[k+1],xy[m+1])<min(xy[i+1],xy[j+1]))continue;
                    if(signum(orient(i,j,k))*signum(orient(i,j,m))<=0&&signum(orient(k,m,i))*signum(orient(k,m,j))<=0)return true;
                }
            }
            return false;
        }
        String encode(){
            JSONArray a=new JSONArray();
            try{
                a.put(type).put(color).put(width);for(int i=0;i<n;i++)a.put(xy[i]);
            }catch(JSONException e){throw new IllegalArgumentException(e);}
            return a.toString();
        }
        static Mark decode(long id,String data)throws JSONException{
            JSONArray a=new JSONArray(data);Mark m=new Mark(a.getInt(0),a.getInt(1));
            m.id=id;m.width=a.getDouble(2);
            for(int i=3;i+1<a.length();i+=2)m.point(a.getDouble(i),a.getDouble(i+1));
            return m;
        }
    }
    static double metres(int unit){
        switch(unit){
            case 1:return .0254;case 2:return .3048;case 3:return 1609.344;
            case 4:return .001;case 5:return .01;case 6:return 1;case 7:return 1000;
            case 8:return 2.54e-8;case 9:return .0000254;case 10:return .9144;
            case 11:return 1e-10;case 12:return 1e-9;case 13:return 1e-6;
            case 14:return .1;case 15:return 10;case 16:return 100;
            case 21:return 1200d/3937;
            default:return 0;
        }
    }
    static String number(double v){
        if(v!=0&&abs(v)<.001)return String.format(Locale.ROOT,"%.3g",v);
        return new DecimalFormat("#,##0.###",DecimalFormatSymbols.getInstance(Locale.US)).format(v);
    }
    static String distance(double length,double factor){
        if(factor==0)return number(length)+" 단위";
        double m=length*factor;
        return m<1?number(m*1000)+" mm":number(m)+" m";
    }
    static String result(Mark m,double factor){
        if(m.type==PEN)return "손글씨";
        if(m.type==DIST)return distance(m.length(),factor);
        if(factor==0)return number(m.area())+" 단위²";
        double sqm=m.area()*factor*factor;
        return sqm<.01?number(sqm*1e6)+" mm²":number(sqm)+" m²";
    }
    static String unitLabel(double f){
        if(f==0)return "단위 미지정";
        for(int i=1;i<SCALES.length;i++)if(f==SCALES[i])return new String[]{"","mm","cm","m","in","ft"}[i];
        return "1단위 = "+distance(1,f);
    }
    final SharedPreferences pref;
    final ArrayList<Mark> saved=new ArrayList<>();
    final ArrayDeque<Mark> removed=new ArrayDeque<>();
    final ArrayList<Cad.Item> candidates=new ArrayList<>();
    final double original;
    long seq;
    Mark draft,stroke;
    double factor;
    int mode=VIEW,color=COLORS[0];
    boolean visible=true,snap=true,multi,moved,calibrated;
    float downX,downY;
    String hint="";
    Runnable changed;
    final Drawing drawing=new Drawing();

    Notes(Context ctx,String id,int units){
        pref=ctx.getSharedPreferences("notes_"+id,0);
        original=metres(units);factor=Double.longBitsToDouble(pref.getLong("units",Double.doubleToLongBits(original)));
        calibrated=pref.getBoolean("calibrated",false);snap=pref.getBoolean("snap",true);
        for(Map.Entry<String,?> e:pref.getAll().entrySet())if(e.getKey().startsWith("m:")){
            try{
                long k=Long.parseLong(e.getKey().substring(2));
                Mark m=Mark.decode(k,e.getValue().toString());
                if(m.n>0){seq=max(seq,k);saved.add(m);}
            }catch(Exception ignored){}
        }
        saved.sort((a,b)->Long.compare(a.id,b.id));
    }
    void units(double value,boolean custom){
        if(!Double.isFinite(value)||value<0)return;
        factor=value;calibrated=custom;
        pref.edit().putLong("units",Double.doubleToLongBits(factor)).putBoolean("calibrated",custom).apply();
    }
    void savePose(Board b){
        if(b.doc==null||b.getWidth()==0||b.getHeight()==0||b.empty())return;
        pref.edit().putLong("cx",Double.doubleToLongBits(b.cx)).putLong("cy",Double.doubleToLongBits(b.cy))
                .putLong("zoom",Double.doubleToLongBits(b.zoom)).apply();
    }
    void restore(Board b){
        if(!pref.contains("zoom")||b.empty())return;
        double z=Double.longBitsToDouble(pref.getLong("zoom",0));
        double x=Double.longBitsToDouble(pref.getLong("cx",0)),y=Double.longBitsToDouble(pref.getLong("cy",0));
        if(Double.isFinite(x)&&Double.isFinite(y)&&Double.isFinite(z)&&z>0){b.cx=x;b.cy=y;b.zoom=z;}
    }
    void notifyUI(Board b){b.invalidate();if(changed!=null)changed.run();}
    void mode(int v){
        mode=v;visible=true;multi=moved=false;stroke=null;hint="";
        draft=v==DIST||v==AREA?new Mark(v,v==DIST?0xff42dfbf:0xffffbf45):null;
    }
    void add(Mark m){
        if(m.n==0)return;
        m.id=++seq;saved.add(m);removed.clear();
        pref.edit().putString("m:"+m.id,m.encode()).apply();
    }
    void remove(Mark m){
        saved.remove(m);removed.push(m);
        if(removed.size()>32)removed.removeLast();
        pref.edit().remove("m:"+m.id).apply();
    }
    void redo(){
        if(removed.isEmpty())return;
        Mark m=removed.pop();saved.add(m);saved.sort((a,b)->Long.compare(a.id,b.id));
        pref.edit().putString("m:"+m.id,m.encode()).apply();
    }
    void clear(){
        SharedPreferences.Editor e=pref.edit();for(Mark m:saved)e.remove("m:"+m.id);
        e.apply();saved.clear();removed.clear();
    }
    void undo(){
        if(draft!=null){draft.pop();hint="";return;}
        for(int i=saved.size()-1;i>=0;i--)if(saved.get(i).type==PEN){remove(saved.get(i));return;}
    }
    String commit(){
        if(draft==null)return "";
        if(draft.n<(mode==DIST?4:6))return mode==DIST?"두 점 이상 찍어 주세요.":"세 꼭짓점 이상 찍어 주세요.";
        if(mode==AREA&&draft.crossed())return "선이 교차해요. 둘레를 따라 순서대로 찍어 주세요.";
        if(mode==AREA&&draft.area()==0||draft.length()==0)return "서로 다른 위치를 지정해 주세요.";
        add(draft);mode(mode);return "";
    }

    double minDist,nearX,nearY,queryX,queryY;
    Cad.Box clip;
    void offer(double x,double y,String kind){
        if(clip!=null&&!clip.overlaps(x,y,x,y))return;
        double dx=x-queryX,dy=y-queryY,d2=dx*dx+dy*dy;
        if(d2<minDist){minDist=d2;nearX=x;nearY=y;hint=kind;}
    }
    void point(Board b,double wx,double wy){
        hint="";nearX=queryX=wx;nearY=queryY=wy;
        double radius=12*b.getResources().getDisplayMetrics().density/b.zoom;
        if(snap&&b.doc!=null){
            minDist=radius*radius;candidates.clear();
            b.doc.index.query(candidates,wx-radius,wy-radius,wx+radius,wy+radius,0);
            for(Cad.Item e:candidates){
                clip=e.crop;if(e.circle){offer(e.x,e.y,"중심");continue;}
                if(e.path==null||e.fill)continue;
                for(int j=0;j<e.path.length;j+=2){
                    double x=e.path[j],y=e.path[j+1];
                    if(Double.isNaN(x))continue;
                    offer(x,y,"꼭짓점");
                    if(j>=2&&e.path.length==4)offer((x+e.path[j-2])*.5,(y+e.path[j-1])*.5,"중점");
                }
            }
            candidates.clear();
        }
        int n=draft.n;
        if(n>=2&&hypot(draft.xy[n-2]-nearX,draft.xy[n-1]-nearY)*b.zoom<1){hint="같은 점";return;}
        if(mode==AREA&&n>=6&&hypot(draft.xy[0]-nearX,draft.xy[1]-nearY)*b.zoom<radius*b.zoom*.35){
            hint="자동 닫힘";return;
        }
        draft.point(nearX,nearY);
    }
    static double segment(double px,double py,double ax,double ay,double bx,double by){
        double dx=bx-ax,dy=by-ay,l=dx*dx+dy*dy;
        double t=l==0?0:max(0,min(1,((px-ax)*dx+(py-ay)*dy)/l));
        return hypot(px-ax-t*dx,py-ay-t*dy);
    }
    void erase(double x,double y,double tolerance){
        for(int i=saved.size()-1;i>=0;i--){
            Mark m=saved.get(i);
            if(m.type!=PEN)continue;
            double r=tolerance+m.width*.5;
            if(!m.overlaps(x-r,y-r,x+r,y+r))continue;
            for(int j=0;j<m.n;j+=2){
                int k=max(0,j-2);
                if(segment(x,y,m.xy[j],m.xy[j+1],m.xy[k],m.xy[k+1])<=r){remove(m);return;}
            }
        }
    }
    void ink(Board b,float x,float y){
        double u=b.worldX(x),v=b.worldY(y);int n=stroke.n;
        if(n<2||hypot(u-stroke.xy[n-2],v-stroke.xy[n-1])*b.zoom>=1.1)stroke.point(u,v);
    }
    boolean touch(Board b,MotionEvent e){
        int a=e.getActionMasked();
        float x=e.getX(),y=e.getY(),dp=b.getResources().getDisplayMetrics().density;
        if(a==MotionEvent.ACTION_DOWN){
            multi=false;moved=false;downX=x;downY=y;
            if(mode==PEN){
                stroke=new Mark(PEN,color);stroke.width=dp*2.8/b.zoom;ink(b,x,y);b.invalidate();return true;
            }
            if(mode==RUBBER){erase(b.worldX(x),b.worldY(y),dp*12/b.zoom);notifyUI(b);return true;}
        }
        if(a==MotionEvent.ACTION_POINTER_DOWN||e.getPointerCount()>1){multi=true;stroke=null;b.invalidate();}
        if(multi)return false;
        if(a==MotionEvent.ACTION_CANCEL){stroke=null;b.invalidate();return false;}
        if(mode==PEN||mode==RUBBER){
            if(a==MotionEvent.ACTION_MOVE){
                if(stroke!=null){
                    for(int i=0;i<e.getHistorySize();i++)ink(b,e.getHistoricalX(i),e.getHistoricalY(i));
                    ink(b,x,y);
                }else if(mode==RUBBER)erase(b.worldX(x),b.worldY(y),dp*12/b.zoom);
                b.invalidate();
            }
            if(a==MotionEvent.ACTION_UP&&stroke!=null){ink(b,x,y);add(stroke);stroke=null;notifyUI(b);}
            return true;
        }
        if(hypot(x-downX,y-downY)>dp*6)moved=true;
        if(a==MotionEvent.ACTION_MOVE&&!moved)return true;
        if(a==MotionEvent.ACTION_UP&&!moved&&draft!=null){point(b,b.worldX(x),b.worldY(y));notifyUI(b);}
        return false;
    }

    void draw(Board b,Canvas c){
        if(!visible)return;
        float d=b.getResources().getDisplayMetrics().density;
        drawing.render(c,saved,draft,stroke,b.getWidth(),b.getHeight(),b.cx,b.cy,b.zoom,d,b.light,factor);
    }
    static final class Drawing {
        final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        final Paint text=new Paint(Paint.ANTI_ALIAS_FLAG);
        final Path path=new Path();
        final RectF box=new RectF();
        double cx,cy,z;
        int w,h;
        float d;
        boolean light;
        double units;
        float sx(double x){return(float)((x-cx)*z+w*.5);}
        float sy(double y){return(float)((cy-y)*z+h*.5);}
        void render(Canvas c,List<Mark> list,Mark draft,Mark stroke,int w,int h,double x,double y,double zoom,float density,boolean light,double factor){
            this.w=w;this.h=h;cx=x;cy=y;z=zoom;d=density;this.light=light;units=factor;
            p.setStrokeCap(Paint.Cap.ROUND);p.setStrokeJoin(Paint.Join.ROUND);
            text.setTextSize(13*d);if(text.getTypeface()==null)text.setTypeface(Typeface.DEFAULT_BOLD);text.setTextAlign(Paint.Align.CENTER);
            for(int i=0;i<list.size();i++)plot(c,list.get(i),false);
            if(draft!=null)plot(c,draft,true);
            if(stroke!=null)plot(c,stroke,true);
        }
        void plot(Canvas c,Mark m,boolean live){
            if(m.n==0||!m.overlaps(cx-(w*.5+120*d)/z,cy-(h*.5+50*d)/z,cx+(w*.5+120*d)/z,cy+(h*.5+50*d)/z))return;
            path.rewind();path.moveTo(sx(m.xy[0]),sy(m.xy[1]));
            for(int j=2;j<m.n;j+=2)path.lineTo(sx(m.xy[j]),sy(m.xy[j+1]));
            p.setColor(m.color);
            if(m.type==PEN){
                p.setStyle(Paint.Style.STROKE);p.setStrokeWidth((float)max(.85*d,min(64*d,m.width*z)));
                if(m.n==2)c.drawPoint(sx(m.xy[0]),sy(m.xy[1]),p);else c.drawPath(path,p);
                return;
            }
            int ink=light?(m.type==AREA?0xffbc5700:0xff007765):m.color;
            if(m.type==AREA&&m.n>=6){
                path.close();p.setStyle(Paint.Style.FILL);p.setColor((ink&0xffffff)|0x30000000);c.drawPath(path,p);
            }
            p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(2*d);p.setColor(ink);c.drawPath(path,p);
            p.setStyle(Paint.Style.FILL);
            for(int j=0;j<m.n;j+=2){
                float x=sx(m.xy[j]),y=sy(m.xy[j+1]);
                p.setColor(ink);c.drawCircle(x,y,(live?5:3)*d,p);
                p.setColor(light?Color.WHITE:0xff0d2035);c.drawCircle(x,y,(live?2.6f:1.5f)*d,p);
            }
            if(m.n<(m.type==DIST?4:6))return;
            String label=result(m,units);
            float a=sx((m.l+m.r)*.5),b=sy((m.b+m.t)*.5)-(m.type==DIST?19*d:0);
            float half=text.measureText(label)*.5f+9*d;
            if(!live&&max(m.w(),m.h())*z<38*d)return;
            box.set(a-half,b-12*d,a+half,b+12*d);p.setColor(ink);c.drawRoundRect(box,6*d,6*d,p);
            text.setColor(light?Color.WHITE:0xff091522);c.drawText(label,a,b+4.5f*d,text);
        }
    }
}

// SPDX-License-Identifier: GPL-3.0-or-later
package kr.field.viewer;
import java.util.*;
import java.io.IOException;
import static java.lang.Math.*;
import static kr.field.viewer.Cad.*;

/** Separate runs explicitly. Neither a renderer nor a PDF writer should
 * invent a segment across disconnected boundary edges. */
final class Boundary {
    static final double T=2*PI;
    static double angle(double a,double q){return q==1?a:atan2(sin(a),q*cos(a));}
    static double[] edge(Cad.Record r,int i,int end)throws IOException{
        int kind=(int)r.num(i,-1);
        double x=Double.NaN,y=x,a=x,b=x,radius=x,f=x,t=x;int sign=1;
        for(int j=i+1;j<end;j++){
            double v=r.num(j,Double.NaN);
            switch(r.tags[j]){
                case 10:x=v;break;case 20:y=v;break;case 11:a=v;break;case 21:b=v;break;
                case 40:radius=v;break;case 50:f=toRadians(v);break;case 51:t=toRadians(v);break;
                case 73:sign=v==0?-1:1;break;
            }
        }
        if(kind==1)return Double.isFinite(x+y+a+b)?new double[]{x,y,a,b}:null;
        if(kind!=2&&kind!=3)return null;
        double q=kind==2?1:radius;
        if(kind==2){a=radius;b=0;}
        if(!Double.isFinite(x+y+a+b+radius+f+t)||radius<=0||(a==0&&b==0))return null;
        // HATCH stores the angles measured along the orientation of the arc.
        double start=angle(f,q),sweep=(angle(t,q)-start)%T;
        if(abs(t-f)>=T-1e-10&&abs(sin(sweep))<1e-9)sweep=T;
        else if(sweep<0)sweep+=T;
        if(!(sweep>0))return null;
        Points p=new Points();p.arc(x,y,a,b,-b*q,a*q,sign*start,sign*sweep);
        return p.done();
    }
    static boolean near(double a,double b){return abs(a-b)<=1e-6+32*ulp(max(abs(a),abs(b)));}
    static boolean same(double x,double y,double[] e,int j){return near(x,e[j])&&near(y,e[j+1]);}
    static void add(Points p,double[] e,int start)throws IOException{
        for(int j=start;j<e.length;j+=2)p.add(e[j],e[j+1]);
    }
    static long cell(long x,long y){return x*1000003L+y;}
    static double[] loop(List<double[]> edges)throws IOException{
        if(edges.isEmpty())return null;
        double[] first=edges.get(0); Points p=new Points();add(p,first,0);
        int n=edges.size();boolean[] used=null;
        HashMap<Long,List<Integer>> buckets=null;double step=1e-6;
        for(int i=1;i<n;i++){
            double x=p.pts[p.n-2],y=p.pts[p.n-1];
            if(buckets==null&&same(x,y,edges.get(i),0)){add(p,edges.get(i),2);continue;}
            if(buckets==null){
                if(n-i>40000)return null;
                buckets=new HashMap<>();used=new boolean[n];
                for(int j=i;j<n;j++){
                    double[] e=edges.get(j);
                    for(int h:new int[]{0,1,e.length-2,e.length-1})step=max(step,1e-6+64*ulp(e[h]));
                }
                for(int j=i;j<n;j++){
                    double[] e=edges.get(j);
                    for(int h:new int[]{0,e.length-2}){
                        long k=cell((long)floor(e[h]/step),(long)floor(e[h+1]/step));
                        List<Integer> l=buckets.computeIfAbsent(k,u->new ArrayList<>());
                        if(l.size()>=32)return null;
                        l.add(h==0?j:-j);
                    }
                }
            }
            int hit=0;
            for(int dx=-1;dx<=1;dx++)for(int dy=-1;dy<=1;dy++){
                List<Integer> group=buckets.get(cell((long)floor(x/step)+dx,(long)floor(y/step)+dy));
                if(group==null)continue;
                for(int j:group){
                    if(used[abs(j)])continue;
                    double[] e=edges.get(abs(j));
                    if(!same(x,y,e,j>0?0:e.length-2))continue;
                    if(hit!=0)return null; // ambiguous branch
                    hit=j;
                }
            }
            if(hit==0)return null;
            used[abs(hit)]=true;double[] e=edges.get(abs(hit));
            if(hit>0)add(p,e,2);else for(int j=e.length-4;j>=0;j-=2)p.add(e[j],e[j+1]);
        }
        if(!same(p.pts[p.n-2],p.pts[p.n-1],first,0))return null;
        p.pts[p.n-2]=first[0];p.pts[p.n-1]=first[1];return p.done();
    }
    static void emit(Points p,double[] e)throws IOException{
        if(e.length<4)return;if(p.n>0)p.add(Double.NaN,Double.NaN);add(p,e,0);
    }
    static void hatch(Cad doc,Cad.Record r,Item o)throws IOException{
        boolean solid=r.integer(70,0)==1||r.str(2,"").equalsIgnoreCase("SOLID");
        boolean uncertain=false,partial=!solid,marked=false;
        int style=r.integer(75,0),used=0;
        for(int i=0;i<r.n;i++)if(r.tags[i]==92&&((int)r.num(i,0)&1)!=0)marked=true;
        Points out=new Points();List<double[]> loose=new ArrayList<>();
        for(int i=0;i<r.n;i++)if(r.tags[i]==92){
            int flags=(int)r.num(i,0),end=i+1;
            while(end<r.n&&r.tags[end]!=92&&r.tags[end]!=97&&r.tags[end]!=75)end++;
            int start=i+1;i=end-1;
            if(solid&&marked&&(style==1&&(flags&17)==0||style==2&&(flags&1)==0))continue;
            ArrayList<double[]> edges=new ArrayList<>();boolean bad=false,closed=false;
            int count=-1,n=0;
            for(int j=start;j<end;j++){
                int code=r.tags[j];
                if(code==93)count=(int)r.num(j,-1);
                if((flags&2)!=0){
                    if(code==73)closed=r.num(j,0)!=0;
                    if(code==10)n++;
                    if((code==10||code==20||code==42)&&!Double.isFinite(r.num(j,Double.NaN)))bad=true;
                }else if(code==72){
                    int k=j+1;while(k<end&&r.tags[k]!=72)k++;
                    double[] e=edge(r,j,k);j=k-1;
                    if(e==null){bad=true;continue;}
                    if((used+=e.length)>2000000)throw heavy();
                    edges.add(e);n++;
                }
            }
            if((flags&2)!=0&&n>=2){
                Points p=new Points();vertices(r,start,end,10,closed,p);
                if((used+=p.n)>2000000)throw heavy();edges.add(p.done());
            }
            if(count>=0&&n!=count)bad=true;
            double[] ring=bad?null:loop(edges);
            if(ring!=null){if(ring.length>=8)emit(out,ring);continue;}
            partial=true;
            if(solid){
                doc.omissions.add("일부 해치 채움 · 열리거나 해석할 수 없는 경계");
                if((flags&1)==0)uncertain=true;
            }
            if(!solid||(flags&1)==0)loose.addAll(edges);
        }
        if(partial)doc.approximated++;
        o.fill=solid&&!uncertain;
        if(!o.fill)for(double[] e:loose)emit(out,e);
        o.path=out.done();
    }
    static final class Vertex {
        double x,y,mx,my;
        ArrayList<List<Double>> offsets=new ArrayList<>();
    }
    static void multi(Cad doc,Cad.Record r,Item o)throws IOException{
        List<Vertex> vs=new ArrayList<>();Vertex v=null;List<Double> part=null;
        // 70 is justification. Bit 2 in 71 closes the polyline.
        boolean closed=(r.integer(71,0)&2)!=0;
        for(int i=0;i<r.n;i++){
            double d=r.num(i,0);
            switch(r.tags[i]){
                case 11:v=new Vertex();v.x=d;vs.add(v);part=null;break;
                case 21:if(v!=null)v.y=d;break;
                case 13:if(v!=null)v.mx=d;break;
                case 23:if(v!=null)v.my=d;break;
                case 74:if(v!=null){part=new ArrayList<>();v.offsets.add(part);}break;
                case 41:if(part!=null)part.add(d);break;
                case 75:part=null;break;
            }
        }
        Points p=new Points();int n=vs.size();
        if(n<2){o.path=p.done();return;}
        int strands=r.integer(73,vs.get(0).offsets.size());
        boolean ok=strands>0&&strands<=256;
        for(Vertex a:vs){
            if(a.offsets.size()!=strands||(a.mx==0&&a.my==0))ok=false;
            for(List<Double> list:a.offsets)if(list.isEmpty())ok=false;
        }
        if(!ok){
            doc.approximated++;for(Vertex a:vs)p.add(a.x,a.y);
            if(closed&&n>2)p.add(vs.get(0).x,vs.get(0).y);
        }else for(int k=0;k<strands;k++){
            boolean first=true;
            for(int i=0;i<(closed?n:n-1);i++){
                Vertex a=vs.get(i),b=vs.get((i+1)%n);List<Double> ds=a.offsets.get(k);
                double f=ds.get(0),g=b.offsets.get(k).get(0),x=a.x+f*a.mx,y=a.y+f*a.my,
                       u=b.x+g*b.mx,w=b.y+g*b.my,len=hypot(u-x,w-y);
                if(!(len>0))continue;
                for(int j=1;j<max(2,ds.size());j+=2){
                    double from=j>=ds.size()?0:ds.get(j)/len,to=j+1>=ds.size()?1:ds.get(j+1)/len;
                    if(from==to)continue;
                    double X=from==0?x:x+(u-x)*from,Y=from==0?y:y+(w-y)*from;
                    if(first||p.pts[p.n-2]!=X||p.pts[p.n-1]!=Y){
                        if(p.n>0)p.add(Double.NaN,Double.NaN);p.add(X,Y);
                    }
                    first=false;p.add(to==1?u:x+(u-x)*to,to==1?w:y+(w-y)*to);
                }
            }
        }
        o.path=p.done();
    }
}

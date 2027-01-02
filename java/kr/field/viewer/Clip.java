// SPDX-License-Identifier: GPL-3.0-or-later
package kr.field.viewer;
import java.util.*;
import static java.lang.Math.*;
import static kr.field.viewer.Cad.*;

/** Clip geometry belongs to one INSERT, never to the shared block. */
final class Clip extends Box {
    final Clip parent;
    final double[] ring;
    final boolean rect;
    Clip(double[] p,Clip ancestor){
        parent=ancestor;ring=p;
        for(int i=0;i<p.length;i+=2)add(p[i],p[i+1]);
        boolean square=p.length==8;
        double eps=1e-10*max(1,max(w(),h()));
        for(int i=0;square&&i<8;i+=2){
            int j=(i+2)%8;
            double u=abs(p[i]-p[j]),v=abs(p[i+1]-p[j+1]);
            square=(u<=eps&&abs(v-h())<=eps)||(v<=eps&&abs(u-w())<=eps);
        }
        rect=square;
        if(parent!=null){l=max(l,parent.l);r=min(r,parent.r);b=max(b,parent.b);t=min(t,parent.t);}
    }
    static double[] corners(Box a){return new double[]{a.l,a.b,a.r,a.b,a.r,a.t,a.l,a.t};}
    static Clip place(double[] p,Tx tr,Clip parent){
        double[] a=new double[p.length];
        for(int j=0;j<p.length;j+=2){a[j]=tr.u(p[j],p[j+1]);a[j+1]=tr.v(p[j],p[j+1]);}
        return new Clip(a,parent);
    }
    static Clip project(Box old,Tx tr,Clip page){
        if(old instanceof Clip){
            Clip v=(Clip)old;
            if(v.parent!=null)page=project(v.parent,tr,page);
            return place(v.ring,tr,page);
        }
        return old==null?page:place(corners(old),tr,page);
    }
    boolean valid(){return l<r&&b<t&&l>-1e17&&b>-1e17&&r<1e17&&t<1e17;}
    boolean inside(double x,double y){
        if(rect)return true;
        boolean in=false;
        for(int i=0,j=ring.length-2;i<ring.length;j=i,i+=2){
            double a=ring[j],b=ring[j+1],c=ring[i],d=ring[i+1];
            if(x>=min(a,c)&&x<=max(a,c)&&y>=min(b,d)&&y<=max(b,d)&&
               abs((x-a)*(d-b)-(y-b)*(c-a))<=1e-9*(abs(d-b)+abs(c-a)))return true;
            if((b>y)!=(d>y)&&x<a+(y-b)*(c-a)/(d-b))in=!in;
        }
        return in;
    }
    static boolean accepts(Box clip,double x,double y){
        if(clip==null)return true;
        if(!clip.overlaps(x,y,x,y))return false;
        if(clip instanceof Clip)for(Clip v=(Clip)clip;v!=null;v=v.parent)if(!v.inside(x,y))return false;
        return true;
    }
    // 1 all inside, -1 excluded, 0 intersects. Retain exact polygons on intersections.
    int relation(Box o){
        if(!overlaps(o.l,o.b,o.r,o.t))return -1;
        boolean partial=o.l<l||o.r>r||o.b<b||o.t>t;
        for(Clip s=this;s!=null;s=s.parent)if(!s.rect){
            boolean touch=false;double[] p=s.ring;
            for(int i=0,j=p.length-2;i<p.length;j=i,i+=2){
                double a=p[j],b=p[j+1],c=p[i],d=p[i+1];
                if(max(a,c)<o.l||min(a,c)>o.r||max(b,d)<o.b||min(b,d)>o.t)continue;
                double u=d-b,v=a-c;
                if((u*(o.l-a)+v*(o.b-b))*(u*(o.r-a)+v*(o.t-b))<=0||
                   (u*(o.r-a)+v*(o.b-b))*(u*(o.l-a)+v*(o.t-b))<=0){touch=true;break;}
            }
            if(touch)partial=true;
            else if(!s.inside((o.l+o.r)*.5,(o.b+o.t)*.5))return -1;
        }
        return partial?0:1;
    }
    boolean apply(Item i){
        int relation=relation(i);
        if(relation<0)return false;
        if(relation==0){
            i.crop=this;i.l=max(l,i.l);i.r=min(r,i.r);i.b=max(b,i.b);i.t=min(t,i.t);
        }
        return true;
    }
    static final class Reader {
        final Map<String,String> filter=new HashMap<>(),spatial=new HashMap<>(),owner=new HashMap<>();
        final Map<String,double[]> windows=new HashMap<>();
        final List<Ref> links=new ArrayList<>();
        static String id(String s){int i=0;while(i+1<s.length()&&s.charAt(i)=='0')i++;return key(s.substring(i));}
        void link(Ref ref,Cad.Record r){
            ref.handle=id(r.str(5,""));
            for(int j=0;j<r.n;j++)if(r.tags[j]==102&&r.data[j].trim().equalsIgnoreCase("{ACAD_XDICTIONARY")){
                for(++j;j<r.n&&r.tags[j]!=102;j++)if(r.tags[j]==360){ref.ext=id(r.data[j].trim());break;}
                break;
            }
            if(!ref.handle.isEmpty()||ref.ext!=null)links.add(ref);
        }
        void object(Cad.Record r){
            String h=id(r.str(5,""));if(h.isEmpty())return;
            if(r.type.equals("SPATIAL_FILTER")){if(r.integer(71,1)!=0)windows.put(h,decode(r));return;}
            String parent="";
            for(int i=0;i<r.n;i++)if(r.tags[i]==330)parent=id(r.data[i].trim());
            for(int i=0;i+1<r.n;i++)if(r.tags[i]==3&&(r.tags[i+1]==350||r.tags[i+1]==360)){
                String name=key(r.data[i].trim()),dest=id(r.data[i+1].trim());
                if("ACAD_FILTER".equals(name)){filter.put(h,dest);if(!parent.isEmpty())owner.put(parent,h);}
                if("SPATIAL".equals(name))spatial.put(h,dest);
            }
        }
        double[] decode(Cad.Record r){
            if(abs(r.d(210))>1e-9||abs(r.d(220))>1e-9||abs(r.d(230,1)-1)>1e-9||r.d(72)!=0||r.d(73)!=0)return null;
            int size=r.integer(70,-1);if(size<2||size>10000)return null;
            double[] p=new double[size*2],matrix=new double[24];int n=0,m=0;
            for(int i=0;i<r.n;i++){
                if(r.tags[i]==40)matrix[m++%24]=r.num(i,Double.NaN);
                if(r.tags[i]==10||r.tags[i]==20){
                    if(n>=p.length||r.tags[i]!=(n%2==0?10:20))return null;
                    p[n++]=r.num(i,Double.NaN);
                }
            }
            if(n!=p.length||m>0&&m<24)return null;
            if(m>=24){
                double a=matrix[m%24],c=matrix[(m+1)%24],x=matrix[(m+3)%24],
                       b=matrix[(m+4)%24],d=matrix[(m+5)%24],y=matrix[(m+7)%24];
                if(!(abs(a*d-b*c)>1e-24))return null;
                for(int j=0;j<n;j+=2){double u=p[j],v=p[j+1];p[j]=a*u+c*v+x;p[j+1]=b*u+d*v+y;}
            }
            for(double d:p)if(!Double.isFinite(d))return null;
            if(n==4){if(p[0]==p[2]||p[1]==p[3])return null;return new double[]{p[0],p[1],p[2],p[1],p[2],p[3],p[0],p[3]};}
            if(p[0]==p[n-2]&&p[1]==p[n-1])p=Arrays.copyOf(p,n-2);
            return p.length<6?null:p;
        }
        void finish(Cad d){
            for(Ref f:links){
                String key=spatial.get(filter.get(f.ext==null?owner.get(f.handle):f.ext));
                if(key!=null&&windows.containsKey(key)){
                    f.window=windows.get(key);
                    if(f.window==null)d.omissions.add("지원하지 않는 외부참조 자르기");
                }
                f.ext=f.handle=null;
            }
        }
    }
}

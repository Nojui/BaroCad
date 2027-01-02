// SPDX-License-Identifier: GPL-3.0-or-later
package kr.field.viewer;
import java.util.*;
import static java.lang.Math.*;

/** Query the same visible leaves and clipping windows used by the renderer. */
final class Pick {
    final Cad.Item item;
    final double distance;
    Pick(Cad.Item i,double d){item=i;distance=d;}
    static List<Pick> at(Cad doc,double x,double y,double radius,double zoom){
        ArrayList<Cad.Item> near=new ArrayList<>();
        doc.index.query(near,x-radius,y-radius,x+radius,y+radius,.22/zoom);
        HashMap<Cad.Layer,Pick> one=new HashMap<>();
        for(Cad.Item e:near){
            double d=distance(e,x,y,zoom,radius);
            Pick previous=one.get(e.layer);
            if(d<=radius&&(previous==null||d<previous.distance))one.put(e.layer,new Pick(e,d));
        }
        List<Pick> hits=new ArrayList<>(one.values());
        hits.sort(Comparator.comparingDouble((Pick p)->p.distance).thenComparing(p->p.item.layer.name));
        return hits;
    }
    static double distance(Cad.Item e,double x,double y,double z,double radius){
        double best=Double.POSITIVE_INFINITY;
        if(e.text!=null){
            if(e.size*z<2.25||e.size*z>120000)return best;
            double c=cos(e.angle),s=sin(e.angle),dx=x-e.x,dy=y-e.y;
            double span=e.fit>0?e.fit:Cad.estimate(e.text)*e.ratio*e.size;
            double left=-span*e.align/2,bot=e.vertical==3?-e.size:e.vertical==2?-.5*e.size:0;
            double u=min(left+span,max(left,c*dx+s*dy)),v=min(bot+e.size,max(bot-.2*e.size,c*dy-s*dx));
            double X=e.x+c*u-s*v,Y=e.y+s*u+c*v;
            if(Clip.accepts(e.crop,X,Y))best=hypot(X-x,Y-y);
        }else if(e.circle){
            double d=hypot(x-e.x,y-e.y);
            double X=d==0?e.x+e.size:e.x+e.size*(x-e.x)/d,Y=d==0?e.y:e.y+e.size*(y-e.y)/d;
            if(Clip.accepts(e.crop,X,Y))best=abs(d-e.size);
        }else if(e.path!=null){
            boolean inside=false;double a=Double.NaN,b=0;
            for(int j=0;j<e.path.length;j+=2){
                double u=e.world(j),v=e.world(j+1);
                if(!Double.isNaN(a)&&!Double.isNaN(u)){
                    if(e.fill&&(b>y)!=(v>y)&&x<a+(y-b)*(u-a)/(v-b))inside=!inside;
                    if(x+radius>=min(a,u)&&x-radius<=max(a,u)&&y+radius>=min(b,v)&&y-radius<=max(b,v)){
                        double dx=u-a,dy=v-b,n=dx*dx+dy*dy;
                        double t=n==0?0:max(0,min(1,((x-a)*dx+(y-b)*dy)/n));
                        double X=a+t*dx,Y=b+t*dy;
                        if(Clip.accepts(e.crop,X,Y))best=min(best,hypot(x-X,y-Y));
                    }
                }
                a=u;b=v;
            }
            if(inside&&Clip.accepts(e.crop,x,y))best=min(best,radius*.75);
        }
        return best;
    }
}

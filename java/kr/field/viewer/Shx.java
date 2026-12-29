// SPDX-License-Identifier: GPL-3.0-or-later
package kr.field.viewer;
import java.io.*;
import java.util.*;
import java.nio.file.Files;
import android.graphics.*;
import static java.lang.Math.*;

/** Bounded SHX stroke interpreter for horizontal shapes and unifont, with
 * per-codepoint fallback on missing or unsupported glyphs. No code execution. */
final class Shx {
    static final double[] DX={1,1,1,.5,0,-.5,-1,-1,-1,-1,-1,-.5,0,.5,1,1};
    static final double[] DY={0,.5,1,1,1,1,1,.5,0,-.5,-1,-1,-1,-1,-1,-.5};
    final byte[] data;
    final Map<Integer,int[]> table=new HashMap<>();
    final android.util.LruCache<Integer,Stroke> recent=new android.util.LruCache<>(256);
    final boolean unicode;int up;
    int u(int i)throws IOException{if(i<0||i>=data.length)throw new EOFException();return data[i]&255;}
    int word(int i)throws IOException{return u(i)+256*u(i+1);}
    int name(int i)throws IOException{while(u(i++)!=0){}return i;}
    int record(int id,int start,int length)throws IOException{
        int end=start+length;if(end>data.length||length<1||start<0)throw new EOFException();
        int code=name(start);if(code>=end)throw new EOFException();
        if(id==0)up=u(code);else table.put(id,new int[]{code,end});return end;
    }
    Shx(File file)throws IOException{
        if(file.length()<32||file.length()>16*1024*1024)throw new IOException();
        data=Files.readAllBytes(file.toPath());int pos=0;
        while(pos<64&&u(pos)!=26)pos++;
        String header=new String(data,0,pos,"US-ASCII").toLowerCase(Locale.ROOT);
        if(pos>=64||!header.startsWith("autocad-86 "))throw new IOException();
        unicode=header.contains("unifont");
        int start=pos+7;
        if(unicode){
            int i=name(start);up=u(i);i+=6;
            while(i+4<=data.length)i=record(word(i),i+4,word(i+2));
        }else if(header.contains("shapes")){
            int count=word(pos+5);int i=start+count*4;
            for(int j=0;j<count;j++,start+=4)i=record(word(start),i,word(start+2));
        }else throw new IOException();
        if(up<=0||table.isEmpty())throw new IOException();
    }
    static final class Stroke {
        final Path path=new Path();float advance;boolean valid;
    }
    final class Pen {
        double x,y,scale=1;boolean down=true;
        final double[] stack=new double[48];int sp,budget=3200;
        final Stroke shape=new Stroke();
        void to(double u,double v)throws IOException{
            if(--budget<0||!Double.isFinite(u+v)||max(abs(u),abs(v))>up*80)throw new IOException();
            x=u;y=v;float a=(float)(54*x/up),b=(float)(-54*y/up);
            if(down)shape.path.lineTo(a,b);else shape.path.moveTo(a,b);
        }
        void arc(double cx,double cy,double radius,double start,double sweep)throws IOException{
            int n=max(2,(int)ceil(abs(sweep)*6));
            for(int k=1;k<=n;k++){double a=start+sweep*k/n;to(cx+radius*cos(a),cy+radius*sin(a));}
        }
        void bow(int dx,int dy,int value)throws IOException{
            double f=value/127.0,a=dx*scale,b=dy*scale;
            if(f==0){to(x+a,y+b);return;}
            double u=x+a/2-b*(1-f*f)/(4*f),v=y+b/2+a*(1-f*f)/(4*f);
            arc(u,v,hypot(x-u,y-v),atan2(y-v,x-u),4*atan(f));
        }
        void run(int id,int depth)throws IOException{
            int[] span=table.get(id);if(span==null||depth>8)throw new IOException();
            int i=span[0],end=span[1];boolean skip=false;
            while(i<end){
                if(--budget<0)throw new IOException();
                boolean apply=!skip;skip=false;int op=u(i++);
                if(op==0)return;
                if(op>=16){
                    if(apply)to(x+scale*(op>>4)*DX[op&15],y+scale*(op>>4)*DY[op&15]);
                }else if(op==1||op==2){if(apply)down=op==1;}
                else if(op==3||op==4){
                    int s=u(i++);if(s==0)throw new IOException();if(apply)scale*=op==3?1.0/s:s;
                }else if(op==5){if(apply){if(sp>=stack.length)throw new IOException();stack[sp++]=x;stack[sp++]=y;}}
                else if(op==6){if(apply){if(sp<2)throw new IOException();boolean pen=down;down=false;sp-=2;to(stack[sp],stack[sp+1]);down=pen;}}
                else if(op==7){int n=unicode?word(i):u(i);i+=unicode?2:1;if(apply)run(n,depth+1);}
                else if(op==8||op==9||op==12||op==13){
                    do{
                        if(i+1>=end||--budget<0)throw new IOException();
                        int a=data[i++],b=data[i++];if((op&1)==1&&a==0&&b==0)break;
                        int bulge=op>=12?(byte)u(i++):0;if(apply)bow(a,b,bulge);
                    }while((op&1)==1);
                }else if(op==10||op==11){
                    double from=0,to=0;int high=0;
                    if(op==11){from=u(i++)/256.0;to=u(i++)/256.0;high=u(i++);}
                    double r=scale*(high*256+u(i++));int spec=u(i++),sign=(spec&128)!=0?-1:1;
                    double start=(((spec>>4)&7)+sign*from)*PI/4;
                    int n=spec&7;if(n==0)n=8;
                    double turn=(n-from-(to==0?0:1-to))*PI/4*sign;
                    if(apply)arc(x-r*cos(start),y-r*sin(start),r,start,turn);
                }else if(op==14)skip=true;else throw new IOException();
            }
            throw new IOException();
        }
    }
    synchronized Stroke glyph(int code){
        Stroke s=recent.get(code);if(s!=null)return s;
        Pen p=new Pen();s=p.shape;
        if(table.containsKey(code))try{
            p.run(code,0);s.advance=(float)(54*p.x/up);
            s.valid=s.advance>0&&s.advance<540&&(!s.path.isEmpty()||code==32);
        }catch(IOException invalid){s.valid=false;}
        recent.put(code,s);return s;
    }
    float show(Canvas c,String text,Paint font,Paint line,float y,int align){
        float w=0;
        for(int i=0;i<text.length();){
            int cp=text.codePointAt(i),end=i+Character.charCount(cp);Stroke s=glyph(cp);
            w+=s.valid?s.advance:font.measureText(text,i,end);i=end;
        }
        if(c==null)return w;
        c.save();c.translate(-w*align*.5f,y);
        font.setTextAlign(Paint.Align.LEFT);line.setColor(font.getColor());line.setStrokeWidth(2.55f);line.setStyle(Paint.Style.STROKE);
        for(int i=0;i<text.length();){
            int cp=text.codePointAt(i),end=i+Character.charCount(cp);Stroke s=glyph(cp);
            if(s.valid)c.drawPath(s.path,line);else c.drawText(text,i,end,0,0,font);
            c.translate(s.valid?s.advance:font.measureText(text,i,end),0);i=end;
        }
        c.restore();return w;
    }
}

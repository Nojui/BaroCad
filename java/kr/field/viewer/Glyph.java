// SPDX-License-Identifier: GPL-3.0-or-later
package kr.field.viewer;
import android.content.*;
import android.graphics.*;
import android.view.*;
final class Glyph extends View {
    private final String icon;int ink;
    private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
    Glyph(Context c,String type,int color){super(c);icon=type;ink=color;}
    @Override protected void onDraw(Canvas c){
        float s=Math.min(getWidth()-getPaddingLeft()-getPaddingRight(),getHeight()-getPaddingTop()-getPaddingBottom())/24f;
        c.translate((getWidth()-24*s)*.5f,(getHeight()-24*s)*.5f);c.scale(s,s);
        p.setColor(ink);p.setStrokeWidth(1.75f);p.setStyle(Paint.Style.STROKE);
        p.setStrokeJoin(Paint.Join.ROUND);p.setStrokeCap(Paint.Cap.ROUND);
        switch(icon){
            case "measure":
                c.drawLines(new float[]{2,16,16,2,16,2,22,8,22,8,8,22,8,22,2,16,6,12,9,15,10,8,12,10,14,4,17,7},p);break;
            case "pen":
                c.drawLines(new float[]{4,15,16,3,16,3,21,8,21,8,9,20,9,20,3,21,3,21,4,15,13,6,18,11},p);break;
            case "more":
                p.setStyle(Paint.Style.FILL);for(int x:new int[]{5,12,19})c.drawCircle(x,12,1.9f,p);break;
            case "folder":
                Path f=new Path();f.moveTo(2,5);f.lineTo(9,5);f.lineTo(12,8);f.lineTo(22,8);f.lineTo(22,20);f.lineTo(2,20);f.close();c.drawPath(f,p);
                c.drawLine(9,14,15,14,p);c.drawLine(12,11,12,17,p);break;
            case "star":case "starred":
                Path star=new Path();
                for(int i=0;i<10;i++){
                    double a=i*Math.PI/5-Math.PI/2;float r=(i&1)==0?10:4.8f;
                    float px=(float)(12+r*Math.cos(a)),py=(float)(12+r*Math.sin(a));
                    if(i==0)star.moveTo(px,py);else star.lineTo(px,py);
                }
                star.close();if(icon.equals("starred"))p.setStyle(Paint.Style.FILL);c.drawPath(star,p);break;
            case "i":c.drawCircle(12,12,9,p);c.drawLine(12,11,12,16.3f,p);c.drawPoint(12,7.5f,p);break;
            case "back":c.drawLines(new float[]{20,12,4,12,4,12,11,5,4,12,11,19},p);break;
            case "next":c.drawLines(new float[]{9,6,15,12,15,12,9,18},p);break;
            case "prev":c.drawLines(new float[]{15,6,9,12,9,12,15,18},p);break;
            case "close":c.drawLines(new float[]{6,6,18,18,18,6,6,18},p);break;
            case "plus":c.drawLine(12,5,12,19,p);
            case "minus":c.drawLine(5,12,19,12,p);break;
            case "find":c.drawCircle(10.4f,10.4f,7.2f,p);c.drawLine(16,16,21,21,p);break;
            case "layer":
                c.drawLines(new float[]{2,8,12,3,12,3,22,8,22,8,12,13,12,13,2,8,2,12,12,17,12,17,22,12,2,16,12,21,12,21,22,16},p);break;
            case "fit":
                c.drawLines(new float[]{4,9,4,4,4,4,9,4,15,4,20,4,20,4,20,9,4,15,4,20,4,20,9,20,15,20,20,20,20,20,20,15},p);
                c.drawRect(8,9,16,15,p);break;
            case "theme":
                c.drawCircle(12,12,8.5f,p);p.setStyle(Paint.Style.FILL);
                c.drawArc(3.5f,3.5f,20.5f,20.5f,-90,180,true,p);break;
            case "file":
                c.drawRoundRect(5,3,19,21,1.5f,1.5f,p);
                c.drawLines(new float[]{8,8,15,8,8,12,15,12,8,16,12,16},p);break;
            case "open":
                Path q=new Path();q.moveTo(2,19);q.lineTo(2,5);q.lineTo(9,5);q.lineTo(11,8);q.lineTo(20,8);q.lineTo(20,11);
                q.moveTo(2,19);q.lineTo(5,11);q.lineTo(22,11);q.lineTo(19,19);q.close();c.drawPath(q,p);break;
            case "mark":
                p.setStrokeWidth(2.3f);
                c.drawLines(new float[]{13,4,4,4,4,4,4,20,4,20,9,20,15,20,20,20,20,20,20,10,4,12,11,12,11,12,11,4},p);
                p.setColor(0xffffffff);c.drawLines(new float[]{16,5,22,5,19,2,19,8},p);break;
        }
    }
    static final class Blueprint extends View {
        private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        Blueprint(Context c){super(c);}
        @Override protected void onDraw(Canvas c){
            float w=getWidth(),h=getHeight(),s=Math.min(w/332,h/142);
            c.translate((w-332*s)*.5f,(h-142*s)*.5f);c.scale(s,s);
            p.setColor(0x2441859c);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(.65f);
            for(int x=0;x<=332;x+=14)c.drawLine(x,4,x,138,p);
            for(int y=1;y<=140;y+=14)c.drawLine(-6,y,338,y,p);
            p.setColor(0xff82acbd);p.setStrokeWidth(1.45f);
            c.drawRect(38,21,294,121,p);c.drawRect(42,25,290,117,p);
            c.drawLines(new float[]{122,25,122,75,126,25,126,75,208,25,208,75,212,25,212,75,
                42,75,79,75,98,75,160,75,179,75,245,75,264,75,290,75,
                79,75,79,56,160,75,160,56,245,75,245,56},p);
            p.setStrokeWidth(.8f);p.setColor(0xff6892a9);
            for(int x:new int[]{79,160,245})c.drawArc(x-19,37,x+19,75,-90,90,false,p);
            c.drawLines(new float[]{38,7,38,18,294,7,294,18,38,11,294,11,35,14,41,8,291,14,297,8,24,21,34,21,24,121,34,121,28,21,28,121,25,24,31,18,25,124,31,118},p);
            p.setStrokeWidth(1.3f);p.setColor(0xff54deb8);
            c.drawLines(new float[]{63,44,269,44,269,44,269,96,269,96,63,96,63,96,63,44,148,44,148,96},p);
            for(int x:new int[]{63,104,148,188,229,269})for(int y:new int[]{44,96}){
                p.setStyle(Paint.Style.FILL);p.setColor(0xff112539);c.drawCircle(x,y,6,p);
                p.setStyle(Paint.Style.STROKE);p.setColor(0xff65ead0);c.drawCircle(x,y,6,p);
                c.drawLine(x-4,y-4,x+4,y+4,p);c.drawLine(x-4,y+4,x+4,y-4,p);
            }
            p.setColor(0xfffec96a);c.drawRect(44,86,52,105,p);c.drawLine(44,86,52,105,p);c.drawLine(52,96,57,96,p);
        }
    }
}

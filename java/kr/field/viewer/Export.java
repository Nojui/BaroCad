// SPDX-License-Identifier: GPL-3.0-or-later
package kr.field.viewer;
import android.graphics.*;
import android.content.res.AssetManager;
import java.nio.charset.StandardCharsets;
import java.util.zip.*;
import java.io.*;
import java.util.*;
import static java.lang.Math.*;

/** One-page vector PDF from the CAD model, independent of the onscreen tile cache. */
final class Export {
    final Cad doc;
    final AssetManager assets;
    final Typeface face;
    final ArrayList<Notes.Mark> marks=new ArrayList<>();
    final double cx,cy,spanX,spanY,units;
    final int paperW,paperH;
    final boolean thick,whole,legacy;
    final Appearance style;
    Export(Board b,Typeface face,boolean whole,boolean include,boolean a3){
        legacy=b.legacyColors;style=b.style;
        assets=b.getContext().getAssets();this.face=face;doc=b.doc;thick=b.stroke;this.whole=whole;
        Notes n=b.notes;units=n==null?0:n.factor;
        if(include&&n!=null)marks.addAll(n.saved);
        if(whole){
            Cad.Box box=doc.extents();
            for(Notes.Mark item:marks)box.add(item);
            cx=(box.l+box.r)*.5;cy=(box.b+box.t)*.5;
            spanX=max(1e-9,box.w());spanY=max(1e-9,box.h());
        }else{
            cx=b.cx;cy=b.cy;spanX=b.getWidth()/b.zoom;spanY=b.getHeight()/b.zoom;
        }
        int small=a3?842:595,large=a3?1191:842;
        paperW=spanX>spanY?large:small;paperH=spanX>spanY?small:large;
    }
    void write(OutputStream out)throws IOException{
        new Writer(out).create();
    }
    static final class Counter extends FilterOutputStream {
        long pos;
        Counter(OutputStream target){super(target);}
        public void write(int b)throws IOException{out.write(b);pos++;}
        public void write(byte[] b,int o,int n)throws IOException{out.write(b,o,n);pos+=n;}
        void ascii(String s)throws IOException{write(s.getBytes(StandardCharsets.US_ASCII));}
    }
    private byte[] asset(String name)throws IOException{
        try(InputStream in=assets.open(name)){
            ByteArrayOutputStream a=new ByteArrayOutputStream();byte[] buf=new byte[32768];
            int n;while((n=in.read(buf))!=-1)a.write(buf,0,n);
            return a.toByteArray();
        }
    }
    static final String HEX="0123456789ABCDEF";
    static void hex(StringBuilder b,int k){
        for(int shift=12;shift>=0;shift-=4)b.append(HEX.charAt((k>>shift)&15));
    }
    static String num(double v){
        long fixed=round(v*100000);
        if(fixed==0)return "0";
        if(fixed==Long.MIN_VALUE||fixed==Long.MAX_VALUE||!Double.isFinite(v))throw new IllegalArgumentException("range");
        long fraction=abs(fixed)%100000;
        String high=(fixed<0?"-":"")+(abs(fixed)/100000);
        if(fraction==0)return high;
        String t=Long.toString(100000+fraction);
        int end=6;while(t.charAt(end-1)=='0')end--;
        return high+"."+t.substring(1,end);
    }

    /** Only emit page painting operators and embedded, hexadecimal text. No links or actions. */
    final class Writer{
        final Counter dst;
        final long[] starts=new long[12];
        final Plotter palette=new Plotter(face,1,legacy).appearance(style);
        final double z=min((paperW-48)/spanX,(paperH-48)/spanY);
        final byte[] map;
        final BitSet used=new BitSet(65536);
        BufferedWriter page;
        Writer(OutputStream out)throws IOException{
            dst=new Counter(out);map=asset("NanumMap.bin");
            if(map.length!=262144)throw new IOException("font");
        }
        void begin(int i)throws IOException{starts[i]=dst.pos;dst.ascii(i+" 0 obj\n");}
        void object(int i,String s)throws IOException{begin(i);dst.ascii(s+"\nendobj\n");}
        void binary(int i,byte[] bytes,String extra)throws IOException{
            ByteArrayOutputStream packed=new ByteArrayOutputStream();
            try(DeflaterOutputStream zip=new DeflaterOutputStream(packed)){zip.write(bytes);}
            begin(i);dst.ascii("<< /Length "+packed.size()+" /Filter /FlateDecode "+extra+" >>\nstream\n");
            packed.writeTo(dst);dst.ascii("\nendstream\nendobj\n");
        }
        void create()throws IOException{
            dst.ascii("%PDF-1.7\n%");dst.write(new byte[]{-30,-29,-49,-45,10});
            object(1,"<< /Type /Catalog /Pages 2 0 R >>");
            object(2,"<< /Type /Pages /Kids [3 0 R] /Count 1 >>");
            object(3,"<< /Type /Page /Parent 2 0 R /MediaBox [0 0 "+paperW+" "+paperH+"] "+
                "/Resources << /Font << /F 6 0 R >> /ExtGState << /wash << /Type /ExtGState /ca 0.14 >> >> >> /Contents 4 0 R >>");
            begin(4);dst.ascii("<< /Filter /FlateDecode /Length 5 0 R >>\nstream\n");
            long start=dst.pos;
            Deflater def=new Deflater(Deflater.BEST_SPEED);
            try{
                DeflaterOutputStream stream=new DeflaterOutputStream(dst,def,32768);
                page=new BufferedWriter(new OutputStreamWriter(stream,StandardCharsets.US_ASCII),32768);
                render();page.flush();stream.finish();
            }finally{def.end();}
            long size=dst.pos-start;dst.ascii("\nendstream\nendobj\n");
            object(5,Long.toString(size));font();
            long table=dst.pos;
            dst.ascii("xref\n0 "+starts.length+"\n0000000000 65535 f \n");
            for(int i=1;i<starts.length;i++)dst.ascii(String.format(Locale.US,"%010d 00000 n \n",starts[i]));
            dst.ascii("trailer\n<< /Size "+starts.length+" /Root 1 0 R >>\nstartxref\n"+table+"\n%%EOF\n");dst.flush();
        }
        int advance(int cp){int k=131072+cp*2;return ((map[k]&255)<<8)|(map[k+1]&255);}
        void font()throws IOException{
            StringBuilder widths=new StringBuilder(),cmap=new StringBuilder(
                "/CIDInit /ProcSet findresource begin\n12 dict begin\nbegincmap\n"+
                "/CIDSystemInfo << /Registry (Adobe) /Ordering (UCS) /Supplement 0 >> def\n"+
                "/CMapName /NanumUnicode def\n/CMapType 2 def\n1 begincodespacerange\n<0000> <FFFF>\nendcodespacerange\n");
            int remaining=used.cardinality(),i=used.nextSetBit(0);
            while(remaining>0){
                int n=min(100,remaining);remaining-=n;cmap.append(n).append(" beginbfchar\n");
                while(n-->0){
                    widths.append(i).append(" [").append(advance(i)).append("] ");
                    cmap.append('<');hex(cmap,i);cmap.append("> <");hex(cmap,i);cmap.append(">\n");i=used.nextSetBit(i+1);
                }
                cmap.append("endbfchar\n");
            }
            cmap.append("endcmap\nCMapName currentdict /CMap defineresource pop\nend\nend\n");
            object(6,"<< /Type /Font /Subtype /Type0 /BaseFont /NanumGothic /Encoding /Identity-H /DescendantFonts [7 0 R] /ToUnicode 11 0 R >>");
            object(7,"<< /Type /Font /Subtype /CIDFontType2 /BaseFont /NanumGothic "+
                "/CIDSystemInfo << /Registry (Adobe) /Ordering (Identity) /Supplement 0 >> "+
                "/FontDescriptor 8 0 R /CIDToGIDMap 10 0 R /DW 1000 /W ["+widths+"] >>");
            object(8,"<< /Type /FontDescriptor /FontName /NanumGothic /Flags 4 /FontBBox [-14 -198 1005 844] "+
                "/ItalicAngle 0 /Ascent 844 /Descent -156 /CapHeight 760 /StemV 80 /FontFile2 9 0 R >>");
            byte[] data=asset("NanumGothic-Regular.ttf");
            binary(9,data,"/Length1 "+data.length);binary(10,Arrays.copyOf(map,131072),"");
            binary(11,cmap.toString().getBytes(StandardCharsets.US_ASCII),"");
        }
        double x(double u){return paperW*.5+(u-cx)*z;}
        double y(double v){return paperH*.5+(v-cy)*z;}
        String pt(double u,double v){return num(u)+" "+num(v)+" ";}
        void color(int value,boolean fill)throws IOException{
            page.write(num(Color.red(value)/255.)+" "+num(Color.green(value)/255.)+" "+num(Color.blue(value)/255.)+(fill?" rg\n":" RG\n"));
        }
        void path(double[] pts,int n)throws IOException{path(pts,n,0,0);}
        void path(double[] pts,int n,double dx,double dy)throws IOException{
            boolean start=true;
            for(int k=0;k<n;k+=2){
                if(Double.isNaN(pts[k])){start=true;continue;}
                page.write(pt(x(pts[k]+dx),y(pts[k+1]+dy))+(start?"m\n":"l\n"));start=false;
            }
        }
        void circle(double a,double b,double r)throws IOException{
            double k=.5522847498307936*r;
            page.write(pt(a+r,b)+"m\n"+pt(a+r,b+k)+pt(a+k,b+r)+pt(a,b+r)+"c\n"+
                pt(a-k,b+r)+pt(a-r,b+k)+pt(a-r,b)+"c\n"+
                pt(a-r,b-k)+pt(a-k,b-r)+pt(a,b-r)+"c\n"+
                pt(a+k,b-r)+pt(a+r,b-k)+pt(a+r,b)+"c h\n");
        }
        String encode(String s){
            s=s.replace("㎡","m²").replace("㎟","mm²").replace("㎜","mm").replace("㎠","cm²")
                .replace("Ω","Ohm").replace("Ω","Ohm").replace("⌀","Ø");
            StringBuilder b=new StringBuilder(s.length());
            for(int i=0;i<s.length();){
                int cp=s.codePointAt(i);i+=Character.charCount(cp);
                if(cp>65535||advance(cp)==0)cp=cp<=32?' ':'?';
                used.set(cp);b.append((char)cp);
            }
            return b.toString();
        }
        double length(String text){
            long sum=0;
            for(int i=0;i<text.length();i++)sum+=advance(text.charAt(i));
            return sum/1000.;
        }
        void text(String s,double a,double b,double size,double ratio,double fit,double angle,int align,int vertical)throws IOException{
            double width=length(s);
            if(width<=0||size<.0001)return;
            double xs=fit>0?fit/width:size*ratio,co=cos(angle),si=sin(angle);
            double dx=-xs*width*(align==0?0:align==1?.5:1);
            double dy=-size*(vertical==3?54.:vertical==2?26.:0)/64.;
            page.write("BT /F 1 Tf "+pt(co*xs,si*xs)+pt(-si*size,co*size)+pt(a+co*dx-si*dy,b+si*dx+co*dy)+"Tm <");
            StringBuilder buf=new StringBuilder(4096);
            for(int k=0;k<s.length();k++){
                if(buf.length()>=4096){
                    page.write(buf.toString());page.write("> Tj\n<");buf.setLength(0);
                }
                hex(buf,s.charAt(k));
            }
            page.write(buf.toString());page.write("> Tj ET\n");
        }
        void mark(Notes.Mark m)throws IOException{
            if(m.n<2)return;
            boolean area=m.type==Notes.AREA,pen=m.type==Notes.PEN;
            int c=pen?m.color:area?0xffac5700:0xff007761;
            if(area){
                page.write("q /wash gs\n");color(c,true);path(m.xy,m.n);page.write("h f Q\n");
            }
            color(c,false);
            page.write(num(pen?max(.7,min(32,m.width*z)):1.6)+" w\n");
            path(m.xy,m.n);if(m.n==2)page.write(pt(x(m.xy[0]),y(m.xy[1]))+"l ");
            page.write(area?"h S\n":"S\n");
            if(pen)return;
            color(c,true);
            for(int j=0;j<m.n;j+=2){circle(x(m.xy[j]),y(m.xy[j+1]),2.3);page.write("f\n");}
            String label=encode(Notes.result(m,units));double fs=paperW>900||paperH>900?14:11,w=length(label)*fs+14;
            double a=x(.5*(m.l+m.r)),b=y(.5*(m.b+m.t))+(area?0:fs+3);
            page.write(pt(a-w*.5,b-fs*.8)+pt(w,fs*1.6)+"re f\n");
            color(Color.WHITE,true);text(label,a,b-fs*.36,fs,1,0,0,1,0);
        }
        void render()throws IOException{
            double w=whole?paperW-12:spanX*z,h=whole?paperH-12:spanY*z;
            page.write("q "+pt((paperW-w)*.5,(paperH-h)*.5)+pt(w,h)+"re W n\n1 J 1 j\n"+(thick?"0.78":"0.42")+" w\n");
            double l=cx-w*.5/z,r=cx+w*.5/z,b=cy-h*.5/z,t=cy+h*.5/z;
            for(int pass=0;pass<3;pass++){
                int prev=0;boolean first=true;
                for(Cad.Item e:doc.items){
                    if((e.fill?0:e.text==null?1:2)!=pass||!e.visible()||!e.overlaps(l,b,r,t))continue;
                    if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
                    if(first||prev!=e.color){color(palette.pdfInk(e.color),pass!=1);prev=e.color;first=false;}
                    if(e.crop!=null)page.write("q "+pt(x(e.crop.l),y(e.crop.b))+pt(e.crop.w()*z,e.crop.h()*z)+"re W n\n");
                    if(e.crop instanceof Clip)for(Clip cut=(Clip)e.crop;cut!=null;cut=cut.parent)if(!cut.rect){
                        path(cut.ring,cut.ring.length);page.write("h W* n\n");
                    }
                    if(e.text!=null){
                        text(encode(e.text),x(e.x),y(e.y),e.size*z*64/54,e.ratio,e.fit*z,e.angle,e.align,e.vertical);
                    }else if(e.circle){circle(x(e.x),y(e.y),e.size*z);page.write("S\n");}
                    else if(e.path!=null){path(e.path,e.path.length,e.offX,e.offY);page.write(e.fill?"f*\n":"S\n");}
                    if(e.crop!=null)page.write("Q\n");
                }
            }
            for(Notes.Mark m:marks)if(m.overlaps(l,b,r,t))mark(m);
            page.write("Q\n");
        }
    }
}

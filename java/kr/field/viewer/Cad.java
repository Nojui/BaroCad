// SPDX-License-Identifier: GPL-3.0-or-later
package kr.field.viewer;
import java.io.*;
import java.nio.*;
import java.nio.charset.*;
import java.util.*;
import static java.lang.Math.*;

/** Read-only 2D model-space reader. World coordinates stay in double precision. */
final class Cad {
    static final int INHERIT=256;
    static final class Layer {
        final String name;
        int color=7, count,depth;
        volatile boolean on=true,solo;
        boolean initial=true;
        Layer(String s){name=s;}
    }
    static class Box {
        double l=Double.POSITIVE_INFINITY,b=l,r=-l,t=-l;
        void add(double x,double y){l=min(l,x);r=max(r,x);b=min(b,y);t=max(t,y);}
        void add(Box v){if(v.l<=v.r){add(v.l,v.b);add(v.r,v.t);}}
        boolean overlaps(double x,double y,double xx,double yy){return xx>=l&&x<=r&&yy>=b&&y<=t;}
        double w(){return r-l;} double h(){return t-b;}
    }
    static final class Item extends Box {
        Layer layer; Layer[] parents;int color;
        double[] path;
        // Translated instances share immutable coordinates in the same linear frame.
        double offX,offY;
        double world(int j){return path[j]+((j&1)==0?offX:offY);}
        Template template;
        boolean fill,circle;
        String text;
        String style;
        Box crop;
        double x,y,size,ratio=1,angle,fit;
        int align,vertical;
        Ref ref;
        boolean visible(){
            if(layer.solo)return true;
            if(parents!=null)for(Layer z:parents)if(z.solo)return true;
            if(!layer.on)return false;
            if(parents!=null)for(Layer z:parents)if(!z.on)return false;
            return true;
        }
        double cx(){return (l+r)*.5;}
        double cy(){return (b+t)*.5;}
    }
    static final class Template extends Box {
        final double a,b0,c,d;
        final double[] xy;
        Template(Tx tr,Item o)throws IOException{
            a=tr.a;b0=tr.b;c=tr.c;d=tr.d;
            boolean same=a==1&&b0==0&&c==0&&d==1;
            xy=same?o.path:new double[o.path.length];
            for(int i=0;i<xy.length;i+=2){
                double x=o.path[i],y=o.path[i+1];
                if(!same){xy[i]=a*x+c*y;xy[i+1]=b0*x+d*y;}
                if(!Double.isNaN(x))add(xy[i],xy[i+1]);
            }
        }
        boolean fits(Tx tr){return a==tr.a&&b0==tr.b&&c==tr.c&&d==tr.d;}
    }
    static final class Ref {
        String handle,ext;
        double[] window;
        String name; int cols,rows;
        double sx,sy,dx,dy;
    }
    static final class Block {
        double x,y;
        ArrayList<Item> a=new ArrayList<>();
        boolean external,overlay;
        String path="";
    }
    final LinkedHashMap<String,Layer> layers=new LinkedHashMap<>();
    final HashMap<String,Block> blocks=new HashMap<>();
    final ArrayList<Item> items=new ArrayList<>(),texts=new ArrayList<>();
    final TreeSet<String> omissions=new TreeSet<>();
    final HashSet<String> xrefs=new HashSet<>();
    int paper,warning,approximated,units;
    double baseX,baseY;
    boolean hasBase;
    String headerKey="";
    long vertices,visits,storedPoints,shared,clipValues,clipWork;
    int clips;
    Set<String> selected;
    Clip.Reader filters=new Clip.Reader();
    // Cap both index entries and path storage against the current heap.
    static final class Limit extends IOException {
        List<String> choices;
        Limit(){super("기기의 도면 표시 한도에 도달했어요. 필요한 레이어를 골라 주세요.");}
    }
    final long budget=min(340L<<20,Runtime.getRuntime().maxMemory()*55/100);
    void guard(long pts)throws Limit{
        if(items.size()>=1400000||vertices+pts>48000000L
                ||(items.size()+1L)*232L+storedPoints*16L>budget)throw new Limit();
        vertices+=pts;
    }
    void checkMemory()throws Limit{
        Runtime mem=Runtime.getRuntime();
        if(mem.maxMemory()-mem.totalMemory()+mem.freeMemory()<min(40L<<20,mem.maxMemory()/7))throw new Limit();
    }
    void setSelection(Set<String> names){selected=names==null?null:new HashSet<>(names);}
    String encoding;
    java.util.function.ToDoubleFunction<String> widthOf;
    Index index;
    final Pages pages=new Pages();
    final LinkedHashMap<String,String> styles=new LinkedHashMap<>();
    String pageName="";
    volatile Object lettering; // optional screen renderer, kept independent of Android for CLI tests
    static String key(String s){return s.toUpperCase(Locale.ROOT);}
    Layer layer(String name){
        String k=key(name);Layer v=layers.get(k);
        if(v==null){v=new Layer(name);layers.put(k,v);}
        return v;
    }
    Box extents(){Box all=new Box();for(Item o:items)if(o.visible())all.add(o);return all;}
    // Spatial index independent of visible layer state.
    static final class Index extends Box {
        final Item[] a;final int from,to;
        Index first,second;
        double largest;
        static final Comparator<Item> X=(u,v)->Double.compare(u.cx(),v.cx());
        static final Comparator<Item> Y=(u,v)->Double.compare(u.cy(),v.cy());
        Index(Item[] data,int start,int end) {
            a=data;from=start;to=end;
            for(int i=start;i<end;i++){
                Item e=a[i];add(e);
                largest=max(largest,max(e.w(),e.h()));
            }
            if(end-start>56){
                Arrays.sort(a,start,end,w()>h()?X:Y);
                int m=(start+end)>>>1;
                first=new Index(a,start,m);second=new Index(a,m,end);
            }
        }
        void query(ArrayList<Item> found,double x,double y,double xx,double yy,double tiny){
            if(largest<=tiny||!overlaps(x,y,xx,yy))return;
            if(first!=null){
                first.query(found,x,y,xx,yy,tiny);second.query(found,x,y,xx,yy,tiny);
            }else for(int i=from;i<to;i++){
                Item o=a[i];
                if(o.visible()&&o.overlaps(x,y,xx,yy)&&max(o.w(),o.h())>tiny)found.add(o);
            }
        }
    }
    static IOException heavy(){return new IOException("표시할 객체가 너무 많아요. 도면을 구역별로 나눠 주세요.");}
    static final class Tx {
        double a=1,b,c,d=1,x,y;
        double u(double f,double g){return a*f+c*g+x;}
        double v(double f,double g){return b*f+d*g+y;}
        Tx child(Item o,Block blk,int i,int j){
            Ref q=o.ref; double co=cos(o.angle),si=sin(o.angle);
            Tx k=new Tx();
            k.a=q.sx*(a*co+c*si);k.b=q.sx*(b*co+d*si);
            k.c=q.sy*(-a*si+c*co);k.d=q.sy*(-b*si+d*co);
            double px=o.x+co*i*q.dx-si*j*q.dy,py=o.y+si*i*q.dx+co*j*q.dy;
            k.x=u(px,py)-k.a*blk.x-k.c*blk.y;k.y=v(px,py)-k.b*blk.x-k.d*blk.y;
            return k;
        }
    }
    void expand(Block block,Tx tr,Layer inherited,Layer[] chain,int byBlock,Set<Block> stack) throws IOException {
        expand(block,tr,inherited,chain,byBlock,stack,null);
    }
    void expand(Block block,Tx tr,Layer inherited,Layer[] chain,int byBlock,Set<Block> stack,Clip clip) throws IOException {
        if(stack.size()>36||!stack.add(block)){omissions.add("순환 블록");return;}
        for(Item o:block.a){
            if((visits&1023)==0&&Thread.currentThread().isInterrupted())throw new InterruptedIOException();
            if((visits&8191)==0)checkMemory();
            if(++visits>12000000L)throw new Limit();
            Layer z=inherited!=null&&o.layer.name.equals("0")?inherited:o.layer;
            if(selected!=null&&o.ref==null&&!selected.contains(z.name))continue;
            int col=o.color==INHERIT?z.color:o.color==0?byBlock:o.color;
            if(o.ref!=null) {
                Ref f=o.ref;Block sub=blocks.get(f.name);
                if(sub==null||sub.external){
                    if(sub!=null)xrefs.add(f.name);else omissions.add("누락된 블록");
                    continue;
                }
                Layer[] next=chain==null?new Layer[]{z}:Arrays.copyOf(chain,chain.length+1);
                next[next.length-1]=z;
                if((long)f.rows*f.cols>250000||(visits+=(long)f.rows*f.cols)>12000000)throw new Limit();
                for(int j=0;j<f.rows;j++)for(int i=0;i<f.cols;i++){
                    Tx child=tr.child(o,sub,i,j);Clip cut=clip;
                    if(f.window!=null){
                        if((clipValues+=f.window.length)>4000000L)throw new Limit();
                        clips++;cut=Clip.place(f.window,child,clip);if(!cut.valid())continue;
                    }
                    expand(sub,child,z,next,col,stack,cut);
                }
                continue;
            }
            Item v=tr==ID?o:new Item();
            v.layer=z;v.color=col;v.parents=chain==null?o.parents:chain;
            if(o.text!=null) {
                double cs=cos(o.angle),sn=sin(o.angle);
                double ux=tr.a*cs+tr.c*sn, uy=tr.b*cs+tr.d*sn;
                double vx=-tr.a*sn+tr.c*cs,vy=-tr.b*sn+tr.d*cs;
                double x=tr.u(o.x,o.y),y=tr.v(o.x,o.y);
                v.text=o.text;v.style=o.style;v.x=x;v.y=y;v.size=o.size*hypot(vx,vy);
                v.ratio=o.ratio*hypot(ux,uy)/max(1e-12,hypot(vx,vy));v.angle=atan2(uy,ux);
                v.fit=o.fit*hypot(ux,uy);v.align=o.align;v.vertical=o.vertical;
                double span=estimate(v.text);
                if(widthOf!=null&&v.fit<=0)span=max(span,widthOf.applyAsDouble(v.text));
                double width=v.fit>0?v.fit:span*v.size*v.ratio;
                double left=-width*v.align/2.0;
                double bot=v.vertical==3?-v.size:v.vertical==2?-v.size*.5:0;
                double co=cos(v.angle),si=sin(v.angle);
                for(int k=0;k<4;k++){
                    double dx=left+((k&1)==0?-.1*v.size:width+.1*v.size);
                    double dy=bot+((k&2)==0?-.25:1.25)*v.size;
                    v.add(x+dx*co-dy*si,y+dx*si+dy*co);
                }
            }else if(o.circle){
                // Store real circles as centre/radius. A non-uniform block transform
                // can turn a circle into an ellipse; keep the sampled path in that case.
                double x=tr.u(o.x,o.y),y=tr.v(o.x,o.y),rad=o.size;
                double a=tr.a*rad,b=tr.b*rad,c=tr.c*rad,d=tr.d*rad;
                double r1=hypot(a,b),r2=hypot(c,d);
                if(abs(r1-r2)<=1e-10*r1&&abs(a*c+b*d)<=1e-10*r1*r2){
                    v.circle=true;v.x=x;v.y=y;v.size=r1;
                    v.add(x-r1,y-r1);v.add(x+r1,y+r1);

                }else{
                    Points pts=new Points();pts.arc(x,y,a,b,c,d,0,PI*2);
                    v.path=pts.done();v.circle=false;
                    storedPoints+=v.path.length/2;
                    for(int j=0;j<v.path.length;j+=2)v.add(v.path[j],v.path[j+1]);
                }
            }else if(o.path!=null){
                v.fill=o.fill;
                if(v==o){
                    storedPoints+=v.path.length/2;
                    for(int k=0;k<v.path.length;k+=2)if(!Double.isNaN(v.path[k]))v.add(v.path[k],v.path[k+1]);
                }else{
                    Template tpl=o.template;
                    if(tpl==null||!tpl.fits(tr)){
                        tpl=new Template(tr,o);
                        if(o.template==null)o.template=tpl;
                        storedPoints+=tpl.xy.length/2;
                    }else shared++;
                    v.path=tpl.xy;
                    v.offX=tr.u(o.offX,o.offY);v.offY=tr.v(o.offX,o.offY);
                    v.l=tpl.l+v.offX;v.r=tpl.r+v.offX;v.b=tpl.b+v.offY;v.t=tpl.t+v.offY;
                }
            }
            if(v.l<=v.r&&v.b<=v.t&&max(max(abs(v.l),abs(v.b)),max(abs(v.r),abs(v.t)))<1e17){
                Clip active=clip;
                if(o.crop!=null&&tr!=ID){
                    active=Clip.project(o.crop,tr,clip);
                    if(!active.valid())continue;
                }
                if(active!=null){
                    for(Clip q=active;q!=null;q=q.parent)if(!q.rect&&(clipWork+=q.ring.length)>160000000L)throw new Limit();
                    if(!active.apply(v))continue;
                }
                guard(v.path==null?1:v.path.length/2);
                items.add(v);z.count++;
                if(v.text!=null)texts.add(v);
            }
        }
        stack.remove(block);
    }
    static final Tx ID=new Tx();
    static double estimate(String s){
        double w=0;
        for(int i=0;i<s.length();i++){char c=s.charAt(i);w+=c>255?1.12:(" ilI.".indexOf(c)>=0?.36:.73);}
        return max(.2,w);
    }
    static Charset korean(){
        for(String name:new String[]{"x-windows-949","MS949","windows-949","EUC-KR"}){
            try{return Charset.forName(name);}catch(Exception ignored){}
        }
        return StandardCharsets.UTF_8;
    }
    static Charset detect(File file) throws IOException {
        byte[] a=new byte[131072];int n;
        try(FileInputStream is=new FileInputStream(file)){n=is.read(a);}
        if(n<4)throw new IOException("파일이 비어 있거나 읽을 수 없어요.");
        String h=new String(a,0,min(n,8192),StandardCharsets.ISO_8859_1).toUpperCase(Locale.ROOT);
        if(h.startsWith("AUTOCAD BINARY"))throw new IOException("바이너리 DXF는 열 수 없어요. DWG 또는 ASCII DXF를 선택하세요.");
        if(h.contains("AC1021")||h.contains("AC1024")||h.contains("AC1027")||h.contains("AC1032"))return StandardCharsets.UTF_8;
        if(h.contains("ANSI_949")||h.contains("CP949"))return korean();
        CoderResult check=StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(a,0,n),CharBuffer.allocate(n),false);
        return check.isError()?korean():StandardCharsets.UTF_8;
    }
    static String unescape(String s){
        if(s.indexOf('\\')<0&&s.indexOf("%%")<0)return s;
        StringBuilder v=new StringBuilder(s.length());
        for(int i=0;i<s.length();i++){
            char ch=s.charAt(i);
            if(ch=='\\'&&i+6<s.length()&&s.regionMatches(true,i,"\\U+",0,3)){
                try{v.append((char)Integer.parseInt(s.substring(i+3,i+7),16));i+=6;continue;}
                catch(Exception ignored){}
            }
            if(ch=='\\'&&i+7<s.length()&&s.regionMatches(true,i,"\\M+3",0,4)){
                try{int pair=Integer.parseInt(s.substring(i+4,i+8),16);
                    v.append(new String(new byte[]{(byte)(pair>>8),(byte)pair},korean()));i+=7;continue;
                }catch(Exception ignored){}
            }
            if(ch=='%'&&i+2<s.length()&&s.charAt(i+1)=='%'){
                char k=Character.toLowerCase(s.charAt(i+2));
                if(k=='d'||k=='p'||k=='c'||k=='%'){v.append(k=='d'?'°':k=='p'?'±':k=='c'?'Ø':'%');i+=2;continue;}
                if(k=='u'||k=='o'||k=='k'){i+=2;continue;}
            }
            v.append(ch);
        }
        return v.toString();
    }
    static String plain(String s){
        s=unescape(s);StringBuilder v=new StringBuilder(s.length());
        for(int i=0;i<s.length();i++){
            char c=s.charAt(i);
            if(c=='{'||c=='}')continue;
            if(c!='\\'||i+1>=s.length()){v.append(c);continue;}
            c=s.charAt(++i);
            if(c=='P'||c=='X'||c=='N'){v.append('\n');continue;}
            if(c=='~'){v.append(' ');continue;}
            if("LlOoKk".indexOf(c)>=0)continue;
            if("AaCcFfHhQqTtWwpSs".indexOf(c)>=0){
                int stop=s.indexOf(';',i+1);
                if(stop>=0){if(c=='S'||c=='s')v.append(s.substring(i+1,stop).replace('#','/').replace('^','/'));i=stop;continue;}
            }
            v.append(c);
        }
        return v.toString();
    }
    static class Record {
        int n;int[] tags=new int[48];String[] data=new String[48];String type;
        void put(int code,String s)throws IOException{
            if(n>=700000||s.length()>1500000)throw heavy();
            if(n==tags.length){tags=Arrays.copyOf(tags,n*2);data=Arrays.copyOf(data,n*2);}
            tags[n]=code;data[n++]=s;
        }
        int at(int code){for(int i=0;i<n;i++)if(tags[i]==code)return i;return -1;}
        String str(int code,String fallback){int i=at(code);return i<0?fallback:data[i].trim();}
        double num(int i,double def){
            if(i<0||i>=n)return def;
            try{double d=Double.parseDouble(data[i]);return Double.isFinite(d)?d:def;}catch(Exception e){return def;}
        }
        double d(int code,double def){return num(at(code),def);}
        double d(int code){return d(code,0);}
        int integer(int code,int def){return (int)d(code,def);}
        int color(int def){return at(420)>=0?0xff000000|(integer(420,0)&0xffffff):abs(integer(62,def));}
        String characters(boolean multi)throws IOException{
            StringBuilder s=new StringBuilder();
            for(int i=0;i<n;i++)if(tags[i]==1||(multi&&tags[i]==3)){
                s.append(data[i]);if(s.length()>180000)throw heavy();
            }
            return multi?plain(s.toString()):unescape(s.toString());
        }
    }
    static final class Points{
        double[] pts=new double[32];int n;
        void add(double x,double y)throws IOException{
            if(n>=2000000)throw heavy();
            if(n==pts.length)pts=Arrays.copyOf(pts,n*2);
            pts[n++]=x;pts[n++]=y;
        }
        void arc(double cx,double cy,double ux,double uy,double vx,double vy,double start,double sweep)throws IOException{
            int steps=(int)min(256,max(4,ceil(abs(sweep)*18)));
            for(int j=0;j<=steps;j++){double a=start+sweep*j/steps;
                add(cx+ux*cos(a)+vx*sin(a),cy+uy*cos(a)+vy*sin(a));}
        }
        void extend(double x,double y,double bulge)throws IOException{
            if(n>=2&&abs(bulge)>.00005&&abs(bulge)<1e5){
                double a=pts[n-2],b=pts[n-1],k=(1-bulge*bulge)/(4*bulge);
                double cx=(x+a)/2-(y-b)*k,cy=(b+y)/2+(x-a)*k;
                double dx=a-cx,dy=b-cy;
                arc(cx,cy,dx,dy,-dy,dx,0,4*atan(bulge));
            }else add(x,y);
        }
        double[] done(){return Arrays.copyOf(pts,n);}
    }

    static void vertices(Record rec,int first,int end,int code,boolean closed,Points p)throws IOException{
        int start=p.n;double last=0;
        for(int i=first;i<end;i++)if(rec.tags[i]==code){
            double x=rec.num(i,0),y=0,next=0;
            for(int j=i+1;j<end&&rec.tags[j]!=code;j++){
                if(rec.tags[j]==code+10)y=rec.num(j,0);
                else if(rec.tags[j]==42)next=rec.num(j,0);
            }
            if(p.n==start)p.add(x,y);else p.extend(x,y,last);
            last=next;
        }
        if(closed&&p.n-start>=4)p.extend(p.pts[start],p.pts[start+1],last);
    }
    void label(Record r,Block target,boolean multi,boolean attrib)throws IOException{
        int mode=r.integer(72,0),vert=r.integer(attrib?74:73,0);
        int attach=max(0,min(8,r.integer(71,1)-1));
        double height=abs(r.d(40,1)),ang=toRadians(r.d(50));
        if(height<1e-10)return;
        if(multi&&r.at(11)>=0&&r.at(11)>r.at(50))ang=atan2(r.d(21),r.d(11,1));
        boolean fit=!multi&&(mode==3||mode==5);
        double x=r.d(10),y=r.d(20),length=0;
        if(fit&&r.at(11)>=0){length=hypot(r.d(11)-x,r.d(21)-y);ang=atan2(r.d(21)-y,r.d(11)-x);}
        else if(!multi&&(mode!=0||vert!=0)&&r.at(11)>=0){x=r.d(11);y=r.d(21);}
        if(r.d(230,1)<0){x=-x;ang=PI-ang;}
        String text=r.characters(multi);
        if(text.indexOf('\ufffd')>=0)omissions.add("문자 인코딩");
        String[] lines=text.split("\n",-1);
        double gap=height*(multi?max(1.15,min(3.5,1.48*r.d(44,1))):1.5);
        int align=multi?attach%3:mode==4?1:mode==1||mode==2?mode:0;
        int v=multi?3-attach/3:mode==4?2:vert;
        for(int j=0;j<lines.length;j++){
            if(lines[j].trim().isEmpty())continue;
            Item o=base(r);o.text=lines[j];o.angle=ang;
            o.style=key(unescape(r.str(7,"STANDARD")));
            double pad=(j-(v==1?lines.length-1:v==2?(lines.length-1)*.5:0))*gap;
            o.x=x+sin(ang)*pad;o.y=y-cos(ang)*pad;
            o.size=height;o.ratio=multi?1:max(.05,min(10,abs(r.d(41,1))));
            o.align=align;o.vertical=v;o.fit=length;
            target.a.add(o);
        }
    }
    Item base(Record r){
        Item o=new Item();o.layer=layer(unescape(r.str(8,"0")));o.color=r.color(INHERIT);return o;
    }
    String section="";
    Block current,root=new Block();
    Item poly;
    Points old;
    boolean closePoly,flip;
    double lastBulge;
    long readCount;
    void consume(Record r) throws IOException {
        String type=r.type;
        if(type==null)return;
        if(type.equals("SECTION")){section=key(r.str(2,""));return;}
        if(type.equals("ENDSEC")){section="";current=null;return;}
        if(section.equals("TABLES")&&type.equals("STYLE")){
            String file=unescape(r.str(3,"")),big=unescape(r.str(4,""));
            styles.put(key(unescape(r.str(2,"STANDARD"))),file+(big.isEmpty()?"":" + "+big));return;
        }
        if(section.equals("TABLES")&&type.equals("BLOCK_RECORD")){pages.register(r);return;}
        if(section.equals("OBJECTS")&&(type.equals("DICTIONARY")||type.equals("SPATIAL_FILTER"))){filters.object(r);return;}
        if(section.equals("OBJECTS")&&type.equals("LAYOUT")){pages.name(r);return;}
        if(section.equals("TABLES")&&type.equals("LAYER")){
            pages.layerHandles.put(key(r.str(5,"")),key(unescape(r.str(2,"0"))));
            Layer z=layer(unescape(r.str(2,"0")));z.color=r.color(7);
            z.initial=z.on=r.integer(62,7)>=0&&(r.integer(70,0)&1)==0;
            return;
        }
        if(section.equals("BLOCKS")){
            if(type.equals("BLOCK")){
                current=new Block();current.x=r.d(10);current.y=r.d(20);
                current.external=(r.integer(70,0)&12)!=0;
                current.overlay=(r.integer(70,0)&8)!=0;
                if(current.external)current.path=unescape(r.str(1,""));
                String name=key(unescape(r.str(2,r.str(3,""))));
                if(Pages.paper(name))current=pages.block(name);
                else blocks.put(name,current);
                return;
            }
            if(type.equals("ENDBLK")){current=null;return;}
        }else if(section.equals("ENTITIES")){
            current=pages.owner(r,root);
            if(current!=root)paper++;
        }else return;
        if(current==null||r.integer(60,0)==1)return;
        if(++readCount>900000)throw heavy();
        if(type.equals("VIEWPORT")){pages.viewport(current,r);return;}
        if(type.equals("VERTEX")){
            if(old!=null&&(r.integer(70,0)&128)==0){
                old.extend((flip?-1:1)*r.d(10),r.d(20),lastBulge);lastBulge=r.d(42)*(flip?-1:1);
            }
            return;
        }
        if(type.equals("SEQEND")){
            if(old!=null&&old.n>=4){
                if(closePoly)old.extend(old.pts[0],old.pts[1],lastBulge);
                poly.path=old.done();current.a.add(poly);
            }
            old=null;poly=null;return;
        }
        if(type.equals("ATTDEF")&&(r.integer(70,0)&2)==0)return;
        if(type.equals("TEXT")||type.equals("MTEXT")||type.equals("ATTRIB")||type.equals("ATTDEF")){
            if(type.startsWith("ATT")&&(r.integer(70,0)&1)!=0)return;
            label(r,current,type.equals("MTEXT"),type.startsWith("ATT"));return;
        }
        Item o=base(r);double x=r.d(10),y=r.d(20);
        Points p;int flags=r.integer(70,0);boolean mirror=r.d(230,1)<0;
        switch(type){
            case "LINE":o.path=new double[]{x,y,r.d(11),r.d(21)};mirror=false;break;
            case "POINT":o.path=new double[]{x,y,x+1e-7,y+1e-7};break;
            case "LWPOLYLINE":case "SPLINE":case "LEADER":
                p=new Points();boolean spline=type.equals("SPLINE");if(spline)approximated++;
                vertices(r,0,r.n,spline&&r.at(11)>=0?11:10,!type.equals("LEADER")&&(flags&1)==1,p);
                o.path=p.done();break;
            case "POLYLINE":poly=o;old=new Points();closePoly=(flags&1)!=0;flip=mirror;lastBulge=0;return;
            case "CIRCLE":
                o.x=mirror?-x:x;o.y=y;o.size=abs(r.d(40));o.circle=true;
                if(o.size==0)return;
                break;
            case "ARC":case "ELLIPSE":
                p=new Points();
                if(type.equals("ELLIPSE")){
                    double u=r.d(11),v=r.d(21),q=r.d(40,1),start=r.d(41),end=r.d(42,PI*2);
                    p.arc(x,y,u,v,-v*q,u*q,start,end-start+(end<=start?2*PI:0));
                }else{
                    double rad=abs(r.d(40)),start=toRadians(r.d(50)),end=toRadians(r.d(51,360));
                    p.arc(x,y,rad,0,0,rad,start,end-start+(end<=start?2*PI:0));
                }
                o.path=p.done();break;
            case "SOLID":case "TRACE":case "3DFACE":
                p=new Points();p.add(x,y);p.add(r.d(11),r.d(21));o.fill=!type.equals("3DFACE");
                if(o.fill&&r.at(13)>=0)p.add(r.d(13),r.d(23));
                p.add(r.d(12),r.d(22));if(!o.fill&&r.at(13)>=0)p.add(r.d(13),r.d(23));
                p.add(x,y);o.path=p.done();break;
            case "MLINE":Boundary.multi(this,r,o);mirror=false;break;
            case "HATCH":Boundary.hatch(this,r,o);break;
            case "INSERT":case "MINSERT":case "DIMENSION":
                Ref ref=new Ref();o.ref=ref;filters.link(ref,r);ref.name=key(unescape(r.str(2,"")));
                if(type.equals("DIMENSION")){
                    ref.sx=ref.sy=1;ref.cols=ref.rows=1;
                    if(ref.name.isEmpty()){omissions.add("일부 치수");return;}
                }else{
                    o.x=mirror?-x:x;o.y=y;o.angle=toRadians(r.d(50))*(mirror?-1:1);
                    ref.sx=r.d(41,1)*(mirror?-1:1);ref.sy=r.d(42,1);
                    ref.cols=max(1,r.integer(70,1));ref.rows=max(1,r.integer(71,1));
                    ref.dx=r.d(44);ref.dy=r.d(45);
                }
                break;
            case "VIEWPORT":case "ENDTAB":case "EOF":return;
            default:if(omissions.size()<18)omissions.add(type.length()>28?"기타 객체":type);return;
        }
        if(o.path!=null){
            if(o.path.length<4)return;
            if(mirror)for(int j=0;j<o.path.length;j+=2)o.path[j]=-o.path[j];
        }
        current.a.add(o);
    }
    static void copyShape(Item a,Item b){
        b.text=a.text;b.style=a.style;b.x=a.x;b.y=a.y;b.angle=a.angle;b.fit=a.fit;b.size=a.size;
        b.ratio=a.ratio;b.align=a.align;b.vertical=a.vertical;b.path=a.path;b.fill=a.fill;b.circle=a.circle;
        b.offX=a.offX;b.offY=a.offY;b.color=a.color;b.crop=a.crop;b.layer=a.layer;b.parents=a.parents;
    }
    // Only visit external definitions actually used by the 2D model.
    LinkedHashMap<String,Block> usedRefs(){
        LinkedHashMap<String,Block> refs=new LinkedHashMap<>();
        Set<Block> seen=new HashSet<>();
        ArrayDeque<Block> queue=new ArrayDeque<>();queue.add(root);seen.add(root);
        for(Block b:pages.blocks.values())if(seen.add(b))queue.add(b);
        while(!queue.isEmpty()){
            Block b=queue.remove();
            for(Item o:b.a)if(o.ref!=null){
                Block child=blocks.get(o.ref.name);
                if(child!=null&&seen.add(child)){
                    if(child.external)refs.put(o.ref.name,child);
                    else queue.add(child);
                }
            }
        }
        return refs;
    }
    // Keep the host INSERT matrix, namespace child definitions and respect
    // saved host layer overrides. Bind in memory only; never write either file.
    void attach(String name,Cad child){
        Block dest=blocks.get(name);
        String prefix=name+"|";
        HashMap<Layer,Layer> map=new HashMap<>();
        for(Layer src:child.layers.values()){
            String label=prefix+src.name;
            Layer z=layers.get(key(label));
            if(z==null){
                z=layer(label);z.color=src.color;z.on=src.on;z.initial=src.initial;
            }
            z.depth=src.depth+1;map.put(src,z);
        }
        if(child.hasBase){dest.x=child.baseX;dest.y=child.baseY;}
        dest.a=child.root.a;dest.external=false;
        String internal="\u0001"+prefix;
        List<Block> defs=new ArrayList<>(child.blocks.values());defs.add(dest);
        for(Block b:defs)for(Item item:b.a){
            item.layer=map.get(item.layer);
            if(item.style!=null)item.style=prefix+item.style;
            if(item.ref!=null)item.ref.name=internal+item.ref.name;
        }
        for(Map.Entry<String,Block> e:child.blocks.entrySet())blocks.put(internal+e.getKey(),e.getValue());
        for(Map.Entry<String,String> style:child.styles.entrySet())styles.put(prefix+style.getKey(),style.getValue());
        omissions.addAll(child.omissions);warning|=child.warning;approximated+=child.approximated;
    }
    private void header(int tag,String value){
        if(tag==9){headerKey=key(value.trim());return;}
        try{
            if(tag==70&&headerKey.equals("$INSUNITS"))units=Integer.parseInt(value.trim());
            if((tag==10||tag==20)&&headerKey.equals("$INSBASE")){
                double a=Double.parseDouble(value.trim());
                if(Double.isFinite(a)){hasBase=true;if(tag==10)baseX=a;else baseY=a;}
            }
        }catch(NumberFormatException ignored){}
    }
    static Cad read(File file)throws IOException{return read(file,null);}
    static Cad read(File file,java.util.function.ToDoubleFunction<String> metrics)throws IOException{
        return raw(file).finish(metrics);
    }
    static Cad raw(File file)throws IOException{
        Cad doc=new Cad();
        Charset encoding=detect(file);doc.encoding=encoding.name();
        Record r=new Record();
        try(BufferedReader br=new BufferedReader(new InputStreamReader(new FileInputStream(file),encoding),65536)){
            String code;int line=0;
            while((code=br.readLine())!=null){
                if((line++&65535)==0&&Thread.currentThread().isInterrupted())throw new InterruptedIOException();
                if(line==1)code=code.replace("\uFEFF","");
                if(code.trim().isEmpty())continue;
                String value=br.readLine();if(value==null)throw new IOException("도면 데이터가 중간에 끊겼어요.");
                int tag;
                try{tag=Integer.parseInt(code.trim());}catch(NumberFormatException e){throw new IOException("DWG 또는 ASCII DXF 파일을 선택해 주세요.");}
                if(tag==0){
                    doc.consume(r);r.n=0;r.type=key(value.trim());
                    if(r.type.equals("EOF"))break;
                }else if(doc.section.equals("HEADER")||("SECTION".equals(r.type)&&r.str(2,"").equalsIgnoreCase("HEADER")))doc.header(tag,value);
                else if(tag!=999&&r.type!=null&&(doc.section.equals("ENTITIES")||doc.section.equals("BLOCKS")||
                        r.type.equals("DICTIONARY")||r.type.equals("SPATIAL_FILTER")||r.type.equals("SECTION")||r.type.equals("LAYER")||r.type.equals("STYLE")||r.type.equals("LAYOUT")||r.type.equals("BLOCK_RECORD")))r.put(tag,value);
            }
            if(r.type!=null&&!r.type.equals("EOF"))doc.consume(r);
        }
        doc.filters.finish(doc);doc.filters=null;
        return doc;
    }
    Cad finish(java.util.function.ToDoubleFunction<String> metrics)throws IOException{
        Cad doc=this;doc.widthOf=metrics;
        try{
            doc.expand(doc.root,ID,null,null,7,new HashSet<Block>());
            doc.root=null;doc.current=null;
            doc.pages.prepare(doc,metrics);
            doc.checkMemory();
        }catch(Limit ex){
            TreeSet<String> names=new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
            for(Layer l:layers.values())names.add(l.name);
            ex.choices=new ArrayList<>(names);throw ex;
        }
        doc.blocks.clear();doc.root=doc.current=null;doc.widthOf=null;
        if(doc.items.isEmpty()&&doc.pages.layouts.isEmpty()&&selected!=null){
            Limit ex=new Limit();ex.choices=new ArrayList<>();
            for(Layer l:layers.values())ex.choices.add(l.name);
            throw ex;
        }
        if(doc.items.isEmpty()&&doc.xrefs.isEmpty()&&doc.pages.layouts.isEmpty())throw new IOException(doc.paper>0?"표시할 수 있는 모형 또는 배치를 찾지 못했어요.":"표시할 수 있는 모형 공간 객체를 찾지 못했어요.");
        doc.index=new Index(doc.items.toArray(new Item[0]),0,doc.items.size());
        if(doc.items.isEmpty()){doc.index.add(-1,-1);doc.index.add(1,1);}
        return doc;
    }
}

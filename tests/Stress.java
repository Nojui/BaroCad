package kr.field.viewer;
import java.nio.charset.*;
import java.io.*;
import java.util.*;
public final class Stress {
 public static void main(String[] args)throws Exception {
    File f=File.createTempFile("hundred-k-",".dxf");
    try(PrintWriter w=new PrintWriter(new OutputStreamWriter(new FileOutputStream(f),Charset.forName("MS949")))){
      w.println("0\nSECTION\n2\nHEADER\n9\n$ACADVER\n1\nAC1015\n9\n$DWGCODEPAGE\n3\nANSI_949\n0\nENDSEC\n0\nSECTION\n2\nENTITIES");
      for(int n=0;n<100000;n++){
         int x=(n%500)*10,y=(n/500)*10;
         w.println("0\nLINE\n8\n전등배선\n10\n"+x+"\n20\n"+y+"\n11\n"+(x+6)+"\n21\n"+(y+4));
      }
      w.println("0\nMTEXT\n8\n도면\n10\n40\n20\n20\n40\n1.5\n1\n{\\fHY울릉도M|b0|i0;전등 분전반 L-03\\P기계실}");w.println("0\nENDSEC\n0\nEOF");
    }
    long start=System.nanoTime();
    Cad doc=Cad.read(f);long elapsed=System.nanoTime()-start;f.delete();
    if(doc.items.size()!=100002||!doc.texts.get(0).text.equals("전등 분전반 L-03")||!doc.texts.get(1).text.equals("기계실"))throw new AssertionError("Korean MTEXT");
    List<Cad.Item> v=new ArrayList<>();ArrayList<Cad.Item> pick=new ArrayList<>();
    Random rng=new Random(12);
    for(int i=0;i<70;i++){
        int x=rng.nextInt(4700),y=rng.nextInt(1800);
        v.clear();pick.clear();
        for(Cad.Item it:doc.items)if(it.overlaps(x,y,x+150,y+110))v.add(it);
        doc.index.query(pick,x,y,x+150,y+110,0);
        if(!new HashSet<>(v).equals(new HashSet<>(pick)))throw new AssertionError("Viewport");
    }
    doc.layer("전등배선").on=false;pick.clear();doc.index.query(pick,-10,-10,5000,2000,0);
    if(pick.size()!=2)throw new AssertionError("Layer");
    System.out.println("OK 100002 marks including Korean MTEXT, 70 windows and layer filtering, parse and index "+(elapsed/1000000)+"ms (host JVM)");
 }
}

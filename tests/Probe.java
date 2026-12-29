package kr.field.viewer;
import java.io.*;
import java.util.*;
public class Probe {
 public static void main(String[] args)throws Exception{
  for(String s:args){
   long tm=System.nanoTime();
   Cad c=Cad.read(new File(s));Cad.Box b=c.extents();int k=0;
   for(Cad.Item o:c.texts)if(o.text.equals("전등 분전반 L-03"))k++;
   System.out.printf(Locale.ROOT,"%s %s %d marks %d labels (%d verified) %d layers [%.1f %.1f %.1f %.1f] %s %s %d ms%n",s,c.encoding,c.items.size(),c.texts.size(),k,c.layers.size(),b.l,b.b,b.r,b.t,c.omissions,c.xrefs,(System.nanoTime()-tm)/1000000);
   if((s.endsWith("check.dxf")||s.endsWith("HangulCheck.dxf"))&&k!=6)throw new AssertionError("Korean text");
   if(s.endsWith("demo.dxf")&&k!=1)throw new AssertionError("sample");
  }
 }
}

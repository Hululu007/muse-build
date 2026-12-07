import androidx.media3.exoplayer.hls.playlist.HlsAdsParser;
import java.nio.file.*; import java.util.*;
// usage: Runner <list file: path<TAB>url per line>  -> per item: kept segs/dur, cut segs/dur, md5 of output
public class Runner {
  static double[] stat(String m){ double d=0; int n=0; double p=0; for(String l: m.split("\\r?\\n")){ l=l.trim(); if(l.startsWith("#EXTINF")){ try{p=Double.parseDouble(l.substring(8).split(",")[0]);}catch(Exception e){p=0;} } else if(!l.isEmpty()&&!l.startsWith("#")){ d+=p; n++; p=0; } } return new double[]{n,d}; }
  public static void main(String[] a) throws Exception {
    for(String line: Files.readAllLines(Paths.get(a[0]))){
      if(line.isBlank()) continue; String[] p=line.split("\t"); String m=new String(Files.readAllBytes(Paths.get(p[0])),"UTF-8"); String url=p.length>1?p[1]:null;
      com.github.catvod.crawler.DebugLogStore.last="";String out=HlsAdsParser.process(m,url);String st=com.github.catvod.crawler.DebugLogStore.last; double[] s0=stat(m), s1=stat(out);
      java.security.MessageDigest md=java.security.MessageDigest.getInstance("MD5"); String h=String.format("%032x",new java.math.BigInteger(1,md.digest(out.getBytes("UTF-8")))).substring(0,10);
      System.out.printf("%s\tsegs %d->%d\tdur %.1f->%.1f\tcut %.1f\t%s\t%s%n", Paths.get(p[0]).getParent().getFileName()+"/"+Paths.get(p[0]).getFileName(), (int)s0[0],(int)s1[0], s0[1],s1[1], s0[1]-s1[1], st, h);
    }
  }
}

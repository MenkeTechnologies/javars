import java.io.*;
import java.util.*;
public class T { 
  static void f(int x) throws IOException { if (x > 0) throw new FileNotFoundException("missing.txt"); throw new IOException("io", new RuntimeException("root")); }
  public static void main(String[] a) { for (int i = 0; i < 2; i++) try { f(i); } catch (FileNotFoundException e) { System.out.println("fnf " + e.getMessage()); } catch (IOException e) { System.out.println(e + " / " + e.getCause()); }
    try { throw new UncheckedIOException(new IOException("z")); } catch (UncheckedIOException e) { System.out.println(e.getMessage() + e.getCause().getMessage()); }
    try { throw new CloneNotSupportedException("c"); } catch (Exception e) { System.out.println(e); }
    try { throw new InterruptedException(); } catch (InterruptedException e) { System.out.println(e); } } }

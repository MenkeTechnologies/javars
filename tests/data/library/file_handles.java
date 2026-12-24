import java.io.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
public class T { public static void main(String[] a) throws Exception {
  Path p = Files.createTempFile("t", ".txt"); Files.write(p, List.of("one", "two", "three")); System.out.println(Files.readAllLines(p)); System.out.println(Files.readString(p).length());
  try (BufferedReader br = new BufferedReader(new FileReader(p.toFile()))) { String s; while ((s = br.readLine()) != null) System.out.println("> " + s); }
  try (PrintWriter w = new PrintWriter(new FileWriter(p.toString(), true))) { w.println("four"); w.printf("%d%n", 5); }
  try (Scanner sc = new Scanner(p.toFile())) { int n = 0; while (sc.hasNextLine()) { sc.nextLine(); n++; } System.out.println(n); }
  try (var st = Files.lines(p)) { System.out.println(st.filter(x -> x.length() > 3).count()); }
  File f = p.toFile(); System.out.println(f.exists() + " " + f.length() + " " + f.isDirectory()); System.out.println(f.delete() + " " + Files.exists(p));
  try { new FileReader("/nonexistent/x"); } catch (FileNotFoundException e) { System.out.println(e.getMessage()); }
  try { Files.readString(Path.of("/nonexistent/x")); } catch (NoSuchFileException e) { System.out.println(e.getMessage()); }
  Path q = Paths.get("/a/b", "c.txt"); System.out.println(q.getFileName() + " " + q.getParent() + " " + q);
}}

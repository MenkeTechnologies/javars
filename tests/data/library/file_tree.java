import java.io.*; import java.nio.file.*; import java.nio.charset.StandardCharsets; import java.util.*; import java.util.stream.*;
public class T {
  public static void main(String[] a) throws Exception {
    File f = File.createTempFile("jvx", ".txt"); f.deleteOnExit();
    try (BufferedWriter w = new BufferedWriter(new FileWriter(f))) { w.write("alpha 1"); w.newLine(); w.write("beta 2\ngamma 3\n"); }
    try (BufferedReader r = new BufferedReader(new FileReader(f))) { String l; int n = 0; while ((l = r.readLine()) != null) System.out.println(++n + ":" + l); }
    try (Scanner s = new Scanner(f)) { int t = 0; while (s.hasNext()) { s.next(); t += s.nextInt(); } System.out.println(t); }
    try (PrintWriter p = new PrintWriter(new FileWriter(f, true))) { p.printf("%s-%d%n", "delta", 4); p.println(true); }
    System.out.println(Files.readAllLines(f.toPath()).size() + " " + f.length() + " " + f.exists() + " " + f.isFile() + " " + f.getName().endsWith(".txt"));
    try (PrintWriter p = new PrintWriter(f)) { p.print("over"); } System.out.println(Files.readString(f.toPath()));
    try { new FileReader("/no/such"); } catch (FileNotFoundException e) { System.out.println(e.getMessage()); }
    try { new Scanner(new File("/no/such")); } catch (FileNotFoundException e) { System.out.println(e); }
    try { Files.readAllLines(Path.of("/no/such")); } catch (NoSuchFileException e) { System.out.println(e); } catch (IOException e) { System.out.println("io " + e); }
    Path d = Files.createTempDirectory("jd"); Path x = d.resolve("sub/x.csv"); Files.createDirectories(x.getParent()); Files.write(x, List.of("a,1", "b,2", "c,3")); 
    try (Stream<String> ls = Files.lines(x)) { System.out.println(ls.map(s -> s.split(",")).collect(Collectors.toMap(p -> p[0], p -> Integer.parseInt(p[1])))); }
    Files.writeString(x, "d,4\n", StandardOpenOption.APPEND); System.out.println(Files.readString(x, StandardCharsets.UTF_8).length());
    try (Stream<Path> w = Files.walk(d)) { System.out.println(w.map(p -> d.relativize(p).toString()).sorted().collect(Collectors.toList())); }
    Path y = d.resolve("y.csv"); Files.copy(x, y); try { Files.copy(x, y); } catch (FileAlreadyExistsException e) { System.out.println("exists"); } Files.copy(x, y, StandardCopyOption.REPLACE_EXISTING); Files.move(y, d.resolve("z.csv")); System.out.println(Files.exists(y) + " " + Files.size(d.resolve("z.csv")));
    try { Files.delete(d); } catch (DirectoryNotEmptyException e) { System.out.println("not empty"); }
    try (Stream<Path> w = Files.walk(d)) { w.sorted(Comparator.reverseOrder()).forEach(p -> { try { Files.delete(p); } catch (IOException e) { throw new UncheckedIOException(e); } }); } System.out.println(Files.exists(d));
    Path p = Paths.get("/a/b/../c/./d.tar.gz"); System.out.println(p.normalize() + " " + p.getFileName() + " " + p.getParent() + " " + p.getNameCount() + " " + p.getRoot() + " " + p.resolveSibling("q") + " " + Path.of("/a/b").relativize(Path.of("/a/c/d")) + " " + p.startsWith("/a") + " " + p.endsWith("d.tar.gz"));
    for (Path q : Path.of("x/y/z")) System.out.print(q + ";"); System.out.println(new File("a/b", "c.txt").getPath() + " " + new File("a/b/").getParent() + " " + new File("x.y").getParentFile());
    
  }
}

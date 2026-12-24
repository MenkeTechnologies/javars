// java.nio.file and java.io.File, over the `file$…` operations of `Native$`.
// `IO$` opens the host's readers and writers for the java.io constructors that
// name a file.

package java.io;

class IO$ {
  static FileNotFoundException missing(Object f, IOException e) {
    String why = e instanceof AccessDeniedException ? "Permission denied"
      : e instanceof NoSuchFileException ? "No such file or directory"
      : Native$.file$isDirectory(f.toString()) ? "Is a directory" : e.getMessage();
    return new FileNotFoundException(f + " (" + why + ")");
  }
  /** What `new FileReader(f)` reads. */
  static Object reader(Object f) throws FileNotFoundException {
    if (Native$.file$isDirectory(f.toString())) throw new FileNotFoundException(f + " (Is a directory)");
    try { return Native$.file$reader(f.toString()); } catch (IOException e) { throw missing(f, e); }
  }
  /** What `new FileWriter(f, append)` writes. */
  static Object writer(Object f, boolean append) throws FileNotFoundException {
    try { return Native$.file$writer(f.toString(), append); } catch (IOException e) { throw missing(f, e); }
  }
  /** What `new Scanner(f)` scans: a Path reports a missing file its own way. */
  static Object scanned(Object f) throws IOException {
    return f instanceof Path ? Native$.file$reader(f.toString()) : reader(f);
  }
}

class File implements Comparable<File> {
  public static final String separator = "/";
  public static final char separatorChar = '/';
  public static final String pathSeparator = ":";
  final String path;
  public File(String path) { this.path = Path$.clean(path); }
  public File(String parent, String child) { this.path = parent == null ? Path$.clean(child) : join$(Path$.clean(parent), Path$.clean(child)); }
  public File(File parent, String child) { this(parent == null ? null : parent.path, child); }
  static String join$(String a, String b) {
    if (a.isEmpty()) return b.startsWith("/") ? b : "/" + b;
    if (b.isEmpty()) return a;
    return a.equals("/") ? (b.startsWith("/") ? b : a + b) : b.startsWith("/") ? a + b : a + "/" + b;
  }
  static File createTempFile(String prefix, String suffix) throws IOException { return Files.createTempFile(prefix, suffix).toFile(); }
  public String getName() { return path.substring(path.lastIndexOf('/') + 1); }
  public String getPath() { return path; }
  public String getParent() {
    int at = path.lastIndexOf('/');
    return at < 0 || path.equals("/") ? null : at == 0 ? "/" : path.substring(0, at);
  }
  public File getParentFile() { String p = getParent(); return p == null ? null : new File(p); }
  public boolean isAbsolute() { return path.startsWith("/"); }
  public String getAbsolutePath() { return isAbsolute() ? path : path.isEmpty() ? Native$.file$cwd("") : Native$.file$cwd("") + "/" + path; }
  public File getAbsoluteFile() { return new File(getAbsolutePath()); }
  public String getCanonicalPath() throws IOException {
    String p = Path.of(getAbsolutePath()).normalize().toString();
    return Native$.file$exists(p) ? Native$.file$real(p) : p;
  }
  public File getCanonicalFile() throws IOException { return new File(getCanonicalPath()); }
  public boolean exists() { return Native$.file$exists(path); }
  public boolean isDirectory() { return Native$.file$isDirectory(path); }
  public boolean isFile() { return Native$.file$isFile(path); }
  public boolean isHidden() { return getName().startsWith("."); }
  public boolean canRead() { return Native$.file$access(path, 4); }
  public boolean canWrite() { return Native$.file$access(path, 2); }
  public boolean canExecute() { return Native$.file$access(path, 1); }
  public long length() { try { return Native$.file$size(path); } catch (IOException e) { return 0L; } }
  public long lastModified() { try { return Native$.file$modified(path); } catch (IOException e) { return 0L; } }
  public boolean createNewFile() throws IOException {
    try { Native$.file$create(path); return true; }
    catch (FileAlreadyExistsException e) { return false; }
    catch (NoSuchFileException e) { throw new IOException("No such file or directory"); }
    catch (AccessDeniedException e) { throw new IOException("Permission denied"); }
  }
  public boolean delete() { try { Native$.file$delete(path); return true; } catch (IOException e) { return false; } }
  public void deleteOnExit() { Native$.file$deleteAtExit(path); }
  public boolean mkdir() { try { Native$.file$mkdir(path); return true; } catch (IOException e) { return false; } }
  public boolean mkdirs() { if (exists()) return false; try { Native$.file$mkdirs(path); return true; } catch (IOException e) { return false; } }
  public boolean renameTo(File to) { try { Native$.file$move(path, to.path); return true; } catch (IOException e) { return false; } }
  public String[] list() {
    try {
      Object[] names = Native$.file$list(path);
      String[] out = new String[names.length];
      for (int i = 0; i < out.length; i++) out[i] = (String) names[i];
      return out;
    } catch (IOException e) { return null; }
  }
  public File[] listFiles() { return listFiles(f -> true); }
  public File[] listFiles(FileFilter keep) {
    String[] names = list();
    if (names == null) return null;
    ArrayList<File> out = new ArrayList<>();
    for (String n : names) { File f = new File(this, n); if (keep.accept(f)) out.add(f); }
    return out.toArray(new File[0]);
  }
  public Path toPath() { return Path.of(path); }
  public int compareTo(File f) { return path.compareTo(f.path); }
  public boolean equals(Object o) { return o instanceof File f && f.path.equals(path); }
  public int hashCode() { return path.hashCode() ^ 1234321; }
  public String toString() { return path; }
}

interface FileFilter { boolean accept(File f); }

package java.nio.file;

interface OpenOption { }
interface CopyOption { }
enum StandardOpenOption implements OpenOption { READ, WRITE, APPEND, TRUNCATE_EXISTING, CREATE, CREATE_NEW, DELETE_ON_CLOSE, SPARSE, SYNC, DSYNC }
enum StandardCopyOption implements CopyOption { REPLACE_EXISTING, COPY_ATTRIBUTES, ATOMIC_MOVE }
enum LinkOption implements OpenOption, CopyOption { NOFOLLOW_LINKS }
enum FileVisitOption { FOLLOW_LINKS }
enum FileVisitResult { CONTINUE, TERMINATE, SKIP_SUBTREE, SKIP_SIBLINGS }

class Path$ {
  /** `p` without doubled or trailing slashes. */
  static String clean(String p) {
    StringBuilder out = new StringBuilder();
    for (int i = 0; i < p.length(); i++) {
      char c = p.charAt(i);
      if (c != '/' || out.length() == 0 || out.charAt(out.length() - 1) != '/') out.append(c);
    }
    if (out.length() > 1 && out.charAt(out.length() - 1) == '/') out.setLength(out.length() - 1);
    return out.toString();
  }
}

class Path implements Comparable<Path>, Iterable<Path> {
  final String text;
  final String[] names;
  Path(String text) {
    this.text = text;
    String rest = text.startsWith("/") ? text.substring(1) : text;
    names = text.equals("/") ? new String[0] : rest.split("/", -1);
  }
  static Path of(String first, String... more) {
    StringBuilder all = new StringBuilder(first);
    for (String m : more) {
      if (m.isEmpty()) continue;
      if (all.length() > 0) all.append('/');
      all.append(m);
    }
    if (all.indexOf("\0") >= 0) throw new InvalidPathException(all.toString(), "Nul character not allowed");
    return new Path(Path$.clean(all.toString()));
  }
  public boolean isAbsolute() { return text.startsWith("/"); }
  public Path getRoot() { return isAbsolute() ? new Path("/") : null; }
  public Path getFileName() { return names.length == 0 ? null : new Path(names[names.length - 1]); }
  public Path getParent() {
    int at = text.lastIndexOf('/');
    return at < 0 || names.length == 0 ? null : new Path(at == 0 ? "/" : text.substring(0, at));
  }
  public int getNameCount() { return names.length; }
  public Path getName(int i) { if (i < 0 || i >= names.length) throw new IllegalArgumentException(); return new Path(names[i]); }
  public Path subpath(int from, int to) {
    if (from < 0 || to > names.length || from >= to) throw new IllegalArgumentException();
    return new Path(String.join("/", Arrays.copyOfRange(names, from, to)));
  }
  public Path resolve(Path p) { return p.isAbsolute() || text.isEmpty() ? p : p.text.isEmpty() ? this : new Path(text.equals("/") ? "/" + p.text : text + "/" + p.text); }
  public Path resolve(String p) { return resolve(of(p)); }
  public Path resolveSibling(Path p) { Path up = getParent(); return up == null ? p : up.resolve(p); }
  public Path resolveSibling(String p) { return resolveSibling(of(p)); }
  public Path normalize() {
    ArrayList<String> out = new ArrayList<>();
    for (String n : names) {
      if (n.equals(".") || n.isEmpty()) continue;
      boolean up = !out.isEmpty() && !out.get(out.size() - 1).equals("..");
      if (!n.equals("..")) out.add(n);
      else if (up) out.remove(out.size() - 1);
      else if (!isAbsolute()) out.add(n);
    }
    return new Path((isAbsolute() ? "/" : "") + String.join("/", out));
  }
  public Path relativize(Path to) {
    if (isAbsolute() != to.isAbsolute()) throw new IllegalArgumentException("'other' is different type of Path");
    if (text.isEmpty()) return to;
    int same = 0;
    while (same < names.length && same < to.names.length && names[same].equals(to.names[same])) same++;
    ArrayList<String> out = new ArrayList<>();
    for (int i = same; i < names.length; i++) out.add("..");
    for (int i = same; i < to.names.length; i++) out.add(to.names[i]);
    return new Path(String.join("/", out));
  }
  public Path toAbsolutePath() { return isAbsolute() ? this : new Path(Native$.file$cwd("")).resolve(this); }
  public Path toRealPath(LinkOption... o) throws IOException { return new Path(Native$.file$real(text)); }
  public File toFile() { return new File(text); }
  public boolean startsWith(Path p) {
    if (p.isAbsolute() != isAbsolute() || p.names.length > names.length) return false;
    for (int i = 0; i < p.names.length; i++) if (!names[i].equals(p.names[i])) return false;
    return true;
  }
  public boolean startsWith(String p) { return startsWith(of(p)); }
  public boolean endsWith(Path p) {
    int skip = names.length - p.names.length;
    if (skip < 0 || p.isAbsolute() && (skip > 0 || !isAbsolute())) return false;
    for (int i = 0; i < p.names.length; i++) if (!names[skip + i].equals(p.names[i])) return false;
    return true;
  }
  public boolean endsWith(String p) { return endsWith(of(p)); }
  public Iterator<Path> iterator() {
    ArrayList<Path> out = new ArrayList<>();
    for (String n : names) out.add(new Path(n));
    return out.iterator();
  }
  public int compareTo(Path p) { return text.compareTo(p.text); }
  public boolean equals(Object o) { return o instanceof Path p && p.text.equals(text); }
  public int hashCode() { return text.hashCode(); }
  public String toString() { return text; }
}

class Paths {
  static Path get(String first, String... more) { return Path.of(first, more); }
}

interface FileVisitor<T> {
  FileVisitResult preVisitDirectory(T dir, BasicFileAttributes a) throws IOException;
  FileVisitResult visitFile(T file, BasicFileAttributes a) throws IOException;
  FileVisitResult visitFileFailed(T file, IOException e) throws IOException;
  FileVisitResult postVisitDirectory(T dir, IOException e) throws IOException;
}

class SimpleFileVisitor<T> implements FileVisitor<T> {
  public SimpleFileVisitor() { }
  public FileVisitResult preVisitDirectory(T dir, BasicFileAttributes a) throws IOException { return FileVisitResult.CONTINUE; }
  public FileVisitResult visitFile(T file, BasicFileAttributes a) throws IOException { return FileVisitResult.CONTINUE; }
  public FileVisitResult visitFileFailed(T file, IOException e) throws IOException { throw e; }
  public FileVisitResult postVisitDirectory(T dir, IOException e) throws IOException { if (e != null) throw e; return FileVisitResult.CONTINUE; }
}

class DirectoryStream<T> implements Iterable<T>, AutoCloseable {
  final List<T> entries;
  DirectoryStream(List<T> entries) { this.entries = entries; }
  public Iterator<T> iterator() { return entries.iterator(); }
  public void close() { }
}

class Files {
  static String readString(Path p) throws IOException { return Native$.file$text(p.text); }
  static String readString(Path p, Charset c) throws IOException { return new String(readAllBytes(p), c); }
  static List<String> readAllLines(Path p) throws IOException { return new ArrayList<>(readString(p).lines().toList()); }
  static List<String> readAllLines(Path p, Charset c) throws IOException { return new ArrayList<>(readString(p, c).lines().toList()); }
  static Stream<String> lines(Path p) throws IOException { return readString(p).lines(); }
  static Stream<String> lines(Path p, Charset c) throws IOException { return readString(p, c).lines(); }
  static byte[] readAllBytes(Path p) throws IOException { return Native$.file$bytes(p.text); }

  static boolean has$(OpenOption[] options, OpenOption o) { for (OpenOption x : options) if (x == o) return true; return false; }
  /** Check `options` against the file and answer whether writing appends. */
  static boolean open$(Path p, OpenOption[] options) throws IOException {
    boolean there = Native$.file$exists(p.text);
    if (has$(options, StandardOpenOption.CREATE_NEW) && there) throw new FileAlreadyExistsException(p.text);
    boolean create = options.length == 0 || has$(options, StandardOpenOption.CREATE) || has$(options, StandardOpenOption.CREATE_NEW);
    if (!create && !there) throw new NoSuchFileException(p.text);
    return has$(options, StandardOpenOption.APPEND);
  }
  static Path writeString(Path p, CharSequence s, OpenOption... options) throws IOException {
    boolean append = open$(p, options);
    Native$.file$write(p.text, s.toString(), append);
    return p;
  }
  static Path writeString(Path p, CharSequence s, Charset c, OpenOption... options) throws IOException { return write(p, s.toString().getBytes(c), options); }
  static Path write(Path p, byte[] data, OpenOption... options) throws IOException {
    boolean append = open$(p, options);
    Native$.file$write(p.text, data, append);
    return p;
  }
  static Path write(Path p, Iterable<? extends CharSequence> lines, OpenOption... options) throws IOException {
    StringBuilder all = new StringBuilder();
    for (Object line : lines) all.append(line).append('\n');
    return writeString(p, all, options);
  }
  static Path write(Path p, Iterable<? extends CharSequence> lines, Charset c, OpenOption... options) throws IOException { return write(p, lines, options); }
  static BufferedReader newBufferedReader(Path p) throws IOException { return new BufferedReader(Native$.file$reader(p.text)); }
  static BufferedReader newBufferedReader(Path p, Charset c) throws IOException { return newBufferedReader(p); }
  static BufferedWriter newBufferedWriter(Path p, OpenOption... options) throws IOException {
    boolean append = open$(p, options);
    return new BufferedWriter(Native$.file$writer(p.text, append));
  }
  static BufferedWriter newBufferedWriter(Path p, Charset c, OpenOption... options) throws IOException { return newBufferedWriter(p, options); }

  static boolean exists(Path p, LinkOption... o) { return Native$.file$exists(p.text); }
  static boolean notExists(Path p, LinkOption... o) { return !Native$.file$exists(p.text); }
  static boolean isDirectory(Path p, LinkOption... o) { return Native$.file$isDirectory(p.text); }
  static boolean isRegularFile(Path p, LinkOption... o) { return Native$.file$isFile(p.text); }
  static boolean isSymbolicLink(Path p) { return Native$.file$isLink(p.text); }
  static boolean isHidden(Path p) { return p.getFileName().text.startsWith("."); }
  static boolean isReadable(Path p) { return Native$.file$access(p.text, 4); }
  static boolean isWritable(Path p) { return Native$.file$access(p.text, 2); }
  static boolean isExecutable(Path p) { return Native$.file$access(p.text, 1); }
  static boolean isSameFile(Path a, Path b) throws IOException { return a.equals(b) || a.toRealPath().equals(b.toRealPath()); }
  static long size(Path p) throws IOException { return Native$.file$size(p.text); }
  static FileTime getLastModifiedTime(Path p, LinkOption... o) throws IOException { return FileTime.fromMillis(Native$.file$modified(p.text)); }
  static long mismatch(Path a, Path b) throws IOException { return Arrays.mismatch(readAllBytes(a), readAllBytes(b)); }

  static Path createFile(Path p) throws IOException { Native$.file$create(p.text); return p; }
  static Path createDirectory(Path p) throws IOException { Native$.file$mkdir(p.text); return p; }
  static Path createDirectories(Path p) throws IOException {
    if (Native$.file$exists(p.text) && !Native$.file$isDirectory(p.text)) throw new FileAlreadyExistsException(p.text);
    Native$.file$mkdirs(p.text);
    return p;
  }
  static String temp$(Path dir, String prefix, String suffix) {
    byte[] b = Native$.randomBytes(8);
    long n = 0L;
    for (byte x : b) n = n << 8 | x & 0xFF;
    return dir.resolve((prefix == null ? "" : prefix) + Long.toUnsignedString(n) + suffix).text;
  }
  static Path createTempFile(String prefix, String suffix) throws IOException { return createTempFile(Path.of(Native$.file$tmp("")), prefix, suffix); }
  static Path createTempFile(Path dir, String prefix, String suffix) throws IOException { return createFile(Path.of(temp$(dir, prefix, suffix == null ? ".tmp" : suffix))); }
  static Path createTempDirectory(String prefix) throws IOException { return createTempDirectory(Path.of(Native$.file$tmp("")), prefix); }
  static Path createTempDirectory(Path dir, String prefix) throws IOException { return createDirectory(Path.of(temp$(dir, prefix, ""))); }
  static void delete(Path p) throws IOException { Native$.file$delete(p.text); }
  static boolean deleteIfExists(Path p) throws IOException { try { delete(p); return true; } catch (NoSuchFileException e) { return false; } }
  static void replace$(Path to, CopyOption[] options) throws IOException {
    if (!Native$.file$exists(to.text)) return;
    for (CopyOption o : options) if (o == StandardCopyOption.REPLACE_EXISTING) { Native$.file$delete(to.text); return; }
    throw new FileAlreadyExistsException(to.text);
  }
  static Path copy(Path from, Path to, CopyOption... options) throws IOException {
    if (!Native$.file$exists(from.text)) throw new NoSuchFileException(from.text);
    replace$(to, options);
    if (Native$.file$isDirectory(from.text)) Native$.file$mkdir(to.text); else Native$.file$copy(from.text, to.text);
    return to;
  }
  static Path move(Path from, Path to, CopyOption... options) throws IOException {
    if (!Native$.file$exists(from.text)) throw new NoSuchFileException(from.text);
    boolean atomic = false;
    for (CopyOption o : options) atomic = atomic || o == StandardCopyOption.ATOMIC_MOVE;
    if (!atomic) replace$(to, options);
    Native$.file$move(from.text, to.text);
    return to;
  }

  static List<Path> entries$(Path dir) throws IOException {
    if (Native$.file$exists(dir.text) && !Native$.file$isDirectory(dir.text)) throw new NotDirectoryException(dir.text);
    List<Path> out = new ArrayList<>();
    for (Object n : Native$.file$list(dir.text)) out.add(dir.resolve((String) n));
    return out;
  }
  static Stream<Path> list(Path dir) throws IOException { return entries$(dir).stream(); }
  static DirectoryStream<Path> newDirectoryStream(Path dir) throws IOException { return new DirectoryStream<>(entries$(dir)); }
  static void walk$(Path p, int depth, List<Path> out) throws IOException {
    if (!Native$.file$exists(p.text) && !Native$.file$isLink(p.text)) throw new NoSuchFileException(p.text);
    out.add(p);
    if (depth > 0 && Native$.file$isDirectory(p.text) && !Native$.file$isLink(p.text)) for (Path e : entries$(p)) walk$(e, depth - 1, out);
  }
  static Stream<Path> walk(Path p, FileVisitOption... o) throws IOException { return walk(p, Integer.MAX_VALUE, o); }
  static Stream<Path> walk(Path p, int depth, FileVisitOption... o) throws IOException { List<Path> out = new ArrayList<>(); walk$(p, depth, out); return out.stream(); }
  static Stream<Path> find(Path p, int depth, BiPredicate<Path, BasicFileAttributes> keep, FileVisitOption... o) throws IOException {
    List<Path> out = new ArrayList<>();
    List<Path> all = new ArrayList<>();
    walk$(p, depth, all);
    for (Path x : all) if (keep.test(x, new BasicFileAttributes(x))) out.add(x);
    return out.stream();
  }
  static Path walkFileTree(Path p, FileVisitor<? super Path> v) throws IOException { visit$(p, v); return p; }
  static FileVisitResult visit$(Path p, FileVisitor<Path> v) throws IOException {
    if (!Native$.file$exists(p.text)) return v.visitFileFailed(p, new NoSuchFileException(p.text));
    BasicFileAttributes a = new BasicFileAttributes(p);
    if (!a.isDirectory()) return v.visitFile(p, a);
    FileVisitResult r = v.preVisitDirectory(p, a);
    if (r == FileVisitResult.SKIP_SUBTREE) return FileVisitResult.CONTINUE;
    if (r != FileVisitResult.CONTINUE) return r;
    for (Path e : entries$(p)) {
      r = visit$(e, v);
      if (r == FileVisitResult.TERMINATE) return r;
      if (r == FileVisitResult.SKIP_SIBLINGS) break;
    }
    return v.postVisitDirectory(p, null);
  }
  static BasicFileAttributes readAttributes(Path p, Class<?> type, LinkOption... o) throws IOException { Native$.file$size(p.text); return new BasicFileAttributes(p); }
}

package java.nio.file.attribute;

class BasicFileAttributes {
  final Path path;
  BasicFileAttributes(Path p) { path = p; }
  public boolean isDirectory() { return Native$.file$isDirectory(path.text); }
  public boolean isRegularFile() { return Native$.file$isFile(path.text); }
  public boolean isSymbolicLink() { return Native$.file$isLink(path.text); }
  public long size() { return Native$.file$size(path.text); }
  public FileTime lastModifiedTime() { return FileTime.fromMillis(Native$.file$modified(path.text)); }
}

class FileTime implements Comparable<FileTime> {
  final long millis;
  FileTime(long n) { millis = n; }
  static FileTime fromMillis(long n) { return new FileTime(n); }
  public long toMillis() { return millis; }
  public int compareTo(FileTime t) { return Long.compare(millis, t.millis); }
  public boolean equals(Object o) { return o instanceof FileTime t && t.millis == millis; }
  public int hashCode() { return Long.hashCode(millis); }
}

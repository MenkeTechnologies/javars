// The byte streams of java.io. A program reaches them by naming a stream over a
// file or an array, or by extending one (see `STREAMS` in mod.rs); one that only
// wraps `System.in` or `System.out` keeps the host's console streams.
//
// Every stream that ends in a file or an array holds the host's sink number, so
// the host's text writers (PrintStream, PrintWriter, OutputStreamWriter) can
// write to it directly.

package java.io;

abstract class InputStream implements AutoCloseable {
  public InputStream() { }
  public abstract int read() throws IOException;
  public int read(byte[] b) throws IOException { return read(b, 0, b.length); }
  public int read(byte[] b, int off, int len) throws IOException {
    Objects.checkFromIndexSize(off, len, b.length);
    if (len == 0) return 0;
    int c = read();
    if (c == -1) return -1;
    b[off] = (byte) c;
    int i = 1;
    for (; i < len; i++) {
      c = read();
      if (c == -1) break;
      b[off + i] = (byte) c;
    }
    return i;
  }
  public byte[] readAllBytes() throws IOException { return readNBytes(Integer.MAX_VALUE); }
  public byte[] readNBytes(int len) throws IOException {
    byte[] out = new byte[Math.min(len, 8192)];
    int n = 0;
    while (n < len) {
      if (n == out.length) out = Arrays.copyOf(out, Math.min(len, n * 2));
      int got = read(out, n, out.length - n);
      if (got < 0) break;
      n += got;
    }
    return Arrays.copyOf(out, n);
  }
  public int readNBytes(byte[] b, int off, int len) throws IOException {
    int n = 0;
    while (n < len) {
      int got = read(b, off + n, len - n);
      if (got < 0) break;
      n += got;
    }
    return n;
  }
  public long skip(long n) throws IOException { return n <= 0 ? 0 : readNBytes((int) n).length; }
  public int available() throws IOException { return 0; }
  public void close() throws IOException { }
  public void mark(int limit) { }
  public void reset() throws IOException { throw new IOException("mark/reset not supported"); }
  public boolean markSupported() { return false; }
  public long transferTo(OutputStream out) throws IOException {
    byte[] all = readAllBytes();
    out.write(all, 0, all.length);
    return all.length;
  }
}

class ByteArrayInputStream extends InputStream {
  final byte[] buf;
  int pos;
  int mark;
  final int count;
  public ByteArrayInputStream(byte[] b) { this(b, 0, b.length); }
  public ByteArrayInputStream(byte[] b, int off, int len) { buf = b; pos = off; mark = off; count = Math.min(off + len, b.length); }
  public int read() { return pos < count ? buf[pos++] & 0xff : -1; }
  public int read(byte[] b, int off, int len) {
    Objects.checkFromIndexSize(off, len, b.length);
    if (pos >= count) return -1;
    int n = Math.min(len, count - pos);
    System.arraycopy(buf, pos, b, off, n);
    pos += n;
    return n;
  }
  public byte[] readAllBytes() { byte[] out = Arrays.copyOfRange(buf, pos, count); pos = count; return out; }
  public long skip(long n) { int k = (int) Math.max(0L, Math.min(n, (long) (count - pos))); pos += k; return k; }
  public int available() { return count - pos; }
  public boolean markSupported() { return true; }
  public void mark(int limit) { mark = pos; }
  public void reset() { pos = mark; }
}

/** A file's bytes, read when it is opened. */
class FileInputStream extends InputStream {
  final ByteArrayInputStream bytes;
  boolean closed;
  public FileInputStream(String f) throws FileNotFoundException { this((Object) f, 0); }
  public FileInputStream(File f) throws FileNotFoundException { this((Object) f, 0); }
  FileInputStream(Object f, int any) throws FileNotFoundException { bytes = new ByteArrayInputStream(content$(f)); }
  static byte[] content$(Object f) throws FileNotFoundException {
    if (Native$.file$isDirectory(f.toString())) throw new FileNotFoundException(f + " (Is a directory)");
    try { return Native$.file$bytes(f.toString()); } catch (IOException e) { throw IO$.missing(f, e); }
  }
  void open$() throws IOException { if (closed) throw new IOException("Stream Closed"); }
  public int read() throws IOException { open$(); return bytes.read(); }
  public int read(byte[] b, int off, int len) throws IOException { open$(); return len == 0 ? 0 : bytes.read(b, off, len); }
  public byte[] readAllBytes() throws IOException { open$(); return bytes.readAllBytes(); }
  public long skip(long n) throws IOException { open$(); return bytes.skip(n); }
  public int available() throws IOException { open$(); return bytes.available(); }
  public void close() { closed = true; }
}

/** `System.in` in a program that names the byte streams. */
class StdIn$ extends InputStream {
  static final StdIn$ ONLY = new StdIn$();
  public int read() throws IOException { return Native$.stream$stdin(); }
  /** A read stops at the end of a line, as a console's does. */
  public int read(byte[] b, int off, int len) throws IOException {
    int n = 0;
    while (n < len) {
      int c = read();
      if (c < 0) return n == 0 ? -1 : n;
      b[off + n++] = (byte) c;
      if (c == '\n') break;
    }
    return n;
  }
}

class FilterInputStream extends InputStream {
  protected InputStream in;
  FilterInputStream(InputStream in) { this.in = in; }
  public int read() throws IOException { return in.read(); }
  public int read(byte[] b, int off, int len) throws IOException { return in.read(b, off, len); }
  public long skip(long n) throws IOException { return in.skip(n); }
  public int available() throws IOException { return in.available(); }
  public void close() throws IOException { in.close(); }
  public boolean markSupported() { return in.markSupported(); }
  public void mark(int limit) { in.mark(limit); }
  public void reset() throws IOException { in.reset(); }
}

class BufferedInputStream extends FilterInputStream {
  /** What was read since `mark`, and how far a `reset` has gone back in it. */
  ArrayList<Integer> marked;
  int at;
  boolean closed;
  public BufferedInputStream(InputStream in) { super(in); }
  public BufferedInputStream(InputStream in, int size) {
    super(in);
    if (size <= 0) throw new IllegalArgumentException("Buffer size <= 0");
  }
  public int read() throws IOException {
    if (closed) throw new IOException("Stream closed");
    if (marked == null) return in.read();
    if (at < marked.size()) return marked.get(at++);
    int c = in.read();
    if (c >= 0) { marked.add(c); at++; }
    return c;
  }
  public int read(byte[] b, int off, int len) throws IOException {
    if (closed) throw new IOException("Stream closed");
    if (marked == null) return in.read(b, off, len);
    int n = 0;
    while (n < len) {
      int c = read();
      if (c < 0) break;
      b[off + n++] = (byte) c;
    }
    return n == 0 && len > 0 ? -1 : n;
  }
  public long skip(long n) throws IOException { return n <= 0 ? 0 : readNBytes((int) n).length; }
  public int available() throws IOException {
    if (closed) throw new IOException("Stream closed");
    return in.available() + (marked == null ? 0 : marked.size() - at);
  }
  public boolean markSupported() { return true; }
  public void mark(int limit) { marked = marked == null ? new ArrayList<>() : new ArrayList<>(marked.subList(at, marked.size())); at = 0; }
  public void reset() throws IOException { if (marked == null) throw new IOException("Resetting to invalid mark"); at = 0; }
  public void close() throws IOException { closed = true; in.close(); }
}

class DataInputStream extends FilterInputStream {
  public DataInputStream(InputStream in) { super(in); }
  int byte$() throws IOException { int c = in.read(); if (c < 0) throw new EOFException(); return c; }
  public void readFully(byte[] b) throws IOException { readFully(b, 0, b.length); }
  public void readFully(byte[] b, int off, int len) throws IOException { if (in.readNBytes(b, off, len) < len) throw new EOFException(); }
  public int skipBytes(int n) throws IOException { return (int) in.skip(n); }
  public boolean readBoolean() throws IOException { return byte$() != 0; }
  public byte readByte() throws IOException { return (byte) byte$(); }
  public int readUnsignedByte() throws IOException { return byte$(); }
  public int readUnsignedShort() throws IOException { return byte$() << 8 | byte$(); }
  public short readShort() throws IOException { return (short) readUnsignedShort(); }
  public char readChar() throws IOException { return (char) readUnsignedShort(); }
  public int readInt() throws IOException { return readUnsignedShort() << 16 | readUnsignedShort(); }
  public long readLong() throws IOException { long high = readInt(); return high << 32 | readInt() & 0xffffffffL; }
  public float readFloat() throws IOException { return Float.intBitsToFloat(readInt()); }
  public double readDouble() throws IOException { return Double.longBitsToDouble(readLong()); }
  public String readUTF() throws IOException {
    int left = readUnsignedShort();
    StringBuilder out = new StringBuilder();
    while (left > 0) {
      int a = byte$();
      if (a < 0x80) { out.append((char) a); left -= 1; }
      else if (a < 0xe0) { int b = byte$(); out.append((char) ((a & 0x1f) << 6 | b & 0x3f)); left -= 2; }
      else { int b = byte$(); int c = byte$(); out.append((char) ((a & 0x0f) << 12 | (b & 0x3f) << 6 | c & 0x3f)); left -= 3; }
    }
    return out.toString();
  }
}

abstract class OutputStream implements AutoCloseable {
  public OutputStream() { }
  public abstract void write(int b) throws IOException;
  public void write(byte[] b) throws IOException { write(b, 0, b.length); }
  public void write(byte[] b, int off, int len) throws IOException {
    Objects.checkFromIndexSize(off, len, b.length);
    for (int i = 0; i < len; i++) write(b[off + i]);
  }
  public void flush() throws IOException { }
  public void close() throws IOException { }
  /** The console stream the bytes end in instead, or null. */
  PrintStream console$() throws IOException { return null; }
  /** The host sink the bytes end in, once what is held here has gone there. */
  int sink$() throws IOException { throw new UnsupportedOperationException("javars: a text writer over " + getClass().getName()); }
}

class ByteArrayOutputStream extends OutputStream {
  final int sink = Native$.stream$array();
  public ByteArrayOutputStream() { }
  public ByteArrayOutputStream(int size) { if (size < 0) throw new IllegalArgumentException("Negative initial size: " + size); }
  public void write(int b) { Native$.stream$write(sink, new byte[] { (byte) b }, 0, 1); }
  public void write(byte[] b, int off, int len) { Objects.checkFromIndexSize(off, len, b.length); Native$.stream$write(sink, b, off, len); }
  public void writeBytes(byte[] b) { write(b, 0, b.length); }
  public void writeTo(OutputStream out) throws IOException { out.write(toByteArray()); }
  public byte[] toByteArray() { return Native$.stream$bytes(sink); }
  public int size() { return Native$.stream$size(sink); }
  public void reset() { Native$.stream$reset(sink); }
  public String toString() { return new String(toByteArray()); }
  public String toString(Charset c) { return new String(toByteArray(), c); }
  int sink$() { return sink; }
}

class FileOutputStream extends OutputStream {
  final int sink;
  public FileOutputStream(String f) throws FileNotFoundException { this((Object) f, false, 0); }
  public FileOutputStream(File f) throws FileNotFoundException { this((Object) f, false, 0); }
  public FileOutputStream(String f, boolean append) throws FileNotFoundException { this((Object) f, append, 0); }
  public FileOutputStream(File f, boolean append) throws FileNotFoundException { this((Object) f, append, 0); }
  FileOutputStream(Object f, boolean append, int any) throws FileNotFoundException {
    try { sink = Native$.file$open(f.toString(), append); } catch (IOException e) { throw IO$.missing(f, e); }
  }
  public void write(int b) throws IOException { Native$.stream$write(sink, new byte[] { (byte) b }, 0, 1); }
  public void write(byte[] b, int off, int len) throws IOException { Objects.checkFromIndexSize(off, len, b.length); Native$.stream$write(sink, b, off, len); }
  public void close() { Native$.stream$close(sink); }
  int sink$() { return sink; }
}

/** `System.out` or `System.err` under a byte stream. */
class StdOut$ extends OutputStream {
  final PrintStream to;
  StdOut$(PrintStream to) { this.to = to; }
  public void write(int b) { to.write(b); }
  public void write(byte[] b, int off, int len) { to.print(new String(b, off, len)); }
  public void flush() { to.flush(); }
  public void close() { to.close(); }
  PrintStream console$() { return to; }
}

class FilterOutputStream extends OutputStream {
  protected OutputStream out;
  public FilterOutputStream(OutputStream out) { this.out = out; }
  public void write(int b) throws IOException { out.write(b); }
  public void flush() throws IOException { out.flush(); }
  public void close() throws IOException { flush(); out.close(); }
  int sink$() throws IOException { flush(); return out.sink$(); }
  PrintStream console$() throws IOException { flush(); return out.console$(); }
}

class BufferedOutputStream extends FilterOutputStream {
  final byte[] buf;
  int count;
  public BufferedOutputStream(OutputStream out) { this(out, 8192); }
  public BufferedOutputStream(OutputStream out, int size) {
    super(out);
    if (size <= 0) throw new IllegalArgumentException("Buffer size <= 0");
    buf = new byte[size];
  }
  void spill$() throws IOException { if (count > 0) { out.write(buf, 0, count); count = 0; } }
  public void write(int b) throws IOException { if (count >= buf.length) spill$(); buf[count++] = (byte) b; }
  public void write(byte[] b, int off, int len) throws IOException {
    if (len >= buf.length) { spill$(); out.write(b, off, len); return; }
    if (len > buf.length - count) spill$();
    System.arraycopy(b, off, buf, count, len);
    count += len;
  }
  public void flush() throws IOException { spill$(); out.flush(); }
}

class DataOutputStream extends FilterOutputStream {
  protected int written;
  public DataOutputStream(OutputStream out) { super(out); }
  public void write(int b) throws IOException { out.write(b); written++; }
  public void write(byte[] b, int off, int len) throws IOException { out.write(b, off, len); written += len; }
  public int size() { return written; }
  void big$(long v, int bytes) throws IOException {
    byte[] b = new byte[bytes];
    for (int i = 0; i < bytes; i++) b[i] = (byte) (v >> 8 * (bytes - 1 - i));
    write(b, 0, bytes);
  }
  public void writeBoolean(boolean v) throws IOException { write(v ? 1 : 0); }
  public void writeByte(int v) throws IOException { write(v); }
  public void writeShort(int v) throws IOException { big$(v, 2); }
  public void writeChar(int v) throws IOException { big$(v, 2); }
  public void writeInt(int v) throws IOException { big$(v, 4); }
  public void writeLong(long v) throws IOException { big$(v, 8); }
  public void writeFloat(float v) throws IOException { big$(Float.floatToIntBits(v), 4); }
  public void writeDouble(double v) throws IOException { big$(Double.doubleToLongBits(v), 8); }
  public void writeBytes(String s) throws IOException { for (int i = 0; i < s.length(); i++) write((byte) s.charAt(i)); }
  public void writeChars(String s) throws IOException { for (int i = 0; i < s.length(); i++) writeChar(s.charAt(i)); }
  public void writeUTF(String s) throws IOException {
    byte[] b = new byte[s.length() * 3];
    int n = 0;
    for (int i = 0; i < s.length(); i++) {
      int c = s.charAt(i);
      if (c >= 1 && c < 0x80) b[n++] = (byte) c;
      else if (c < 0x800) { b[n++] = (byte) (0xc0 | c >> 6); b[n++] = (byte) (0x80 | c & 0x3f); }
      else { b[n++] = (byte) (0xe0 | c >> 12); b[n++] = (byte) (0x80 | c >> 6 & 0x3f); b[n++] = (byte) (0x80 | c & 0x3f); }
    }
    if (n > 65535) throw new UTFDataFormatException("encoded string too long: " + n + " bytes");
    writeShort(n);
    write(b, 0, n);
  }
}

class UTFDataFormatException extends IOException {
  public UTFDataFormatException() { }
  public UTFDataFormatException(String m) { super(m); }
}

/** The rewrites that join these streams to the host's readers and writers. */
class Streams$ {
  static Object reader(InputStream in) throws IOException {
    return in instanceof StdIn$ ? Native$.stream$console() : Native$.stream$reader(in.readAllBytes());
  }
  static Object print(OutputStream out, boolean autoFlush) throws IOException {
    PrintStream console = out.console$();
    return console != null ? console : Native$.stream$print(out.sink$(), autoFlush);
  }
  static Object writer(OutputStream out) throws IOException {
    PrintStream console = out.console$();
    return console != null ? console : Native$.stream$writer(out.sink$());
  }
  static InputStream newInputStream(Path p, OpenOption... o) throws IOException {
    return new ByteArrayInputStream(Native$.file$bytes(p.toString()));
  }
  static OutputStream newOutputStream(Path p, OpenOption... o) throws IOException {
    boolean append = false;
    for (OpenOption x : o) append |= x == StandardOpenOption.APPEND;
    Native$.file$write(p.toString(), new byte[0], append);
    return new FileOutputStream(p.toString(), append);
  }
}

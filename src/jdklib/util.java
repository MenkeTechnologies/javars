// The java.util and java.security classes programs reach for beyond the
// collections: identifiers, encodings, digests, properties, the runtime.

package java.util;

class UUID implements Comparable<UUID> {
  final long high;
  final long low;
  public UUID(long high, long low) { this.high = high; this.low = low; }
  static UUID of$(byte[] b, int version) {
    b[6] = (byte) (b[6] & 0x0f | version << 4);
    b[8] = (byte) (b[8] & 0x3f | 0x80);
    long h = 0L;
    long l = 0L;
    for (int i = 0; i < 8; i++) h = h << 8 | b[i] & 0xff;
    for (int i = 8; i < 16; i++) l = l << 8 | b[i] & 0xff;
    return new UUID(h, l);
  }
  static UUID randomUUID() { return of$(Native$.randomBytes(16), 4); }
  static UUID nameUUIDFromBytes(byte[] name) { return of$(Native$.digest("MD5", name), 3); }
  static UUID fromString(String s) {
    String[] p = s.split("-", -1);
    if (s.length() > 36) throw new IllegalArgumentException("UUID string too large");
    if (p.length != 5) throw new IllegalArgumentException("Invalid UUID string: " + s);
    long[] v = new long[5];
    for (int i = 0; i < 5; i++) v[i] = Long.parseLong(p[i], 16);
    return new UUID((v[0] & 0xffffffffL) << 32 | (v[1] & 0xffffL) << 16 | v[2] & 0xffffL, (v[3] & 0xffffL) << 48 | v[4] & 0xffffffffffffL);
  }
  public long getMostSignificantBits() { return high; }
  public long getLeastSignificantBits() { return low; }
  public int version() { return (int) (high >> 12 & 0x0f); }
  public int variant() { return (int) (low >>> 64 - (low >>> 62) & low >> 63); }
  public int compareTo(UUID o) { int c = Long.compare(high, o.high); return c != 0 ? c : Long.compare(low, o.low); }
  public boolean equals(Object o) { return o instanceof UUID u && u.high == high && u.low == low; }
  public int hashCode() { return Long.hashCode(high ^ low); }
  static String hex$(long v, int digits) { String s = Long.toHexString(v & (1L << digits * 4) - 1L); return "0".repeat(digits - s.length()) + s; }
  public String toString() { return hex$(high >>> 32, 8) + "-" + hex$(high >>> 16, 4) + "-" + hex$(high, 4) + "-" + hex$(low >>> 48, 4) + "-" + hex$(low, 12); }
}

class Base64 {
  static Base64Encoder$ getEncoder() { return new Base64Encoder$(false, true, 0); }
  static Base64Encoder$ getUrlEncoder() { return new Base64Encoder$(true, true, 0); }
  static Base64Encoder$ getMimeEncoder() { return new Base64Encoder$(false, true, 76); }
  static Base64Decoder$ getDecoder() { return new Base64Decoder$(false, false); }
  static Base64Decoder$ getUrlDecoder() { return new Base64Decoder$(true, false); }
  static Base64Decoder$ getMimeDecoder() { return new Base64Decoder$(false, true); }
  static final String PLAIN$ = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
  static final String URL$ = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_";
}

class Base64Encoder$ {
  final boolean url;
  final boolean pad;
  final int line;
  Base64Encoder$(boolean url, boolean pad, int line) { this.url = url; this.pad = pad; this.line = line; }
  public Base64Encoder$ withoutPadding() { return new Base64Encoder$(url, false, line); }
  public String encodeToString(byte[] b) {
    String digits = url ? Base64.URL$ : Base64.PLAIN$;
    StringBuilder out = new StringBuilder();
    int col = 0;
    for (int i = 0; i < b.length; i += 3) {
      if (line > 0 && col == line) { out.append("\r\n"); col = 0; }
      int n = b.length - i;
      int v = (b[i] & 0xff) << 16 | (n > 1 ? (b[i + 1] & 0xff) << 8 : 0) | (n > 2 ? b[i + 2] & 0xff : 0);
      out.append(digits.charAt(v >> 18)).append(digits.charAt(v >> 12 & 63));
      if (n > 1) out.append(digits.charAt(v >> 6 & 63)); else if (pad) out.append('=');
      if (n > 2) out.append(digits.charAt(v & 63)); else if (pad) out.append('=');
      col += 4;
    }
    return out.toString();
  }
  public byte[] encode(byte[] b) { return encodeToString(b).getBytes(); }
}

class Base64Decoder$ {
  final boolean url;
  final boolean lenient;
  Base64Decoder$(boolean url, boolean lenient) { this.url = url; this.lenient = lenient; }
  public byte[] decode(byte[] b) { return decode(new String(b)); }
  public byte[] decode(String s) {
    String digits = url ? Base64.URL$ : Base64.PLAIN$;
    byte[] out = new byte[s.length() * 3 / 4 + 3];
    int n = 0;
    int bits = 0;
    int have = 0;
    int i = 0;
    while (i < s.length()) {
      char c = s.charAt(i++);
      if (c == '=') {
        // Padding: `xx==` or `xxx=`, and nothing after it.
        if (have == 0 || have == 1 || have == 2 && (i >= s.length() || s.charAt(i++) != '=')) throw new IllegalArgumentException("Input byte array has wrong 4-byte ending unit");
        if (i < s.length() && !lenient) throw new IllegalArgumentException("Input byte array has incorrect ending byte at " + i);
        break;
      }
      int v = digits.indexOf(c);
      if (v < 0) {
        if (lenient) continue;
        throw new IllegalArgumentException("Illegal base64 character " + Integer.toString(c, 16));
      }
      bits = bits << 6 | v;
      if (++have == 4) {
        out[n++] = (byte) (bits >> 16);
        out[n++] = (byte) (bits >> 8);
        out[n++] = (byte) bits;
        bits = 0;
        have = 0;
      }
    }
    if (have == 1) throw new IllegalArgumentException("Last unit does not have enough valid bits");
    if (have == 2) out[n++] = (byte) (bits >> 4);
    if (have == 3) { out[n++] = (byte) (bits >> 10); out[n++] = (byte) (bits >> 2); }
    return Arrays.copyOf(out, n);
  }
}

class HexFormat {
  final String delimiter;
  final String prefix;
  final String suffix;
  final boolean upper;
  HexFormat(String d, String p, String s, boolean upper) { delimiter = d; prefix = p; suffix = s; this.upper = upper; }
  static HexFormat of() { return new HexFormat("", "", "", false); }
  static HexFormat ofDelimiter(String d) { return new HexFormat(d, "", "", false); }
  public HexFormat withDelimiter(String d) { return new HexFormat(d, prefix, suffix, upper); }
  public HexFormat withPrefix(String p) { return new HexFormat(delimiter, p, suffix, upper); }
  public HexFormat withSuffix(String s) { return new HexFormat(delimiter, prefix, s, upper); }
  public HexFormat withUpperCase() { return new HexFormat(delimiter, prefix, suffix, true); }
  public HexFormat withLowerCase() { return new HexFormat(delimiter, prefix, suffix, false); }
  String digits$(long v, int n) {
    String s = Long.toHexString(v);
    s = s.length() >= n ? s.substring(s.length() - n) : "0".repeat(n - s.length()) + s;
    return upper ? s.toUpperCase() : s;
  }
  public String toHexDigits(byte v) { return digits$(v, 2); }
  public String toHexDigits(char v) { return digits$(v, 4); }
  public String toHexDigits(short v) { return digits$(v, 4); }
  public String toHexDigits(int v) { return digits$(v, 8); }
  public String toHexDigits(long v) { return digits$(v, 16); }
  public String formatHex(byte[] b) {
    StringBuilder out = new StringBuilder();
    for (int i = 0; i < b.length; i++) out.append(i == 0 ? "" : delimiter).append(prefix).append(digits$(b[i], 2)).append(suffix);
    return out.toString();
  }
  public byte[] parseHex(CharSequence text) {
    String s = text.toString();
    if (s.isEmpty()) return new byte[0];
    int unit = prefix.length() + 2 + suffix.length();
    if ((s.length() + delimiter.length()) % (unit + delimiter.length()) != 0)
      throw new IllegalArgumentException(delimiter.isEmpty() && unit == 2 ? "string is incorrect length: " + s.length() : "found: " + s.length() + " characters, expected a multiple of " + (unit + delimiter.length()));
    byte[] out = new byte[(s.length() + delimiter.length()) / (unit + delimiter.length())];
    for (int i = 0; i < out.length; i++) {
      int at = i * (unit + delimiter.length()) + prefix.length();
      out[i] = (byte) (fromHexDigit(s.charAt(at)) << 4 | fromHexDigit(s.charAt(at + 1)));
    }
    return out;
  }
  static boolean isHexDigit(int c) { return c < 128 && Character.digit((char) c, 16) >= 0; }
  static int fromHexDigit(int c) {
    if (!isHexDigit(c)) throw new NumberFormatException("not a hexadecimal digit: \"" + (char) c + "\" = " + c);
    return Character.digit((char) c, 16);
  }
  static int fromHexDigits(CharSequence s) { int v = 0; for (int i = 0; i < s.length(); i++) v = v << 4 | fromHexDigit(s.charAt(i)); return v; }
}

class Properties extends HashMap<Object, Object> {
  Properties defaults;
  public Properties() { super(); }
  public Properties(int capacity) { super(); }
  public Properties(Properties defaults) { super(); this.defaults = defaults; }
  public String getProperty(String k) { Object v = get(k); return v instanceof String s ? s : defaults == null ? null : defaults.getProperty(k); }
  public String getProperty(String k, String absent) { String v = getProperty(k); return v == null ? absent : v; }
  public Object setProperty(String k, String v) { return put(k, v); }
  public Set<String> stringPropertyNames() {
    Set<String> out = defaults == null ? new HashSet<>() : new HashSet<>(defaults.stringPropertyNames());
    for (Object k : keySet()) if (k instanceof String s && get(k) instanceof String) out.add(s);
    return Collections.unmodifiableSet(out);
  }
  public Enumeration<Object> propertyNames() { return Collections.enumeration(new ArrayList<Object>(stringPropertyNames())); }
  public void load(Object in) throws IOException {
    StringBuilder text = new StringBuilder();
    BufferedReader r = new BufferedReader(in);
    for (int c = r.read(); c >= 0; c = r.read()) text.append((char) c);
    String line = null;
    for (String raw : text.toString().split("\r\n|\r|\n")) {
      String s = raw.stripLeading();
      if (line == null) {
        if (s.isEmpty() || s.charAt(0) == '#' || s.charAt(0) == '!') continue;
        line = "";
      }
      line += s;
      int slashes = 0;
      while (slashes < line.length() && line.charAt(line.length() - 1 - slashes) == '\\') slashes++;
      if (slashes % 2 == 1) { line = line.substring(0, line.length() - 1); continue; }
      entry$(line);
      line = null;
    }
    if (line != null) entry$(line);
  }
  void entry$(String s) {
    int end = 0;
    while (end < s.length() && " \t\f=:".indexOf(s.charAt(end)) < 0) end += s.charAt(end) == '\\' ? 2 : 1;
    end = Math.min(end, s.length());
    int v = end;
    while (v < s.length() && " \t\f".indexOf(s.charAt(v)) >= 0) v++;
    if (v < s.length() && (s.charAt(v) == '=' || s.charAt(v) == ':')) v++;
    while (v < s.length() && " \t\f".indexOf(s.charAt(v)) >= 0) v++;
    put(plain$(s.substring(0, end)), plain$(s.substring(v)));
  }
  static String plain$(String s) {
    StringBuilder out = new StringBuilder();
    for (int i = 0; i < s.length(); i++) {
      char c = s.charAt(i);
      if (c != '\\' || i + 1 >= s.length()) { out.append(c); continue; }
      c = s.charAt(++i);
      if (c == 'u') {
        if (i + 5 > s.length()) throw new IllegalArgumentException("Malformed \\uxxxx encoding.");
        out.append((char) Integer.parseInt(s.substring(i + 1, i + 5), 16));
        i += 4;
      } else {
        int at = "tnrf".indexOf(c);
        out.append(at < 0 ? c : "\t\n\r\f".charAt(at));
      }
    }
    return out.toString();
  }
  static String quoted$(String s, boolean key) {
    StringBuilder out = new StringBuilder();
    for (int i = 0; i < s.length(); i++) {
      char c = s.charAt(i);
      int at = "\t\n\r\f".indexOf(c);
      if (at >= 0) out.append('\\').append("tnrf".charAt(at));
      else if (c == ' ' ? key || i == 0 : "=:#!\\".indexOf(c) >= 0) out.append('\\').append(c);
      else out.append(c);
    }
    return out.toString();
  }
  public void store(Object to, String comments) throws IOException {
    PrintWriter w = new PrintWriter(to);
    if (comments != null) w.print("#" + comments + "\n");
    w.print("#" + new Date() + "\n");
    for (Map.Entry<Object, Object> e : entrySet()) w.print(quoted$((String) e.getKey(), true) + "=" + quoted$((String) e.getValue(), false) + "\n");
    w.flush();
  }
  public void list(Object to) {
    PrintWriter w = new PrintWriter(to);
    w.println("-- listing properties --");
    for (Map.Entry<Object, Object> e : entrySet()) {
      String v = e.getValue().toString();
      w.println(e.getKey() + "=" + (v.length() > 40 ? v.substring(0, 37) + "..." : v));
    }
    w.flush();
  }
}

class Date implements Comparable<Date> {
  long millis;
  public Date() { this(System.currentTimeMillis()); }
  public Date(long n) { millis = n; }
  static Date from(Instant i) { return new Date(i.toEpochMilli()); }
  public long getTime() { return millis; }
  public void setTime(long n) { millis = n; }
  public Instant toInstant() { return Instant.ofEpochMilli(millis); }
  public boolean before(Date d) { return millis < d.millis; }
  public boolean after(Date d) { return millis > d.millis; }
  public int compareTo(Date d) { return Long.compare(millis, d.millis); }
  public boolean equals(Object o) { return o instanceof Date d && d.millis == millis; }
  public int hashCode() { return Long.hashCode(millis); }
  public String toString() { return DateTimeFormatter.ofPattern("EEE MMM dd HH:mm:ss zzz yyyy").format(toInstant().atZone(ZoneId.systemDefault())); }
}

package java.lang;

class Runtime {
  static final Runtime ONLY$ = new Runtime();
  Runtime() { }
  static Runtime getRuntime() { return ONLY$; }
  public int availableProcessors() { return Native$.cpus(); }
  public long totalMemory() { return Native$.memory("total"); }
  public long freeMemory() { return Native$.memory("free"); }
  public long maxMemory() { return Native$.memory("max"); }
  public void gc() { }
  /** Hooks run once every other thread is done, or `System.exit` is called. */
  public void addShutdownHook(Thread hook) {
    if (hook.started) throw new IllegalArgumentException("Hook already running");
    if (!Native$.hook(hook, () -> hook.body$())) throw new IllegalArgumentException("Hook previously registered");
  }
  public boolean removeShutdownHook(Thread hook) { return Native$.unhook(hook); }
  public void exit(int code) { System.exit(code); }
  public void halt(int code) { System.exit(code); }
}

package java.security;

class MessageDigest {
  final String algorithm;
  byte[] data = new byte[0];
  MessageDigest(String algorithm) { this.algorithm = algorithm; }
  static MessageDigest getInstance(String algorithm) throws NoSuchAlgorithmException {
    if (Native$.digest(algorithm, new byte[0]) == null) throw new NoSuchAlgorithmException(algorithm + " MessageDigest not available");
    return new MessageDigest(algorithm);
  }
  public final String getAlgorithm() { return algorithm; }
  public final int getDigestLength() { byte[] b = Native$.digest(algorithm, new byte[0]); return b.length; }
  public void update(byte b) { update(new byte[] { b }, 0, 1); }
  public void update(byte[] b) { update(b, 0, b.length); }
  public void update(byte[] b, int from, int n) {
    byte[] all = Arrays.copyOf(data, data.length + n);
    System.arraycopy(b, from, all, data.length, n);
    data = all;
  }
  public byte[] digest() { byte[] out = Native$.digest(algorithm, data); data = new byte[0]; return out; }
  public byte[] digest(byte[] b) { update(b); return digest(); }
  public void reset() { data = new byte[0]; }
  static boolean isEqual(byte[] a, byte[] b) { return Arrays.equals(a, b); }
  public String toString() { return algorithm + " Message Digest from SUN"; }
}

class SecureRandom extends Random {
  public SecureRandom() { super(); }
}

/** The console of `java.lang.IO` (JEP 512). */
class IO {
  static BufferedReader in$;
  public static void println(Object o) { System.out.println(o); }
  public static void println() { System.out.println(); }
  public static void print(Object o) { System.out.print(o); }
  public static String readln() {
    if (in$ == null) in$ = new BufferedReader(new InputStreamReader(System.in));
    try { return in$.readLine(); } catch (IOException e) { throw new IOError(e); }
  }
  public static String readln(String prompt) { print(prompt); System.out.flush(); return readln(); }
}

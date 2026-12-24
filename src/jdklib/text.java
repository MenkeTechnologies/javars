// java.text's number and message formats.

package java.text;

class DecimalFormatSymbols {
  char decimal = '.';
  char grouping = ',';
  char minus = '-';
  String currency = "\u00a4";
  public DecimalFormatSymbols() { }
  public DecimalFormatSymbols(Locale l) {
    String tag = l.toString();
    if (tag.startsWith("de") || tag.startsWith("it") || tag.startsWith("es") || tag.startsWith("nl")) { decimal = ','; grouping = '.'; }
    if (tag.startsWith("fr")) { decimal = ','; grouping = '\u202f'; }
    if (tag.endsWith("US")) currency = "$";
    if (tag.endsWith("GB")) currency = "\u00a3";
    if (tag.endsWith("JP")) currency = "\uffe5";
    if (tag.endsWith("DE") || tag.endsWith("FR") || tag.endsWith("IT")) currency = "\u20ac";
  }
  static DecimalFormatSymbols getInstance() { return new DecimalFormatSymbols(); }
  static DecimalFormatSymbols getInstance(Locale l) { return new DecimalFormatSymbols(l); }
  public char getDecimalSeparator() { return decimal; }
  public char getGroupingSeparator() { return grouping; }
  public void setDecimalSeparator(char c) { decimal = c; }
  public void setGroupingSeparator(char c) { grouping = c; }
  public void setCurrencySymbol(String s) { currency = s; }
}

abstract class NumberFormat {
  static NumberFormat getInstance() { return new DecimalFormat("#,##0.###"); }
  static NumberFormat getInstance(Locale l) { return new DecimalFormat("#,##0.###", new DecimalFormatSymbols(l)); }
  static NumberFormat getNumberInstance() { return getInstance(); }
  static NumberFormat getNumberInstance(Locale l) { return getInstance(l); }
  static NumberFormat getIntegerInstance() { return new DecimalFormat("#,##0"); }
  static NumberFormat getIntegerInstance(Locale l) { return new DecimalFormat("#,##0", new DecimalFormatSymbols(l)); }
  static NumberFormat getPercentInstance() { return new DecimalFormat("#,##0%"); }
  static NumberFormat getPercentInstance(Locale l) { return new DecimalFormat(after$(l) ? "#,##0\u00a0%" : "#,##0%", new DecimalFormatSymbols(l)); }
  static NumberFormat getCurrencyInstance() { return new DecimalFormat("\u00a4\u00a0#,##0.00"); }
  static NumberFormat getCurrencyInstance(Locale l) {
    String tag = l.toString();
    String pattern = after$(l) ? "#,##0.00\u00a0\u00a4" : tag.isEmpty() ? "\u00a4\u00a0#,##0.00" : tag.endsWith("JP") ? "\u00a4#,##0" : "\u00a4#,##0.00";
    return new DecimalFormat(pattern, new DecimalFormatSymbols(l));
  }
  static boolean after$(Locale l) { String t = l.toString(); return t.startsWith("de") || t.startsWith("fr") || t.startsWith("es"); }
  public abstract String format(Object v);
  public abstract Number parse(String s) throws ParseException;
  public abstract void setMinimumFractionDigits(int n);
  public abstract void setMaximumFractionDigits(int n);
  public abstract void setMinimumIntegerDigits(int n);
  public abstract void setMaximumIntegerDigits(int n);
  public abstract void setGroupingUsed(boolean on);
  public abstract void setRoundingMode(RoundingMode m);
}

class DecimalFormat extends NumberFormat {
  DecimalFormatSymbols symbols;
  String pattern;
  String prefix = "";
  String suffix = "";
  String negativePrefix;
  String negativeSuffix;
  int minInt;
  int maxInt = Integer.MAX_VALUE;
  int minFrac;
  int maxFrac;
  int group;
  int exponent = -1;
  int scale;
  boolean grouped;
  RoundingMode mode = RoundingMode.HALF_EVEN;
  public DecimalFormat() { this("#,##0.###"); }
  public DecimalFormat(String p) { this(p, new DecimalFormatSymbols()); }
  public DecimalFormat(String p, DecimalFormatSymbols s) { symbols = s; applyPattern(p); }

  public void applyPattern(String p) {
    pattern = p;
    exponent = -1;
    scale = 0;
    // prefix, digits, suffix of the positive half, then of the negative one.
    String[] part = new String[] { "", "", "" };
    int which = 0;
    boolean quoted = false;
    boolean second = false;
    for (int i = 0; i <= p.length(); i++) {
      char c = i < p.length() ? p.charAt(i) : ';';
      if (i < p.length() && c == '\'') {
        if (i + 1 < p.length() && p.charAt(i + 1) == '\'') { i++; if (which == 1) which = 2; part[which] += "'"; } else quoted = !quoted;
        continue;
      }
      if (!quoted && (c == ';' && (i == p.length() || !second))) {
        if (!second) { positive$(part, p); second = true; if (i == p.length()) return; }
        else { negativePrefix = part[0]; negativeSuffix = part[2]; return; }
        part = new String[] { "", "", "" };
        which = 0;
        continue;
      }
      boolean digit = !quoted && (c == '#' || c == '0' || c == ',' || c == '.');
      if (digit && which == 2) throw new IllegalArgumentException("Unquoted special character '" + c + "' in pattern \"" + p + "\"");
      if (digit) which = 1;
      else if (!quoted && which == 1 && c == 'E' && i + 1 < p.length() && p.charAt(i + 1) == '0') {
        int zeros = 0;
        while (i + 1 < p.length() && p.charAt(i + 1) == '0') { zeros++; i++; }
        if (!second) exponent = zeros;
        continue;
      } else if (which == 1) which = 2;
      if (!quoted && !digit && (c == '%' || c == '\u2030') && !second) scale = c == '%' ? 2 : 3;
      part[which] += !quoted && c == '\u00a4' ? symbols.currency : String.valueOf(c);
    }
  }
  void positive$(String[] part, String p) {
    prefix = part[0];
    suffix = part[2];
    negativePrefix = null;
    negativeSuffix = null;
    String d = part[1];
    int dot = d.indexOf('.');
    String whole = dot < 0 ? d : d.substring(0, dot);
    String frac = dot < 0 ? "" : d.substring(dot + 1);
    if (frac.indexOf('.') >= 0) throw new IllegalArgumentException("Multiple decimal separators in pattern \"" + p + "\"");
    int comma = whole.lastIndexOf(',');
    group = comma < 0 ? 0 : whole.length() - comma - 1;
    grouped = comma >= 0;
    if (whole.indexOf('0') >= 0 && whole.indexOf('#', whole.indexOf('0')) >= 0 || frac.indexOf('#') >= 0 && frac.indexOf('0', frac.indexOf('#')) >= 0)
      throw new IllegalArgumentException("Unexpected '0' in pattern \"" + p + "\"");
    minInt = count$(whole, '0');
    int hashes = count$(whole, '#');
    minFrac = count$(frac, '0');
    maxFrac = minFrac + count$(frac, '#');
    // A pattern of `#` alone shows a digit beside its decimal point.
    if (minInt + minFrac == 0 && dot >= 0 && hashes > 0) { minInt = 1; hashes--; }
    else if (minInt + minFrac == 0 && maxFrac > 0) minFrac = 1;
    maxInt = exponent >= 0 ? minInt + hashes : Integer.MAX_VALUE;
  }
  static int count$(String s, char c) { int n = 0; for (int i = 0; i < s.length(); i++) if (s.charAt(i) == c) n++; return n; }

  public String format(Object v) {
    if (v instanceof Double d) return format(d.doubleValue());
    if (v instanceof Float f) return format(f.doubleValue());
    if (v instanceof BigDecimal b) return decimal$(b, b.signum() < 0);
    if (v instanceof BigInteger b) return decimal$(new BigDecimal(b), b.signum() < 0);
    if (v instanceof Number n) return decimal$(BigDecimal.valueOf(n.longValue()), n.longValue() < 0L);
    throw new IllegalArgumentException("Cannot format given Object as a Number");
  }
  public String format(long v) { return decimal$(BigDecimal.valueOf(v), v < 0L); }
  public String format(double v) {
    if (Double.isNaN(v)) return "NaN";
    boolean negative = v < 0 || v == 0 && 1 / v < 0;
    if (Double.isInfinite(v)) return affixed$("\u221e", negative);
    // A percentage multiplies the double itself, rounding as a double does.
    if (scale > 0) v *= scale == 2 ? 100 : 1000;
    // The shortest digits that name the double, unless they must be rounded:
    // then its exact value decides, so 2.675 to two places is 2.67.
    BigDecimal shown = new BigDecimal(Double.toString(v));
    if (exponent < 0 && shown.scale() > maxFrac) shown = new BigDecimal(v);
    return scaled$(shown, negative);
  }
  RoundingMode mode$(boolean negative) { return mode; }
  String affixed$(String digits, boolean negative) {
    if (!negative) return prefix + digits + suffix;
    if (negativePrefix == null || negativePrefix.equals(prefix) && negativeSuffix.equals(suffix)) return symbols.minus + prefix + digits + suffix;
    return negativePrefix + digits + negativeSuffix;
  }
  String decimal$(BigDecimal value, boolean negative) {
    return scaled$(value.movePointRight(scale), negative);
  }
  String scaled$(BigDecimal v, boolean negative) {
    if (exponent >= 0) return affixed$(scientific$(v.abs()), negative);
    BigDecimal r = v.setScale(Math.max(maxFrac, 0), mode).abs();
    String s = r.toPlainString();
    int dot = s.indexOf('.');
    String whole = dot < 0 ? s : s.substring(0, dot);
    String frac = dot < 0 ? "" : s.substring(dot + 1);
    int end = frac.length();
    while (end > minFrac && frac.charAt(end - 1) == '0') end--;
    frac = frac.substring(0, end);
    if (whole.equals("0")) whole = "";
    while (whole.length() < minInt) whole = "0" + whole;
    if (whole.length() > maxInt) whole = whole.substring(whole.length() - maxInt);
    if (whole.isEmpty() && frac.isEmpty()) whole = "0";
    return affixed$(grouped$(whole) + (frac.isEmpty() ? "" : symbols.decimal + frac), negative);
  }
  String grouped$(String whole) {
    if (!grouped || group <= 0) return whole;
    StringBuilder out = new StringBuilder();
    for (int i = 0; i < whole.length(); i++) {
      if (i > 0 && (whole.length() - i) % group == 0) out.append(symbols.grouping);
      out.append(whole.charAt(i));
    }
    return out.toString();
  }
  String scientific$(BigDecimal v) {
    int power = 0;
    // `##0.###E0` keeps the exponent a multiple of the integer digits; a
    // pattern of zeros alone always shows that many of them.
    int step = maxInt > minInt && maxInt > 1 ? maxInt : 1;
    int whole = step > 1 ? 1 : Math.max(minInt, 1);
    if (v.signum() == 0) v = BigDecimal.ZERO;
    else {
      int magnitude = v.precision() - v.scale();
      power = step > 1 ? Math.floorDiv(magnitude - 1, step) * step : magnitude - (minInt == 0 ? 0 : whole);
      int digits = step > 1 ? maxInt + maxFrac : whole + maxFrac;
      if (minInt == 0 && step == 1) digits = maxFrac;
      v = v.round(new MathContext(Math.max(digits, 1), mode));
      if (v.precision() - v.scale() > magnitude) {
        magnitude++;
        power = step > 1 ? Math.floorDiv(magnitude - 1, step) * step : magnitude - (minInt == 0 ? 0 : whole);
      }
      v = v.movePointLeft(power).stripTrailingZeros();
    }
    String s = v.toPlainString();
    int dot = s.indexOf('.');
    String left = dot < 0 ? s : s.substring(0, dot);
    String frac = dot < 0 ? "" : s.substring(dot + 1);
    while (left.length() < minInt) left = "0" + left;
    if (minInt == 0 && left.equals("0") && !frac.isEmpty()) left = "";
    while (frac.length() < minFrac) frac += "0";
    String e = String.valueOf(Math.abs(power));
    while (e.length() < exponent) e = "0" + e;
    return left + (frac.isEmpty() ? "" : symbols.decimal + frac) + "E" + (power < 0 ? "-" : "") + e;
  }

  public Number parse(String s) throws ParseException {
    boolean negative = false;
    int at = 0;
    if (s.startsWith(symbols.minus + prefix)) { negative = true; at = prefix.length() + 1; }
    else if (s.startsWith(prefix)) at = prefix.length();
    StringBuilder out = new StringBuilder();
    boolean dot = false;
    for (; at < s.length(); at++) {
      char c = s.charAt(at);
      if (c >= '0' && c <= '9') out.append(c);
      else if (c == symbols.decimal && !dot) { dot = true; out.append('.'); }
      else if (c != symbols.grouping || !grouped || dot) break;
    }
    if (out.length() == 0 || out.toString().equals(".")) throw new ParseException("Unparseable number: \"" + s + "\"", 0);
    BigDecimal v = new BigDecimal(out.toString()).movePointLeft(scale);
    if (negative) v = v.negate();
    BigDecimal t = v.stripTrailingZeros();
    if (t.scale() <= 0 && t.precision() - t.scale() <= 18) return v.longValue();
    return v.doubleValue();
  }
  public void setMinimumFractionDigits(int n) { minFrac = n; maxFrac = Math.max(maxFrac, n); }
  public void setMaximumFractionDigits(int n) { maxFrac = n; minFrac = Math.min(minFrac, n); }
  public void setMinimumIntegerDigits(int n) { minInt = n; maxInt = Math.max(maxInt, n); }
  public void setMaximumIntegerDigits(int n) { maxInt = n; minInt = Math.min(minInt, n); }
  public void setGroupingUsed(boolean on) { grouped = on; if (on && group == 0) group = 3; }
  public void setGroupingSize(int n) { group = n; grouped = n > 0; }
  public void setRoundingMode(RoundingMode m) { mode = m; }
  public RoundingMode getRoundingMode() { return mode; }
  public int getMaximumFractionDigits() { return maxFrac; }
  public int getMinimumFractionDigits() { return minFrac; }
  public void setDecimalFormatSymbols(DecimalFormatSymbols s) { symbols = s; applyPattern(pattern); }
  public DecimalFormatSymbols getDecimalFormatSymbols() { return symbols; }
  public void setNegativePrefix(String s) { negativePrefix = s; if (negativeSuffix == null) negativeSuffix = suffix; }
  public void setPositivePrefix(String s) { prefix = s; }
  public String toPattern() { return pattern; }
}

class MessageFormat {
  final String pattern;
  public MessageFormat(String p) { pattern = p; }
  static String format(String p, Object... args) { return new MessageFormat(p).format(args); }
  public String format(Object args) {
    Object[] values = (Object[]) args;
    StringBuilder out = new StringBuilder();
    int i = 0;
    boolean quoted = false;
    while (i < pattern.length()) {
      char c = pattern.charAt(i);
      if (c == '\'') {
        if (i + 1 < pattern.length() && pattern.charAt(i + 1) == '\'') { out.append('\''); i += 2; continue; }
        quoted = !quoted;
        i++;
        continue;
      }
      if (c != '{' || quoted) { out.append(c); i++; continue; }
      int depth = 1;
      int end = i + 1;
      while (end < pattern.length() && depth > 0) { char d = pattern.charAt(end++); if (d == '{') depth++; if (d == '}') depth--; }
      if (depth > 0) throw new IllegalArgumentException("Unmatched braces in the pattern.");
      String[] spec = pattern.substring(i + 1, end - 1).split(",", 3);
      int which;
      try { which = Integer.parseInt(spec[0].trim()); } catch (NumberFormatException e) { throw new IllegalArgumentException("can't parse argument number: " + spec[0]); }
      if (values == null || which >= values.length) out.append("{" + which + "}");
      else out.append(one$(values[which], spec));
      i = end;
    }
    return out.toString();
  }
  static String one$(Object v, String[] spec) {
    if (v == null) return "null";
    if (spec.length == 1) return v instanceof Number ? NumberFormat.getInstance().format(v) : v.toString();
    String kind = spec[1].trim();
    if (!kind.equals("number")) throw new IllegalArgumentException("unknown format type: " + kind);
    String style = spec.length < 3 ? "" : spec[2].trim();
    NumberFormat f = style.isEmpty() ? NumberFormat.getInstance() : style.equals("integer") ? NumberFormat.getIntegerInstance()
      : style.equals("percent") ? NumberFormat.getPercentInstance() : style.equals("currency") ? NumberFormat.getCurrencyInstance() : new DecimalFormat(style);
    return f.format(v);
  }
}

class SimpleDateFormat {
  final String pattern;
  ZoneId zone = ZoneId.systemDefault();
  boolean lenient = true;
  public SimpleDateFormat(String p) { pattern = p; }
  public SimpleDateFormat(String p, Locale l) { pattern = p; }
  public void setTimeZone(TimeZone z) { zone = z.zone; }
  public void setLenient(boolean on) { lenient = on; }
  // `S` counts milliseconds here, where DateTimeFormatter's is a fraction.
  DateTimeFormatter formatter$() { return DateTimeFormatter.ofPattern(pattern).withResolverStyle(lenient ? ResolverStyle.SMART : ResolverStyle.STRICT); }
  public String format(Date d) { return formatter$().format(d.toInstant().atZone(zone)); }
  public Date parse(String s) throws ParseException {
    try {
      TemporalAccessor t = formatter$().parse(s);
      Parsed$ p = (Parsed$) t;
      LocalDate d = p.date == null ? LocalDate.EPOCH : p.date;
      LocalTime at = p.time == null ? LocalTime.MIDNIGHT : p.time;
      return Date.from(ZonedDateTime.of(d, at, p.zone == null ? zone : p.zone).toInstant());
    } catch (DateTimeParseException e) { throw new ParseException("Unparseable date: \"" + s + "\"", e.getErrorIndex()); }
  }
}

package java.util;

class TimeZone {
  final ZoneId zone;
  TimeZone(ZoneId z) { zone = z; }
  static TimeZone getTimeZone(String id) { try { return new TimeZone(ZoneId.of(id)); } catch (DateTimeException e) { return new TimeZone(ZoneId.of("GMT")); } }
  static TimeZone getTimeZone(ZoneId z) { return new TimeZone(z); }
  static TimeZone getDefault() { return new TimeZone(ZoneId.systemDefault()); }
  public String getID() { return zone.getId(); }
  public ZoneId toZoneId() { return zone; }
  public int getOffset(long millis) { return zone.getRules().getOffset(Instant.ofEpochMilli(millis)).getTotalSeconds() * 1000; }
}

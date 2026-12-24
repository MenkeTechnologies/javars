// java.time: the ISO calendar types, their fields and units, formatters and
// zones. Offsets of named zones come from the system's tz database through
// `Native$.zoneOffset`.

package java.time.temporal;

interface TemporalField { boolean isDateBased(); }
interface TemporalUnit { }
interface TemporalQuery<R> { R queryFrom(TemporalAccessor t); }
interface TemporalAdjuster { Temporal adjustInto(Temporal t); }

interface TemporalAccessor {
  boolean isSupported(TemporalField f);
  long getLong(TemporalField f);
  default int get(TemporalField f) { return (int) getLong(f); }
  default <R> R query(TemporalQuery<R> q) { return q.queryFrom(this); }
}

interface Temporal extends TemporalAccessor {
  Temporal with(TemporalField f, long v);
  Temporal plus(long n, TemporalUnit unit);
  long until(Temporal end, TemporalUnit unit);
}

interface TemporalAmount { Temporal addTo(Temporal t); Temporal subtractFrom(Temporal t); }

class ValueRange {
  long min;
  long smallestMax;
  long max;
  ValueRange(long min, long smallestMax, long max) { this.min = min; this.smallestMax = smallestMax; this.max = max; }
  static ValueRange of(long min, long max) { return new ValueRange(min, max, max); }
  public long getMinimum() { return min; }
  public long getMaximum() { return max; }
  public boolean isValidValue(long v) { return v >= min && v <= max; }
  public String toString() { return min + " - " + smallestMax + (smallestMax == max ? "" : "/" + max); }
}

enum ChronoField implements TemporalField {
  NANO_OF_SECOND("NanoOfSecond", 0L, 999999999L, false),
  NANO_OF_DAY("NanoOfDay", 0L, 86399999999999L, false),
  MICRO_OF_SECOND("MicroOfSecond", 0L, 999999L, false),
  MICRO_OF_DAY("MicroOfDay", 0L, 86399999999L, false),
  MILLI_OF_SECOND("MilliOfSecond", 0L, 999L, false),
  MILLI_OF_DAY("MilliOfDay", 0L, 86399999L, false),
  SECOND_OF_MINUTE("SecondOfMinute", 0L, 59L, false),
  SECOND_OF_DAY("SecondOfDay", 0L, 86399L, false),
  MINUTE_OF_HOUR("MinuteOfHour", 0L, 59L, false),
  MINUTE_OF_DAY("MinuteOfDay", 0L, 1439L, false),
  HOUR_OF_AMPM("HourOfAmPm", 0L, 11L, false),
  CLOCK_HOUR_OF_AMPM("ClockHourOfAmPm", 1L, 12L, false),
  HOUR_OF_DAY("HourOfDay", 0L, 23L, false),
  CLOCK_HOUR_OF_DAY("ClockHourOfDay", 1L, 24L, false),
  AMPM_OF_DAY("AmPmOfDay", 0L, 1L, false),
  DAY_OF_WEEK("DayOfWeek", 1L, 7L, true),
  ALIGNED_DAY_OF_WEEK_IN_MONTH("AlignedDayOfWeekInMonth", 1L, 7L, true),
  ALIGNED_DAY_OF_WEEK_IN_YEAR("AlignedDayOfWeekInYear", 1L, 7L, true),
  DAY_OF_MONTH("DayOfMonth", 1L, 31L, true),
  DAY_OF_YEAR("DayOfYear", 1L, 366L, true),
  EPOCH_DAY("EpochDay", -365243219162L, 365241780471L, true),
  ALIGNED_WEEK_OF_MONTH("AlignedWeekOfMonth", 1L, 5L, true),
  ALIGNED_WEEK_OF_YEAR("AlignedWeekOfYear", 1L, 53L, true),
  MONTH_OF_YEAR("MonthOfYear", 1L, 12L, true),
  PROLEPTIC_MONTH("ProlepticMonth", -11999999988L, 11999999999L, true),
  YEAR_OF_ERA("YearOfEra", 1L, 999999999L, true),
  YEAR("Year", -999999999L, 999999999L, true),
  ERA("Era", 0L, 1L, true),
  INSTANT_SECONDS("InstantSeconds", Long.MIN_VALUE, Long.MAX_VALUE, false),
  OFFSET_SECONDS("OffsetSeconds", -64800L, 64800L, false);
  final String title;
  final long min;
  final long max;
  final boolean date;
  ChronoField(String title, long min, long max, boolean date) { this.title = title; this.min = min; this.max = max; this.date = date; }
  public boolean isDateBased() { return date; }
  public boolean isTimeBased() { return !date && ordinal() < 15; }
  public ValueRange range() {
    if (this == DAY_OF_MONTH) return new ValueRange(1L, 28L, 31L);
    if (this == DAY_OF_YEAR) return new ValueRange(1L, 365L, 366L);
    if (this == ALIGNED_WEEK_OF_MONTH) return new ValueRange(1L, 4L, 5L);
    return new ValueRange(min, this == YEAR_OF_ERA ? 999999999L : max, this == YEAR_OF_ERA ? 1000000000L : max);
  }
  public long checkValidValue(long v) {
    if (v < min || v > max) throw new DateTimeException("Invalid value for " + title + " (valid values " + range() + "): " + v);
    return v;
  }
  public int checkValidIntValue(long v) { return (int) checkValidValue(v); }
  public String toString() { return title; }
}

enum ChronoUnit implements TemporalUnit {
  NANOS("Nanos", 0L, 1), MICROS("Micros", 0L, 1000), MILLIS("Millis", 0L, 1000000), SECONDS("Seconds", 1L, 0),
  MINUTES("Minutes", 60L, 0), HOURS("Hours", 3600L, 0), HALF_DAYS("HalfDays", 43200L, 0), DAYS("Days", 86400L, 0),
  WEEKS("Weeks", 604800L, 0), MONTHS("Months", 2629746L, 0), YEARS("Years", 31556952L, 0), DECADES("Decades", 315569520L, 0),
  CENTURIES("Centuries", 3155695200L, 0), MILLENNIA("Millennia", 31556952000L, 0), ERAS("Eras", 31556952000000000L, 0), FOREVER("Forever", Long.MAX_VALUE, 999999999);
  final String title;
  final long secs;
  final int nanos;
  ChronoUnit(String title, long secs, int nanos) { this.title = title; this.secs = secs; this.nanos = nanos; }
  public Duration getDuration() { return Duration.ofSeconds(secs, nanos); }
  public boolean isDateBased() { return compareTo(DAYS) >= 0 && this != FOREVER; }
  public boolean isTimeBased() { return compareTo(DAYS) < 0; }
  /** The unit's length in nanoseconds; only for units no longer than a day. */
  long length$() { return secs * 1000000000L + nanos; }
  /** The months in a unit of whole months, 0 for the rest. */
  long months$() {
    switch (this) {
      case MONTHS: return 1L;
      case YEARS: return 12L;
      case DECADES: return 120L;
      case CENTURIES: return 1200L;
      case MILLENNIA: return 12000L;
      default: return 0L;
    }
  }
  public long between(Temporal a, Temporal b) { return a.until(b, this); }
  public String toString() { return title; }
}

class TemporalAdjusters {
  static LocalDate date$(Temporal t) { return LocalDate.from(t); }
  static Temporal put$(Temporal t, LocalDate d) { return t.with(ChronoField.EPOCH_DAY, d.toEpochDay()); }
  static TemporalAdjuster ofDateAdjuster(UnaryOperator<LocalDate> f) { return t -> put$(t, f.apply(date$(t))); }
  static TemporalAdjuster firstDayOfMonth() { return t -> put$(t, date$(t).withDayOfMonth(1)); }
  static TemporalAdjuster lastDayOfMonth() { return t -> { LocalDate d = date$(t); return put$(t, d.withDayOfMonth(d.lengthOfMonth())); }; }
  static TemporalAdjuster firstDayOfNextMonth() { return t -> put$(t, date$(t).withDayOfMonth(1).plusMonths(1)); }
  static TemporalAdjuster firstDayOfYear() { return t -> put$(t, date$(t).withDayOfYear(1)); }
  static TemporalAdjuster lastDayOfYear() { return t -> { LocalDate d = date$(t); return put$(t, LocalDate.of(d.getYear(), 12, 31)); }; }
  static TemporalAdjuster firstDayOfNextYear() { return t -> put$(t, date$(t).withDayOfYear(1).plusYears(1)); }
  static TemporalAdjuster firstInMonth(DayOfWeek w) { return dayOfWeekInMonth(1, w); }
  static TemporalAdjuster lastInMonth(DayOfWeek w) { return dayOfWeekInMonth(-1, w); }
  static TemporalAdjuster dayOfWeekInMonth(int n, DayOfWeek w) {
    return t -> {
      LocalDate d = date$(t);
      if (n >= 0) {
        LocalDate first = d.withDayOfMonth(1);
        int gap = Math.floorMod(w.getValue() - first.getDayOfWeek().getValue(), 7);
        return put$(t, first.plusDays(gap + (n - 1L) * 7L));
      }
      LocalDate last = d.withDayOfMonth(d.lengthOfMonth());
      int gap = Math.floorMod(last.getDayOfWeek().getValue() - w.getValue(), 7);
      return put$(t, last.minusDays(gap + (-n - 1L) * 7L));
    };
  }
  static TemporalAdjuster next(DayOfWeek w) { return t -> { LocalDate d = date$(t); int gap = Math.floorMod(w.getValue() - d.getDayOfWeek().getValue(), 7); return put$(t, d.plusDays(gap == 0 ? 7 : gap)); }; }
  static TemporalAdjuster nextOrSame(DayOfWeek w) { return t -> { LocalDate d = date$(t); return put$(t, d.plusDays(Math.floorMod(w.getValue() - d.getDayOfWeek().getValue(), 7))); }; }
  static TemporalAdjuster previous(DayOfWeek w) { return t -> { LocalDate d = date$(t); int gap = Math.floorMod(d.getDayOfWeek().getValue() - w.getValue(), 7); return put$(t, d.minusDays(gap == 0 ? 7 : gap)); }; }
  static TemporalAdjuster previousOrSame(DayOfWeek w) { return t -> { LocalDate d = date$(t); return put$(t, d.minusDays(Math.floorMod(d.getDayOfWeek().getValue() - w.getValue(), 7))); }; }
}

enum IsoField$ implements TemporalField {
  WEEK_OF_WEEK_BASED_YEAR("WeekOfWeekBasedYear"), WEEK_BASED_YEAR("WeekBasedYear"), QUARTER_OF_YEAR("QuarterOfYear"), DAY_OF_QUARTER("DayOfQuarter");
  final String title;
  IsoField$(String title) { this.title = title; }
  public boolean isDateBased() { return true; }
  long of$(LocalDate d) {
    if (this == QUARTER_OF_YEAR) return (d.getMonthValue() + 2) / 3;
    if (this == DAY_OF_QUARTER) return d.getDayOfYear() - LocalDate.of(d.getYear(), (d.getMonthValue() - 1) / 3 * 3 + 1, 1).getDayOfYear() + 1;
    // The week belongs to the year its Thursday falls in.
    LocalDate thursday = d.plusDays(4L - d.getDayOfWeek().getValue());
    return this == WEEK_BASED_YEAR ? thursday.getYear() : (thursday.getDayOfYear() - 1) / 7 + 1;
  }
  public String toString() { return title; }
}

class IsoFields {
  public static final TemporalField WEEK_OF_WEEK_BASED_YEAR = IsoField$.WEEK_OF_WEEK_BASED_YEAR;
  public static final TemporalField WEEK_BASED_YEAR = IsoField$.WEEK_BASED_YEAR;
  public static final TemporalField QUARTER_OF_YEAR = IsoField$.QUARTER_OF_YEAR;
  public static final TemporalField DAY_OF_QUARTER = IsoField$.DAY_OF_QUARTER;
}

class WeekFields {
  public static final WeekFields ISO = new WeekFields();
  public DayOfWeek getFirstDayOfWeek() { return DayOfWeek.MONDAY; }
  public int getMinimalDaysInFirstWeek() { return 4; }
  public TemporalField weekOfWeekBasedYear() { return IsoField$.WEEK_OF_WEEK_BASED_YEAR; }
  public TemporalField weekBasedYear() { return IsoField$.WEEK_BASED_YEAR; }
  public TemporalField dayOfWeek() { return ChronoField.DAY_OF_WEEK; }
}

package java.time;

enum DayOfWeek implements TemporalAccessor, TemporalAdjuster {
  MONDAY, TUESDAY, WEDNESDAY, THURSDAY, FRIDAY, SATURDAY, SUNDAY;
  static DayOfWeek of(int n) {
    if (n < 1 || n > 7) throw new DateTimeException("Invalid value for DayOfWeek: " + n);
    return values()[n - 1];
  }
  static DayOfWeek from(TemporalAccessor t) { return t instanceof DayOfWeek w ? w : of((int) t.getLong(ChronoField.DAY_OF_WEEK)); }
  public int getValue() { return ordinal() + 1; }
  public DayOfWeek plus(long n) { return values()[(ordinal() + (int) (n % 7) + 7) % 7]; }
  public DayOfWeek minus(long n) { return plus(-(n % 7)); }
  public String getDisplayName(TextStyle style, Locale locale) { return Text$.name(name(), style.ordinal() / 2); }
  public boolean isSupported(TemporalField f) { return f == ChronoField.DAY_OF_WEEK; }
  public long getLong(TemporalField f) { if (f != ChronoField.DAY_OF_WEEK) throw new UnsupportedTemporalTypeException("Unsupported field: " + f); return getValue(); }
  public Temporal adjustInto(Temporal t) { return t.with(ChronoField.DAY_OF_WEEK, getValue()); }
}

enum Month implements TemporalAccessor, TemporalAdjuster {
  JANUARY, FEBRUARY, MARCH, APRIL, MAY, JUNE, JULY, AUGUST, SEPTEMBER, OCTOBER, NOVEMBER, DECEMBER;
  static Month of(int n) {
    if (n < 1 || n > 12) throw new DateTimeException("Invalid value for MonthOfYear: " + n);
    return values()[n - 1];
  }
  static Month from(TemporalAccessor t) { return t instanceof Month m ? m : of((int) t.getLong(ChronoField.MONTH_OF_YEAR)); }
  public int getValue() { return ordinal() + 1; }
  public Month plus(long n) { return values()[(ordinal() + (int) (n % 12) + 12) % 12]; }
  public Month minus(long n) { return plus(-(n % 12)); }
  public int length(boolean leap) { return this == FEBRUARY ? (leap ? 29 : 28) : this == APRIL || this == JUNE || this == SEPTEMBER || this == NOVEMBER ? 30 : 31; }
  public int minLength() { return length(false); }
  public int maxLength() { return length(true); }
  public int firstDayOfYear(boolean leap) { int n = 1; for (int i = 0; i < ordinal(); i++) n += values()[i].length(leap); return n; }
  public Month firstMonthOfQuarter() { return values()[ordinal() / 3 * 3]; }
  public String getDisplayName(TextStyle style, Locale locale) { return Text$.name(name(), style.ordinal() / 2); }
  public boolean isSupported(TemporalField f) { return f == ChronoField.MONTH_OF_YEAR; }
  public long getLong(TemporalField f) { if (f != ChronoField.MONTH_OF_YEAR) throw new UnsupportedTemporalTypeException("Unsupported field: " + f); return getValue(); }
  public Temporal adjustInto(Temporal t) { return t.with(ChronoField.MONTH_OF_YEAR, getValue()); }
}

class Text$ {
  /** `MONDAY` as `Monday`, `Mon` or `M`: a TextStyle's three widths. */
  static String name(String constant, int width) {
    String full = constant.charAt(0) + constant.substring(1).toLowerCase();
    return width == 0 ? full : width == 1 ? full.substring(0, 3) : full.substring(0, 1);
  }
  static String pad(long v, int width) {
    String s = Long.toString(Math.abs(v));
    while (s.length() < width) s = "0" + s;
    return v < 0 ? "-" + s : s;
  }
  /** Nanoseconds as a decimal fraction of `.` and 3, 6 or 9 digits. */
  static String fraction(int nano) {
    if (nano == 0) return "";
    if (nano % 1000000 == 0) return "." + pad(nano / 1000000, 3);
    if (nano % 1000 == 0) return "." + pad(nano / 1000, 6);
    return "." + pad(nano, 9);
  }
  static UnsupportedTemporalTypeException field(TemporalField f) { return new UnsupportedTemporalTypeException("Unsupported field: " + f); }
  static UnsupportedTemporalTypeException unit(TemporalUnit u) { return new UnsupportedTemporalTypeException("Unsupported unit: " + u); }
  /** The sum behind Duration.parse and Period.parse: `letters` in order, each optional; null when `s` does not fit. */
  static long[] amounts(String s, int from, String letters, boolean negate) {
    long[] out = new long[letters.length()];
    int at = from;
    int next = 0;
    boolean any = false;
    while (at < s.length()) {
      int start = at;
      if (s.charAt(at) == '+' || s.charAt(at) == '-') at++;
      int digits = at;
      while (at < s.length() && Character.isDigit(s.charAt(at))) at++;
      if (at == digits || at == s.length()) return null;
      int which = letters.indexOf(Character.toUpperCase(s.charAt(at)), next);
      if (which < 0) return null;
      long v = Long.parseLong(s.substring(start, at));
      out[which] = negate ? -v : v;
      next = which + 1;
      any = true;
      at++;
    }
    return any ? out : null;
  }
}

class Duration implements TemporalAmount, Comparable<Duration> {
  public static final Duration ZERO = new Duration(0L, 0);
  final long seconds;
  final int nanos;
  Duration(long seconds, int nanos) { this.seconds = seconds; this.nanos = nanos; }
  static Duration ofSeconds(long s, long adjust) { return new Duration(Math.addExact(s, Math.floorDiv(adjust, 1000000000L)), (int) Math.floorMod(adjust, 1000000000L)); }
  static Duration ofSeconds(long s) { return new Duration(s, 0); }
  static Duration ofDays(long n) { return new Duration(Math.multiplyExact(n, 86400L), 0); }
  static Duration ofHours(long n) { return new Duration(Math.multiplyExact(n, 3600L), 0); }
  static Duration ofMinutes(long n) { return new Duration(Math.multiplyExact(n, 60L), 0); }
  static Duration ofMillis(long n) { return new Duration(Math.floorDiv(n, 1000L), (int) Math.floorMod(n, 1000L) * 1000000); }
  static Duration ofNanos(long n) { return new Duration(Math.floorDiv(n, 1000000000L), (int) Math.floorMod(n, 1000000000L)); }
  static Duration of(long n, TemporalUnit unit) { return ZERO.plus(n, unit); }
  static Duration between(Temporal a, Temporal b) {
    if (a instanceof Instant x && b instanceof Instant y) return ofSeconds(y.seconds - x.seconds, y.nanos - x.nanos);
    if (!a.isSupported(ChronoField.NANO_OF_SECOND)) throw Text$.unit(ChronoUnit.SECONDS);
    long secs = a.until(b, ChronoUnit.SECONDS);
    if (a instanceof LocalTime) return ofNanos(a.until(b, ChronoUnit.NANOS));
    return ofSeconds(secs, a.plus(secs, ChronoUnit.SECONDS).until(b, ChronoUnit.NANOS));
  }
  static Duration parse(CharSequence text) {
    String s = text.toString();
    boolean minus = s.startsWith("-");
    int at = minus || s.startsWith("+") ? 1 : 0;
    DateTimeParseException bad = new DateTimeParseException("Text cannot be parsed to a Duration", s, 0);
    if (at >= s.length() || Character.toUpperCase(s.charAt(at)) != 'P') throw bad;
    int t = s.toUpperCase().indexOf('T');
    String day = t < 0 ? s.substring(at + 1) : s.substring(at + 1, t);
    long total = 0L;
    long nano = 0L;
    if (day.isEmpty() && t < 0 || t >= 0 && t == s.length() - 1) throw bad;
    if (!day.isEmpty()) {
      long[] d = Text$.amounts(day, 0, "D", false);
      if (d == null) throw bad;
      total = d[0] * 86400L;
    }
    if (t >= 0) {
      String time = s.substring(t + 1);
      int dot = Math.max(time.indexOf('.'), time.indexOf(','));
      if (dot >= 0) {
        String digits = time.substring(dot + 1, time.length() - 1);
        if (digits.length() > 9 || Character.toUpperCase(time.charAt(time.length() - 1)) != 'S') throw bad;
        for (int i = 0; i < digits.length(); i++) if (!Character.isDigit(digits.charAt(i))) throw bad;
        nano = Long.parseLong((digits + "000000000").substring(0, 9));
        int start = Math.max(time.toUpperCase().lastIndexOf('H', dot), time.toUpperCase().lastIndexOf('M', dot)) + 1;
        if (time.charAt(start) == '-') nano = -nano;
        time = time.substring(0, dot) + "S";
      }
      long[] v = Text$.amounts(time, 0, "HMS", false);
      if (v == null) throw bad;
      total += v[0] * 3600L + v[1] * 60L + v[2];
    }
    return minus ? ofSeconds(-total, -nano) : ofSeconds(total, nano);
  }
  public long getSeconds() { return seconds; }
  public int getNano() { return nanos; }
  public boolean isZero() { return seconds == 0L && nanos == 0; }
  public boolean isNegative() { return seconds < 0L; }
  public boolean isPositive() { return seconds > 0L || seconds == 0L && nanos > 0; }
  public Duration plus(Duration d) { return ofSeconds(Math.addExact(seconds, d.seconds), (long) nanos + d.nanos); }
  public Duration plus(long n, TemporalUnit unit) {
    ChronoUnit u = (ChronoUnit) unit;
    if (u == ChronoUnit.DAYS) return plusDays(n);
    if (u.compareTo(ChronoUnit.DAYS) > 0) throw new UnsupportedTemporalTypeException("Unit must not have an estimated duration");
    if (u.secs > 0) return plusSeconds(Math.multiplyExact(n, u.secs));
    long per = 1000000000L / u.nanos;
    return ofSeconds(seconds + Math.floorDiv(n, per), nanos + Math.floorMod(n, per) * u.nanos);
  }
  public Duration plusDays(long n) { return plusSeconds(Math.multiplyExact(n, 86400L)); }
  public Duration plusHours(long n) { return plusSeconds(Math.multiplyExact(n, 3600L)); }
  public Duration plusMinutes(long n) { return plusSeconds(Math.multiplyExact(n, 60L)); }
  public Duration plusSeconds(long n) { return new Duration(Math.addExact(seconds, n), nanos); }
  public Duration plusMillis(long n) { return plus(ofMillis(n)); }
  public Duration plusNanos(long n) { return plus(ofNanos(n)); }
  public Duration minus(Duration d) { return ofSeconds(Math.subtractExact(seconds, d.seconds), (long) nanos - d.nanos); }
  public Duration minus(long n, TemporalUnit unit) { return plus(-n, unit); }
  public Duration minusDays(long n) { return plusDays(-n); }
  public Duration minusHours(long n) { return plusHours(-n); }
  public Duration minusMinutes(long n) { return plusMinutes(-n); }
  public Duration minusSeconds(long n) { return plusSeconds(-n); }
  public Duration minusMillis(long n) { return plusMillis(-n); }
  public Duration minusNanos(long n) { return plusNanos(-n); }
  public Duration multipliedBy(long n) { return ofBig$(big$().multiply(BigInteger.valueOf(n))); }
  public Duration dividedBy(long n) {
    if (n == 0L) throw new ArithmeticException("Cannot divide by zero");
    return ofBig$(big$().divide(BigInteger.valueOf(n)));
  }
  public long dividedBy(Duration d) {
    if (d.isZero()) throw new ArithmeticException("Cannot divide by zero");
    return big$().divide(d.big$()).longValueExact();
  }
  BigInteger big$() { return BigInteger.valueOf(seconds).multiply(BigInteger.valueOf(1000000000L)).add(BigInteger.valueOf(nanos)); }
  static Duration ofBig$(BigInteger n) {
    BigInteger[] qr = n.divideAndRemainder(BigInteger.valueOf(1000000000L));
    if (qr[0].bitLength() > 63) throw new ArithmeticException("Exceeds capacity of Duration: " + n);
    return ofSeconds(qr[0].longValue(), qr[1].longValue());
  }
  public Duration negated() { return multipliedBy(-1L); }
  public Duration abs() { return isNegative() ? negated() : this; }
  public Duration withSeconds(long s) { return new Duration(s, nanos); }
  public Duration withNanos(int n) { return new Duration(seconds, n); }
  public Duration truncatedTo(TemporalUnit unit) {
    if (unit == ChronoUnit.SECONDS && (seconds >= 0 || nanos == 0)) return new Duration(seconds, 0);
    long dur = ((ChronoUnit) unit).length$();
    long nod = (seconds % 86400L) * 1000000000L + nanos;
    return plusNanos(nod / dur * dur - nod);
  }
  public long toDays() { return seconds / 86400L; }
  public long toHours() { return seconds / 3600L; }
  public long toMinutes() { return seconds / 60L; }
  public long toSeconds() { return seconds; }
  public long toMillis() {
    long s = seconds;
    long n = nanos;
    if (s < 0) { s++; n -= 1000000000L; }
    return Math.addExact(Math.multiplyExact(s, 1000L), n / 1000000L);
  }
  public long toNanos() {
    long s = seconds;
    long n = nanos;
    if (s < 0) { s++; n -= 1000000000L; }
    return Math.addExact(Math.multiplyExact(s, 1000000000L), n);
  }
  public long toDaysPart() { return seconds / 86400L; }
  public int toHoursPart() { return (int) (toHours() % 24L); }
  public int toMinutesPart() { return (int) (toMinutes() % 60L); }
  public int toSecondsPart() { return (int) (seconds % 60L); }
  public int toMillisPart() { return nanos / 1000000; }
  public int toNanosPart() { return nanos; }
  public Temporal addTo(Temporal t) { return t.plus(seconds, ChronoUnit.SECONDS).plus(nanos, ChronoUnit.NANOS); }
  public Temporal subtractFrom(Temporal t) { return t.plus(-seconds, ChronoUnit.SECONDS).plus(-nanos, ChronoUnit.NANOS); }
  public int compareTo(Duration d) { int c = Long.compare(seconds, d.seconds); return c != 0 ? c : nanos - d.nanos; }
  public boolean equals(Object o) { return o instanceof Duration d && d.seconds == seconds && d.nanos == nanos; }
  public int hashCode() { return Long.hashCode(seconds) + 51 * nanos; }
  public String toString() {
    if (isZero()) return "PT0S";
    boolean borrow = seconds < 0 && nanos > 0;
    long total = borrow ? seconds + 1 : seconds;
    long hours = total / 3600L;
    int minutes = (int) (total % 3600L / 60L);
    int secs = (int) (total % 60L);
    StringBuilder b = new StringBuilder("PT");
    if (hours != 0) b.append(hours).append('H');
    if (minutes != 0) b.append(minutes).append('M');
    if (secs == 0 && nanos == 0 && b.length() > 2) return b.toString();
    if (borrow && secs == 0) b.append("-0"); else b.append(secs);
    if (nanos > 0) {
      String digits = Text$.pad(borrow ? 1000000000L - nanos : nanos, 9);
      int end = 9;
      while (digits.charAt(end - 1) == '0') end--;
      b.append('.').append(digits.substring(0, end));
    }
    return b.append('S').toString();
  }
}

class Period implements TemporalAmount {
  public static final Period ZERO = new Period(0, 0, 0);
  final int years;
  final int months;
  final int days;
  Period(int y, int m, int d) { years = y; months = m; days = d; }
  static Period of(int y, int m, int d) { return new Period(y, m, d); }
  static Period ofDays(int n) { return new Period(0, 0, n); }
  static Period ofWeeks(int n) { return new Period(0, 0, Math.multiplyExact(n, 7)); }
  static Period ofMonths(int n) { return new Period(0, n, 0); }
  static Period ofYears(int n) { return new Period(n, 0, 0); }
  static Period between(LocalDate a, LocalDate b) { return a.until(b); }
  static Period parse(CharSequence text) {
    String s = text.toString();
    boolean minus = s.startsWith("-");
    int at = minus || s.startsWith("+") ? 1 : 0;
    long[] v = at < s.length() && Character.toUpperCase(s.charAt(at)) == 'P' ? Text$.amounts(s, at + 1, "YMWD", minus) : null;
    if (v == null) throw new DateTimeParseException("Text cannot be parsed to a Period", s, 0);
    return new Period((int) v[0], (int) v[1], (int) (v[2] * 7L + v[3]));
  }
  public int getYears() { return years; }
  public int getMonths() { return months; }
  public int getDays() { return days; }
  public long get(TemporalUnit u) {
    if (u == ChronoUnit.YEARS) return years;
    if (u == ChronoUnit.MONTHS) return months;
    if (u == ChronoUnit.DAYS) return days;
    throw Text$.unit(u);
  }
  public boolean isZero() { return years == 0 && months == 0 && days == 0; }
  public boolean isNegative() { return years < 0 || months < 0 || days < 0; }
  public Period plus(Period p) { return new Period(years + p.years, months + p.months, days + p.days); }
  public Period minus(Period p) { return new Period(years - p.years, months - p.months, days - p.days); }
  public Period plusDays(long n) { return new Period(years, months, (int) (days + n)); }
  public Period plusMonths(long n) { return new Period(years, (int) (months + n), days); }
  public Period plusYears(long n) { return new Period((int) (years + n), months, days); }
  public Period minusDays(long n) { return plusDays(-n); }
  public Period minusMonths(long n) { return plusMonths(-n); }
  public Period minusYears(long n) { return plusYears(-n); }
  public Period withDays(int n) { return new Period(years, months, n); }
  public Period withMonths(int n) { return new Period(years, n, days); }
  public Period withYears(int n) { return new Period(n, months, days); }
  public Period multipliedBy(int n) { return new Period(Math.multiplyExact(years, n), Math.multiplyExact(months, n), Math.multiplyExact(days, n)); }
  public Period negated() { return multipliedBy(-1); }
  public long toTotalMonths() { return years * 12L + months; }
  public Period normalized() { long t = toTotalMonths(); return new Period((int) (t / 12L), (int) (t % 12L), days); }
  public Temporal addTo(Temporal t) { return (toTotalMonths() == 0L ? t : t.plus(toTotalMonths(), ChronoUnit.MONTHS)).plus(days, ChronoUnit.DAYS); }
  public Temporal subtractFrom(Temporal t) { return (toTotalMonths() == 0L ? t : t.plus(-toTotalMonths(), ChronoUnit.MONTHS)).plus(-days, ChronoUnit.DAYS); }
  public boolean equals(Object o) { return o instanceof Period p && p.years == years && p.months == months && p.days == days; }
  public int hashCode() { return years + Integer.rotateLeft(months, 8) + Integer.rotateLeft(days, 16); }
  public String toString() {
    if (isZero()) return "P0D";
    return "P" + (years == 0 ? "" : years + "Y") + (months == 0 ? "" : months + "M") + (days == 0 ? "" : days + "D");
  }
}

class LocalDate implements Temporal, TemporalAdjuster, Comparable<LocalDate> {
  public static final LocalDate MIN = new LocalDate(-999999999, 1, 1);
  public static final LocalDate MAX = new LocalDate(999999999, 12, 31);
  public static final LocalDate EPOCH = new LocalDate(1970, 1, 1);
  final int year;
  final int month;
  final int day;
  LocalDate(int y, int m, int d) { year = y; month = m; day = d; }
  static boolean leap$(long y) { return (y & 3L) == 0L && (y % 100L != 0L || y % 400L == 0L); }
  static int length$(int y, int m) { return m == 2 ? (leap$(y) ? 29 : 28) : m == 4 || m == 6 || m == 9 || m == 11 ? 30 : 31; }
  static LocalDate of(int y, int m, int d) {
    ChronoField.YEAR.checkValidValue(y);
    ChronoField.MONTH_OF_YEAR.checkValidValue(m);
    ChronoField.DAY_OF_MONTH.checkValidValue(d);
    if (d > length$(y, m)) {
      if (d == 29) throw new DateTimeException("Invalid date 'February 29' as '" + y + "' is not a leap year");
      throw new DateTimeException("Invalid date '" + Month.of(m).name() + " " + d + "'");
    }
    return new LocalDate(y, m, d);
  }
  static LocalDate of(int y, Month m, int d) { return of(y, m.getValue(), d); }
  static LocalDate ofYearDay(int y, int n) {
    ChronoField.YEAR.checkValidValue(y);
    ChronoField.DAY_OF_YEAR.checkValidValue(n);
    if (n == 366 && !leap$(y)) throw new DateTimeException("Invalid date 'DayOfYear 366' as '" + y + "' is not a leap year");
    int m = 1;
    int left = n;
    while (left > length$(y, m)) { left -= length$(y, m); m++; }
    return new LocalDate(y, m, left);
  }
  static LocalDate ofEpochDay(long epochDay) {
    ChronoField.EPOCH_DAY.checkValidValue(epochDay);
    long zero = epochDay + 719528L - 60L;
    long adjust = 0L;
    if (zero < 0L) {
      long cycles = (zero + 1L) / 146097L - 1L;
      adjust = cycles * 400L;
      zero += -cycles * 146097L;
    }
    long y = (400L * zero + 591L) / 146097L;
    long doy = zero - (365L * y + y / 4L - y / 100L + y / 400L);
    if (doy < 0L) {
      y--;
      doy = zero - (365L * y + y / 4L - y / 100L + y / 400L);
    }
    y += adjust;
    int marchDay = (int) doy;
    int marchMonth = (marchDay * 5 + 2) / 153;
    int m = marchMonth + 3;
    if (m > 12) { m -= 12; y++; }
    return new LocalDate((int) y, m, marchDay - (marchMonth * 306 + 5) / 10 + 1);
  }
  static LocalDate ofInstant(Instant i, ZoneId z) { return LocalDateTime.ofInstant(i, z).toLocalDate(); }
  static LocalDate now() { return LocalDateTime.now().toLocalDate(); }
  static LocalDate now(ZoneId z) { return LocalDateTime.now(z).toLocalDate(); }
  static LocalDate now(Clock c) { return LocalDateTime.now(c).toLocalDate(); }
  static LocalDate parse(CharSequence s) { return parse(s, DateTimeFormatter.ISO_LOCAL_DATE); }
  static LocalDate parse(CharSequence s, DateTimeFormatter f) { return f.parse(s, t -> LocalDate.from(t)); }
  static LocalDate from(TemporalAccessor t) {
    if (t instanceof LocalDate d) return d;
    if (t instanceof LocalDateTime d) return d.date;
    if (t instanceof ZonedDateTime d) return d.local.date;
    if (t instanceof OffsetDateTime d) return d.local.date;
    if (t instanceof Parsed$ p && p.date != null) return p.date;
    throw new DateTimeException("Unable to obtain LocalDate from TemporalAccessor: " + t + " of type " + t.getClass().getName());
  }
  static LocalDate resolve$(long y, int m, int d) { return new LocalDate(ChronoField.YEAR.checkValidIntValue(y), m, Math.min(d, length$((int) y, m))); }

  public int getYear() { return year; }
  public int getMonthValue() { return month; }
  public Month getMonth() { return Month.of(month); }
  public int getDayOfMonth() { return day; }
  public int getDayOfYear() { return getMonth().firstDayOfYear(isLeapYear()) + day - 1; }
  public DayOfWeek getDayOfWeek() { return DayOfWeek.of((int) Math.floorMod(toEpochDay() + 3L, 7L) + 1); }
  public boolean isLeapYear() { return leap$(year); }
  public int lengthOfMonth() { return length$(year, month); }
  public int lengthOfYear() { return isLeapYear() ? 366 : 365; }
  public ValueRange range(TemporalField f) {
    if (f == ChronoField.DAY_OF_MONTH) return ValueRange.of(1L, lengthOfMonth());
    if (f == ChronoField.DAY_OF_YEAR) return ValueRange.of(1L, lengthOfYear());
    return ((ChronoField) f).range();
  }
  public long toEpochDay() {
    long y = year;
    long m = month;
    long total = 365L * y;
    if (y >= 0) total += (y + 3L) / 4L - (y + 99L) / 100L + (y + 399L) / 400L;
    else total -= y / -4L - y / -100L + y / -400L;
    total += (367L * m - 362L) / 12L;
    total += day - 1;
    if (m > 2) total -= isLeapYear() ? 1L : 2L;
    return total - 719528L;
  }
  public long toEpochSecond(LocalTime t, ZoneOffset o) { return toEpochDay() * 86400L + t.toSecondOfDay() - o.getTotalSeconds(); }
  long months$() { return year * 12L + month - 1L; }

  public boolean isSupported(TemporalField f) { return f.isDateBased(); }
  public boolean isSupported(TemporalUnit u) { return ((ChronoUnit) u).isDateBased(); }
  public long getLong(TemporalField f) {
    if (f instanceof IsoField$ i) return i.of$(this);
    switch ((ChronoField) f) {
      case DAY_OF_WEEK: return getDayOfWeek().getValue();
      case ALIGNED_DAY_OF_WEEK_IN_MONTH: return (day - 1) % 7 + 1;
      case ALIGNED_DAY_OF_WEEK_IN_YEAR: return (getDayOfYear() - 1) % 7 + 1;
      case DAY_OF_MONTH: return day;
      case DAY_OF_YEAR: return getDayOfYear();
      case EPOCH_DAY: return toEpochDay();
      case ALIGNED_WEEK_OF_MONTH: return (day - 1) / 7 + 1;
      case ALIGNED_WEEK_OF_YEAR: return (getDayOfYear() - 1) / 7 + 1;
      case MONTH_OF_YEAR: return month;
      case PROLEPTIC_MONTH: return months$();
      case YEAR_OF_ERA: return year >= 1 ? year : 1 - year;
      case YEAR: return year;
      case ERA: return year >= 1 ? 1 : 0;
      default: throw Text$.field(f);
    }
  }
  public LocalDate with(TemporalAdjuster a) { return a instanceof LocalDate d ? d : (LocalDate) a.adjustInto(this); }
  public LocalDate with(TemporalField f, long v) {
    if (f instanceof IsoField$ i) return plusDays((v - i.of$(this)) * (f == IsoField$.WEEK_OF_WEEK_BASED_YEAR ? 7L : 1L));
    ((ChronoField) f).checkValidValue(v);
    switch ((ChronoField) f) {
      case DAY_OF_WEEK: return plusDays(v - getDayOfWeek().getValue());
      case DAY_OF_MONTH: return withDayOfMonth((int) v);
      case DAY_OF_YEAR: return withDayOfYear((int) v);
      case EPOCH_DAY: return ofEpochDay(v);
      case MONTH_OF_YEAR: return withMonth((int) v);
      case PROLEPTIC_MONTH: return plusMonths(v - months$());
      case YEAR: return withYear((int) v);
      case YEAR_OF_ERA: return withYear((int) (year >= 1 ? v : 1 - v));
      case ALIGNED_WEEK_OF_YEAR: case ALIGNED_WEEK_OF_MONTH: return plusWeeks(v - getLong(f));
      default: throw Text$.field(f);
    }
  }
  public LocalDate withYear(int y) { return resolve$(y, month, day); }
  public LocalDate withMonth(int m) { ChronoField.MONTH_OF_YEAR.checkValidValue(m); return resolve$(year, m, day); }
  public LocalDate withDayOfMonth(int d) { return of(year, month, d); }
  public LocalDate withDayOfYear(int n) { return ofYearDay(year, n); }

  public LocalDate plus(TemporalAmount a) { return (LocalDate) a.addTo(this); }
  public LocalDate minus(TemporalAmount a) { return (LocalDate) a.subtractFrom(this); }
  public LocalDate plus(long n, TemporalUnit unit) {
    if (unit == ChronoUnit.DAYS) return plusDays(n);
    if (unit == ChronoUnit.WEEKS) return plusWeeks(n);
    long months = ((ChronoUnit) unit).months$();
    if (months == 0L) throw Text$.unit(unit);
    return plusMonths(Math.multiplyExact(n, months));
  }
  public LocalDate minus(long n, TemporalUnit unit) { return plus(-n, unit); }
  public LocalDate plusDays(long n) { return n == 0L ? this : ofEpochDay(toEpochDay() + n); }
  public LocalDate plusWeeks(long n) { return plusDays(Math.multiplyExact(n, 7L)); }
  public LocalDate plusMonths(long n) {
    if (n == 0L) return this;
    long t = Math.addExact(months$(), n);
    return resolve$(Math.floorDiv(t, 12L), (int) Math.floorMod(t, 12L) + 1, day);
  }
  public LocalDate plusYears(long n) { return n == 0L ? this : resolve$(year + n, month, day); }
  public LocalDate minusDays(long n) { return plusDays(-n); }
  public LocalDate minusWeeks(long n) { return plusWeeks(-n); }
  public LocalDate minusMonths(long n) { return plusMonths(-n); }
  public LocalDate minusYears(long n) { return plusYears(-n); }
  public Temporal adjustInto(Temporal t) { return t.with(ChronoField.EPOCH_DAY, toEpochDay()); }

  public long until(Temporal end, TemporalUnit unit) {
    LocalDate e = from(end);
    if (unit == ChronoUnit.DAYS) return e.toEpochDay() - toEpochDay();
    if (unit == ChronoUnit.WEEKS) return (e.toEpochDay() - toEpochDay()) / 7L;
    long months = ((ChronoUnit) unit).months$();
    if (months == 0L) throw Text$.unit(unit);
    return ((e.months$() * 32L + e.day) - (months$() * 32L + day)) / 32L / months;
  }
  public Period until(LocalDate e) {
    long total = e.months$() - months$();
    int days = e.day - day;
    if (total > 0 && days < 0) {
      total--;
      days = (int) (e.toEpochDay() - plusMonths(total).toEpochDay());
    } else if (total < 0 && days > 0) {
      total++;
      days -= e.lengthOfMonth();
    }
    return new Period((int) (total / 12L), (int) (total % 12L), days);
  }
  public Stream<LocalDate> datesUntil(LocalDate end) {
    long a = toEpochDay();
    long b = end.toEpochDay();
    if (b < a) throw new IllegalArgumentException(end + " < " + this);
    return LongStream.range(a, b).mapToObj(n -> LocalDate.ofEpochDay(n));
  }
  public LocalDateTime atStartOfDay() { return new LocalDateTime(this, LocalTime.MIDNIGHT); }
  public ZonedDateTime atStartOfDay(ZoneId z) { return ZonedDateTime.of(atStartOfDay(), z); }
  public LocalDateTime atTime(LocalTime t) { return new LocalDateTime(this, t); }
  public LocalDateTime atTime(int h, int m) { return atTime(LocalTime.of(h, m)); }
  public LocalDateTime atTime(int h, int m, int s) { return atTime(LocalTime.of(h, m, s)); }
  public LocalDateTime atTime(int h, int m, int s, int n) { return atTime(LocalTime.of(h, m, s, n)); }
  public String format(DateTimeFormatter f) { return f.format(this); }
  public boolean isBefore(LocalDate d) { return compareTo(d) < 0; }
  public boolean isAfter(LocalDate d) { return compareTo(d) > 0; }
  public boolean isEqual(LocalDate d) { return compareTo(d) == 0; }
  public int compareTo(LocalDate d) { return year != d.year ? year - d.year : month != d.month ? month - d.month : day - d.day; }
  public boolean equals(Object o) { return o instanceof LocalDate d && compareTo(d) == 0; }
  public int hashCode() { return (year & 0xFFFFF800) ^ ((year << 11) + (month << 6) + day); }
  public String toString() { return (year > 9999 ? "+" : "") + Text$.pad(year, 4) + (month < 10 ? "-0" : "-") + month + (day < 10 ? "-0" : "-") + day; }
}

class LocalTime implements Temporal, TemporalAdjuster, Comparable<LocalTime> {
  public static final LocalTime MIN = new LocalTime(0, 0, 0, 0);
  public static final LocalTime MAX = new LocalTime(23, 59, 59, 999999999);
  public static final LocalTime MIDNIGHT = MIN;
  public static final LocalTime NOON = new LocalTime(12, 0, 0, 0);
  final int hour;
  final int minute;
  final int second;
  final int nano;
  LocalTime(int h, int m, int s, int n) { hour = h; minute = m; second = s; nano = n; }
  static LocalTime of(int h, int m, int s, int n) {
    ChronoField.HOUR_OF_DAY.checkValidValue(h);
    ChronoField.MINUTE_OF_HOUR.checkValidValue(m);
    ChronoField.SECOND_OF_MINUTE.checkValidValue(s);
    ChronoField.NANO_OF_SECOND.checkValidValue(n);
    return new LocalTime(h, m, s, n);
  }
  static LocalTime of(int h, int m) { return of(h, m, 0, 0); }
  static LocalTime of(int h, int m, int s) { return of(h, m, s, 0); }
  static LocalTime ofSecondOfDay(long s) { ChronoField.SECOND_OF_DAY.checkValidValue(s); return ofNanoOfDay(s * 1000000000L); }
  static LocalTime ofNanoOfDay(long n) {
    ChronoField.NANO_OF_DAY.checkValidValue(n);
    long s = n / 1000000000L;
    return new LocalTime((int) (s / 3600L), (int) (s / 60L % 60L), (int) (s % 60L), (int) (n % 1000000000L));
  }
  static LocalTime now() { return LocalDateTime.now().time; }
  static LocalTime now(ZoneId z) { return LocalDateTime.now(z).time; }
  static LocalTime now(Clock c) { return LocalDateTime.now(c).time; }
  static LocalTime parse(CharSequence s) { return parse(s, DateTimeFormatter.ISO_LOCAL_TIME); }
  static LocalTime parse(CharSequence s, DateTimeFormatter f) { return f.parse(s, t -> LocalTime.from(t)); }
  static LocalTime from(TemporalAccessor t) {
    if (t instanceof LocalTime x) return x;
    if (t instanceof LocalDateTime d) return d.time;
    if (t instanceof ZonedDateTime d) return d.local.time;
    if (t instanceof OffsetDateTime d) return d.local.time;
    if (t instanceof Parsed$ p && p.time != null) return p.time;
    throw new DateTimeException("Unable to obtain LocalTime from TemporalAccessor: " + t + " of type " + t.getClass().getName());
  }
  public int getHour() { return hour; }
  public int getMinute() { return minute; }
  public int getSecond() { return second; }
  public int getNano() { return nano; }
  public int toSecondOfDay() { return hour * 3600 + minute * 60 + second; }
  public long toNanoOfDay() { return toSecondOfDay() * 1000000000L + nano; }
  public boolean isSupported(TemporalField f) { return f instanceof ChronoField c && c.isTimeBased(); }
  public boolean isSupported(TemporalUnit u) { return ((ChronoUnit) u).isTimeBased(); }
  public long getLong(TemporalField f) {
    if (!(f instanceof ChronoField)) throw Text$.field(f);
    switch ((ChronoField) f) {
      case NANO_OF_SECOND: return nano;
      case NANO_OF_DAY: return toNanoOfDay();
      case MICRO_OF_SECOND: return nano / 1000;
      case MICRO_OF_DAY: return toNanoOfDay() / 1000L;
      case MILLI_OF_SECOND: return nano / 1000000;
      case MILLI_OF_DAY: return toNanoOfDay() / 1000000L;
      case SECOND_OF_MINUTE: return second;
      case SECOND_OF_DAY: return toSecondOfDay();
      case MINUTE_OF_HOUR: return minute;
      case MINUTE_OF_DAY: return hour * 60 + minute;
      case HOUR_OF_AMPM: return hour % 12;
      case CLOCK_HOUR_OF_AMPM: return hour % 12 == 0 ? 12 : hour % 12;
      case HOUR_OF_DAY: return hour;
      case CLOCK_HOUR_OF_DAY: return hour == 0 ? 24 : hour;
      case AMPM_OF_DAY: return hour / 12;
      default: throw Text$.field(f);
    }
  }
  public LocalTime with(TemporalAdjuster a) { return a instanceof LocalTime t ? t : (LocalTime) a.adjustInto(this); }
  public LocalTime with(TemporalField f, long v) {
    ((ChronoField) f).checkValidValue(v);
    switch ((ChronoField) f) {
      case NANO_OF_SECOND: return withNano((int) v);
      case NANO_OF_DAY: return ofNanoOfDay(v);
      case MICRO_OF_SECOND: return withNano((int) v * 1000);
      case MILLI_OF_SECOND: return withNano((int) v * 1000000);
      case SECOND_OF_MINUTE: return withSecond((int) v);
      case SECOND_OF_DAY: return plusSeconds(v - toSecondOfDay());
      case MINUTE_OF_HOUR: return withMinute((int) v);
      case MINUTE_OF_DAY: return plusMinutes(v - (hour * 60 + minute));
      case HOUR_OF_DAY: return withHour((int) v);
      default: throw Text$.field(f);
    }
  }
  public LocalTime withHour(int h) { return of(h, minute, second, nano); }
  public LocalTime withMinute(int m) { return of(hour, m, second, nano); }
  public LocalTime withSecond(int s) { return of(hour, minute, s, nano); }
  public LocalTime withNano(int n) { return of(hour, minute, second, n); }
  public LocalTime truncatedTo(TemporalUnit unit) {
    ChronoUnit u = (ChronoUnit) unit;
    if (u.compareTo(ChronoUnit.DAYS) > 0) throw new UnsupportedTemporalTypeException("Unit is too large to be used for truncation");
    long n = toNanoOfDay();
    return ofNanoOfDay(n / u.length$() * u.length$() % 86400000000000L);
  }
  public LocalTime plus(TemporalAmount a) { return (LocalTime) a.addTo(this); }
  public LocalTime minus(TemporalAmount a) { return (LocalTime) a.subtractFrom(this); }
  public LocalTime plus(long n, TemporalUnit unit) {
    ChronoUnit u = (ChronoUnit) unit;
    if (!u.isTimeBased()) throw Text$.unit(unit);
    long day = 86400000000000L;
    return ofNanoOfDay(Math.floorMod(toNanoOfDay() + n % (day / u.length$()) * u.length$(), day));
  }
  public LocalTime minus(long n, TemporalUnit unit) { return plus(-n, unit); }
  public LocalTime plusHours(long n) { return plus(n, ChronoUnit.HOURS); }
  public LocalTime plusMinutes(long n) { return plus(n, ChronoUnit.MINUTES); }
  public LocalTime plusSeconds(long n) { return plus(n, ChronoUnit.SECONDS); }
  public LocalTime plusNanos(long n) { return plus(n, ChronoUnit.NANOS); }
  public LocalTime minusHours(long n) { return plusHours(-n); }
  public LocalTime minusMinutes(long n) { return plusMinutes(-n); }
  public LocalTime minusSeconds(long n) { return plusSeconds(-n); }
  public LocalTime minusNanos(long n) { return plusNanos(-n); }
  public Temporal adjustInto(Temporal t) { return t.with(ChronoField.NANO_OF_DAY, toNanoOfDay()); }
  public long until(Temporal end, TemporalUnit unit) {
    ChronoUnit u = (ChronoUnit) unit;
    if (!u.isTimeBased()) throw Text$.unit(unit);
    return (from(end).toNanoOfDay() - toNanoOfDay()) / u.length$();
  }
  public LocalDateTime atDate(LocalDate d) { return new LocalDateTime(d, this); }
  public String format(DateTimeFormatter f) { return f.format(this); }
  public boolean isBefore(LocalTime t) { return compareTo(t) < 0; }
  public boolean isAfter(LocalTime t) { return compareTo(t) > 0; }
  public int compareTo(LocalTime t) { return Long.compare(toNanoOfDay(), t.toNanoOfDay()); }
  public boolean equals(Object o) { return o instanceof LocalTime t && compareTo(t) == 0; }
  public int hashCode() { return Long.hashCode(toNanoOfDay()); }
  public String toString() {
    String s = (hour < 10 ? "0" : "") + hour + (minute < 10 ? ":0" : ":") + minute;
    return second == 0 && nano == 0 ? s : s + (second < 10 ? ":0" : ":") + second + Text$.fraction(nano);
  }
}

class LocalDateTime implements Temporal, TemporalAdjuster, Comparable<LocalDateTime> {
  public static final LocalDateTime MIN = new LocalDateTime(LocalDate.MIN, LocalTime.MIN);
  public static final LocalDateTime MAX = new LocalDateTime(LocalDate.MAX, LocalTime.MAX);
  final LocalDate date;
  final LocalTime time;
  LocalDateTime(LocalDate d, LocalTime t) { date = d; time = t; }
  static LocalDateTime of(LocalDate d, LocalTime t) { return new LocalDateTime(d, t); }
  static LocalDateTime of(int y, int mo, int d, int h, int mi) { return new LocalDateTime(LocalDate.of(y, mo, d), LocalTime.of(h, mi)); }
  static LocalDateTime of(int y, int mo, int d, int h, int mi, int s) { return new LocalDateTime(LocalDate.of(y, mo, d), LocalTime.of(h, mi, s)); }
  static LocalDateTime of(int y, int mo, int d, int h, int mi, int s, int n) { return new LocalDateTime(LocalDate.of(y, mo, d), LocalTime.of(h, mi, s, n)); }
  static LocalDateTime of(int y, Month mo, int d, int h, int mi) { return new LocalDateTime(LocalDate.of(y, mo, d), LocalTime.of(h, mi)); }
  static LocalDateTime of(int y, Month mo, int d, int h, int mi, int s) { return new LocalDateTime(LocalDate.of(y, mo, d), LocalTime.of(h, mi, s)); }
  static LocalDateTime ofEpochSecond(long s, int nano, ZoneOffset o) {
    long local = s + o.getTotalSeconds();
    return new LocalDateTime(LocalDate.ofEpochDay(Math.floorDiv(local, 86400L)), LocalTime.ofNanoOfDay(Math.floorMod(local, 86400L) * 1000000000L + nano));
  }
  static LocalDateTime ofInstant(Instant i, ZoneId z) { return ofEpochSecond(i.seconds, i.nanos, z.offsetAt$(i.seconds)); }
  static LocalDateTime now() { return ofInstant(Instant.now(), ZoneId.systemDefault()); }
  static LocalDateTime now(ZoneId z) { return ofInstant(Instant.now(), z); }
  static LocalDateTime now(Clock c) { return ofInstant(c.instant(), c.getZone()); }
  static LocalDateTime parse(CharSequence s) { return parse(s, DateTimeFormatter.ISO_LOCAL_DATE_TIME); }
  static LocalDateTime parse(CharSequence s, DateTimeFormatter f) { return f.parse(s, t -> LocalDateTime.from(t)); }
  static LocalDateTime from(TemporalAccessor t) {
    if (t instanceof LocalDateTime d) return d;
    if (t instanceof ZonedDateTime d) return d.local;
    if (t instanceof OffsetDateTime d) return d.local;
    if (t instanceof Parsed$ p && p.date != null && p.time != null) return new LocalDateTime(p.date, p.time);
    throw new DateTimeException("Unable to obtain LocalDateTime from TemporalAccessor: " + t + " of type " + t.getClass().getName());
  }
  public LocalDate toLocalDate() { return date; }
  public LocalTime toLocalTime() { return time; }
  public int getYear() { return date.year; }
  public int getMonthValue() { return date.month; }
  public Month getMonth() { return date.getMonth(); }
  public int getDayOfMonth() { return date.day; }
  public int getDayOfYear() { return date.getDayOfYear(); }
  public DayOfWeek getDayOfWeek() { return date.getDayOfWeek(); }
  public int getHour() { return time.hour; }
  public int getMinute() { return time.minute; }
  public int getSecond() { return time.second; }
  public int getNano() { return time.nano; }
  public boolean isSupported(TemporalField f) { return f.isDateBased() || time.isSupported(f); }
  public long getLong(TemporalField f) { return f.isDateBased() ? date.getLong(f) : time.getLong(f); }
  LocalDateTime with$(LocalDate d, LocalTime t) { return new LocalDateTime(d, t); }
  public LocalDateTime with(TemporalAdjuster a) {
    if (a instanceof LocalDate d) return with$(d, time);
    if (a instanceof LocalTime t) return with$(date, t);
    return (LocalDateTime) a.adjustInto(this);
  }
  public LocalDateTime with(TemporalField f, long v) { return f.isDateBased() ? with$(date.with(f, v), time) : with$(date, time.with(f, v)); }
  public LocalDateTime withYear(int n) { return with$(date.withYear(n), time); }
  public LocalDateTime withMonth(int n) { return with$(date.withMonth(n), time); }
  public LocalDateTime withDayOfMonth(int n) { return with$(date.withDayOfMonth(n), time); }
  public LocalDateTime withDayOfYear(int n) { return with$(date.withDayOfYear(n), time); }
  public LocalDateTime withHour(int n) { return with$(date, time.withHour(n)); }
  public LocalDateTime withMinute(int n) { return with$(date, time.withMinute(n)); }
  public LocalDateTime withSecond(int n) { return with$(date, time.withSecond(n)); }
  public LocalDateTime withNano(int n) { return with$(date, time.withNano(n)); }
  public LocalDateTime truncatedTo(TemporalUnit u) { return with$(date, time.truncatedTo(u)); }
  public LocalDateTime plus(TemporalAmount a) { return (LocalDateTime) a.addTo(this); }
  public LocalDateTime minus(TemporalAmount a) { return (LocalDateTime) a.subtractFrom(this); }
  public LocalDateTime plus(long n, TemporalUnit unit) {
    ChronoUnit u = (ChronoUnit) unit;
    if (!u.isTimeBased()) return with$(date.plus(n, unit), time);
    long day = 86400000000000L;
    long perDay = day / u.length$();
    long total = time.toNanoOfDay() + n % perDay * u.length$();
    return with$(date.plusDays(n / perDay + Math.floorDiv(total, day)), LocalTime.ofNanoOfDay(Math.floorMod(total, day)));
  }
  public LocalDateTime minus(long n, TemporalUnit unit) { return plus(-n, unit); }
  public LocalDateTime plusYears(long n) { return with$(date.plusYears(n), time); }
  public LocalDateTime plusMonths(long n) { return with$(date.plusMonths(n), time); }
  public LocalDateTime plusWeeks(long n) { return with$(date.plusWeeks(n), time); }
  public LocalDateTime plusDays(long n) { return with$(date.plusDays(n), time); }
  public LocalDateTime plusHours(long n) { return plus(n, ChronoUnit.HOURS); }
  public LocalDateTime plusMinutes(long n) { return plus(n, ChronoUnit.MINUTES); }
  public LocalDateTime plusSeconds(long n) { return plus(n, ChronoUnit.SECONDS); }
  public LocalDateTime plusNanos(long n) { return plus(n, ChronoUnit.NANOS); }
  public LocalDateTime minusYears(long n) { return plusYears(-n); }
  public LocalDateTime minusMonths(long n) { return plusMonths(-n); }
  public LocalDateTime minusWeeks(long n) { return plusWeeks(-n); }
  public LocalDateTime minusDays(long n) { return plusDays(-n); }
  public LocalDateTime minusHours(long n) { return plusHours(-n); }
  public LocalDateTime minusMinutes(long n) { return plusMinutes(-n); }
  public LocalDateTime minusSeconds(long n) { return plusSeconds(-n); }
  public LocalDateTime minusNanos(long n) { return plusNanos(-n); }
  public Temporal adjustInto(Temporal t) { return t.with(ChronoField.EPOCH_DAY, date.toEpochDay()).with(ChronoField.NANO_OF_DAY, time.toNanoOfDay()); }
  public long until(Temporal end, TemporalUnit unit) {
    LocalDateTime e = from(end);
    ChronoUnit u = (ChronoUnit) unit;
    if (u.isTimeBased()) {
      long days = date.until(e.date, ChronoUnit.DAYS);
      long nanos = e.time.toNanoOfDay() - time.toNanoOfDay();
      if (days > 0 && nanos < 0) { days--; nanos += 86400000000000L; }
      else if (days < 0 && nanos > 0) { days++; nanos -= 86400000000000L; }
      return Math.addExact(Math.multiplyExact(days, 86400000000000L / u.length$()), nanos / u.length$());
    }
    LocalDate to = e.date;
    if (to.isAfter(date) && e.time.isBefore(time)) to = to.minusDays(1);
    else if (to.isBefore(date) && e.time.isAfter(time)) to = to.plusDays(1);
    return date.until(to, unit);
  }
  public ZonedDateTime atZone(ZoneId z) { return ZonedDateTime.of(this, z); }
  public OffsetDateTime atOffset(ZoneOffset o) { return new OffsetDateTime(this, o); }
  public long toEpochSecond(ZoneOffset o) { return date.toEpochDay() * 86400L + time.toSecondOfDay() - o.getTotalSeconds(); }
  public Instant toInstant(ZoneOffset o) { return Instant.ofEpochSecond(toEpochSecond(o), time.nano); }
  public String format(DateTimeFormatter f) { return f.format(this); }
  public boolean isBefore(LocalDateTime d) { return compareTo(d) < 0; }
  public boolean isAfter(LocalDateTime d) { return compareTo(d) > 0; }
  public boolean isEqual(LocalDateTime d) { return compareTo(d) == 0; }
  public int compareTo(LocalDateTime d) { int c = date.compareTo(d.date); return c != 0 ? c : time.compareTo(d.time); }
  public boolean equals(Object o) { return o instanceof LocalDateTime d && compareTo(d) == 0; }
  public int hashCode() { return date.hashCode() ^ time.hashCode(); }
  public String toString() { return date + "T" + time; }
}

class Instant implements Temporal, Comparable<Instant> {
  public static final Instant EPOCH = new Instant(0L, 0);
  public static final Instant MIN = new Instant(-31557014167219200L, 0);
  public static final Instant MAX = new Instant(31556889864403199L, 999999999);
  final long seconds;
  final int nanos;
  Instant(long s, int n) { seconds = s; nanos = n; }
  static Instant ofEpochSecond(long s, long adjust) { return new Instant(Math.addExact(s, Math.floorDiv(adjust, 1000000000L)), (int) Math.floorMod(adjust, 1000000000L)); }
  static Instant ofEpochSecond(long s) { return new Instant(s, 0); }
  static Instant ofEpochMilli(long n) { return new Instant(Math.floorDiv(n, 1000L), (int) Math.floorMod(n, 1000L) * 1000000); }
  static Instant now() { return new Instant(Native$.epochSecond(), Native$.epochNano() / 1000 * 1000); }
  static Instant now(Clock c) { return c.instant(); }
  static Instant from(TemporalAccessor t) {
    if (t instanceof Instant i) return i;
    if (t instanceof ZonedDateTime z) return z.toInstant();
    if (t instanceof OffsetDateTime z) return z.toInstant();
    if (t instanceof Parsed$ p && p.date != null && p.time != null && p.zone != null) return ZonedDateTime.of(new LocalDateTime(p.date, p.time), p.zone).toInstant();
    throw new DateTimeException("Unable to obtain Instant from TemporalAccessor: " + t + " of type " + t.getClass().getName());
  }
  static Instant parse(CharSequence s) { return DateTimeFormatter.ISO_INSTANT.parse(s, t -> Instant.from(t)); }
  public long getEpochSecond() { return seconds; }
  public int getNano() { return nanos; }
  public long toEpochMilli() { return Math.addExact(Math.multiplyExact(seconds, 1000L), (long) (nanos / 1000000)); }
  public boolean isSupported(TemporalField f) { return f == ChronoField.INSTANT_SECONDS || f == ChronoField.NANO_OF_SECOND || f == ChronoField.MICRO_OF_SECOND || f == ChronoField.MILLI_OF_SECOND; }
  public long getLong(TemporalField f) {
    if (f == ChronoField.INSTANT_SECONDS) return seconds;
    if (f == ChronoField.NANO_OF_SECOND) return nanos;
    if (f == ChronoField.MICRO_OF_SECOND) return nanos / 1000;
    if (f == ChronoField.MILLI_OF_SECOND) return nanos / 1000000;
    throw Text$.field(f);
  }
  public Instant with(TemporalField f, long v) {
    if (f == ChronoField.INSTANT_SECONDS) return new Instant(v, nanos);
    if (f == ChronoField.NANO_OF_SECOND) return new Instant(seconds, (int) v);
    if (f == ChronoField.MILLI_OF_SECOND) return new Instant(seconds, (int) v * 1000000);
    throw Text$.field(f);
  }
  public Instant plus(TemporalAmount a) { return (Instant) a.addTo(this); }
  public Instant minus(TemporalAmount a) { return (Instant) a.subtractFrom(this); }
  public Instant plus(long n, TemporalUnit unit) {
    ChronoUnit u = (ChronoUnit) unit;
    if (u.compareTo(ChronoUnit.DAYS) > 0) throw Text$.unit(unit);
    Duration d = Duration.of(n, unit);
    return ofEpochSecond(Math.addExact(seconds, d.seconds), (long) nanos + d.nanos);
  }
  public Instant minus(long n, TemporalUnit unit) { return plus(-n, unit); }
  public Instant plusSeconds(long n) { return new Instant(Math.addExact(seconds, n), nanos); }
  public Instant plusMillis(long n) { return plus(n, ChronoUnit.MILLIS); }
  public Instant plusNanos(long n) { return plus(n, ChronoUnit.NANOS); }
  public Instant minusSeconds(long n) { return plusSeconds(-n); }
  public Instant minusMillis(long n) { return plusMillis(-n); }
  public Instant minusNanos(long n) { return plusNanos(-n); }
  public Instant truncatedTo(TemporalUnit unit) {
    long dur = ((ChronoUnit) unit).length$();
    long nod = Math.floorMod(seconds, 86400L) * 1000000000L + nanos;
    return plusNanos(nod / dur * dur - nod);
  }
  public long until(Temporal end, TemporalUnit unit) {
    Instant e = from(end);
    ChronoUnit u = (ChronoUnit) unit;
    if (u.compareTo(ChronoUnit.DAYS) > 0) throw Text$.unit(unit);
    if (u.secs == 0L) return Math.addExact(Math.multiplyExact(e.seconds - seconds, 1000000000L / u.nanos), (long) ((e.nanos - nanos) / u.nanos));
    long secs = e.seconds - seconds;
    if (secs > 0 && e.nanos < nanos) secs--;
    else if (secs < 0 && e.nanos > nanos) secs++;
    return secs / u.secs;
  }
  public ZonedDateTime atZone(ZoneId z) { return ZonedDateTime.ofInstant(this, z); }
  public OffsetDateTime atOffset(ZoneOffset o) { return OffsetDateTime.ofInstant(this, o); }
  public boolean isBefore(Instant i) { return compareTo(i) < 0; }
  public boolean isAfter(Instant i) { return compareTo(i) > 0; }
  public int compareTo(Instant i) { int c = Long.compare(seconds, i.seconds); return c != 0 ? c : nanos - i.nanos; }
  public boolean equals(Object o) { return o instanceof Instant i && i.seconds == seconds && i.nanos == nanos; }
  public int hashCode() { return Long.hashCode(seconds) + 51 * nanos; }
  public String toString() {
    LocalDateTime d = LocalDateTime.ofEpochSecond(seconds, nanos, ZoneOffset.UTC);
    return d.date + "T" + Text$.pad(d.time.hour, 2) + ":" + Text$.pad(d.time.minute, 2) + ":" + Text$.pad(d.time.second, 2) + Text$.fraction(nanos) + "Z";
  }
}

class ZoneId {
  final String id;
  ZoneId(String id) { this.id = id; }
  static ZoneId of(String id) {
    if (id.equals("Z") || id.startsWith("+") || id.startsWith("-")) return ZoneOffset.of(id);
    if (id.length() < 2) throw new DateTimeException("Invalid ID for region-based ZoneId, invalid format: " + id);
    for (String prefix : new String[] { "UTC", "GMT", "UT" }) {
      if (id.equals(prefix)) return new ZoneId(id);
      if (id.startsWith(prefix + "+") || id.startsWith(prefix + "-")) {
        ZoneOffset o = ZoneOffset.of(id.substring(prefix.length()));
        return new PrefixedZone$(o.total == 0 ? prefix : prefix + o.id, o);
      }
    }
    if (Native$.zoneOffset(id, 0L) == null) throw new ZoneRulesException("Unknown time-zone ID: " + id);
    return new ZoneId(id);
  }
  static ZoneId ofOffset(String prefix, ZoneOffset o) { return prefix.isEmpty() ? o : new PrefixedZone$(o.total == 0 ? prefix : prefix + o.id, o); }
  static ZoneId systemDefault() { return new ZoneId(Native$.zoneName()); }
  static ZoneId from(TemporalAccessor t) {
    if (t instanceof ZonedDateTime z) return z.zone;
    if (t instanceof OffsetDateTime z) return z.offset;
    if (t instanceof Parsed$ p && p.zone != null) return p.zone;
    throw new DateTimeException("Unable to obtain ZoneId from TemporalAccessor: " + t + " of type " + t.getClass().getName());
  }
  public String getId() { return id; }
  public ZoneRules getRules() { return new ZoneRules(this); }
  public ZoneId normalized() { return this instanceof ZoneOffset ? this : id.equals("UTC") || id.equals("GMT") ? ZoneOffset.UTC : this; }
  ZoneOffset offsetAt$(long epochSecond) {
    Object o = Native$.zoneOffset(id, epochSecond);
    return o == null ? ZoneOffset.UTC : ZoneOffset.ofTotalSeconds((Integer) o);
  }
  /** The offset of the local time `d`, and through `shift[0]` the seconds a gap moves it on by. */
  ZoneOffset offsetOf$(LocalDateTime d, long[] shift) {
    long local = d.toEpochSecond(ZoneOffset.UTC);
    ZoneOffset before = offsetAt$(local - 86400L);
    ZoneOffset after = offsetAt$(local + 86400L);
    if (offsetAt$(local - before.total).total == before.total) return before;
    if (offsetAt$(local - after.total).total == after.total) return after;
    shift[0] = after.total - before.total;
    return after;
  }
  public boolean equals(Object o) { return o instanceof ZoneId z && z.id.equals(id); }
  public int hashCode() { return id.hashCode(); }
  public String toString() { return id; }
}

class PrefixedZone$ extends ZoneId {
  final ZoneOffset fixed;
  PrefixedZone$(String id, ZoneOffset fixed) { super(id); this.fixed = fixed; }
  ZoneOffset offsetAt$(long epochSecond) { return fixed; }
}

class ZoneRules {
  final ZoneId zone;
  ZoneRules(ZoneId z) { zone = z; }
  public ZoneOffset getOffset(Instant i) { return zone.offsetAt$(i.seconds); }
  public ZoneOffset getOffset(LocalDateTime d) { return zone.offsetOf$(d, new long[1]); }
  public boolean isFixedOffset() { return zone instanceof ZoneOffset || zone instanceof PrefixedZone$; }
}

class ZoneOffset extends ZoneId implements TemporalAccessor, Comparable<ZoneOffset> {
  public static final ZoneOffset UTC = new ZoneOffset(0);
  final int total;
  ZoneOffset(int total) { super(name$(total)); this.total = total; }
  static String name$(int total) {
    if (total == 0) return "Z";
    int t = Math.abs(total);
    String s = (total < 0 ? "-" : "+") + Text$.pad(t / 3600, 2) + ":" + Text$.pad(t / 60 % 60, 2);
    return t % 60 == 0 ? s : s + ":" + Text$.pad(t % 60, 2);
  }
  static ZoneOffset ofTotalSeconds(int s) {
    if (s < -64800 || s > 64800) throw new DateTimeException("Zone offset not in valid range: -18:00 to +18:00");
    return new ZoneOffset(s);
  }
  static ZoneOffset ofHours(int h) { return ofHoursMinutes(h, 0); }
  static ZoneOffset ofHoursMinutes(int h, int m) {
    if (h < -18 || h > 18) throw new DateTimeException("Zone offset hours not in valid range: value " + h + " is not in the range -18 to 18");
    return ofTotalSeconds(h * 3600 + m * 60);
  }
  static ZoneOffset of(String s) {
    if (s.equals("Z")) return UTC;
    String d = s.replace(":", "");
    boolean ok = d.length() == 2 || d.length() == 3 || d.length() == 5 || d.length() == 7;
    for (int i = 1; i < d.length(); i++) ok = ok && Character.isDigit(d.charAt(i));
    if (!ok) throw new DateTimeException("Invalid ID for ZoneOffset, invalid format: " + s);
    if (d.charAt(0) != '+' && d.charAt(0) != '-') throw new DateTimeException("Invalid ID for ZoneOffset, plus/minus not found when expected: " + s);
    int h = Integer.parseInt(d.length() == 2 ? d.substring(1) : d.substring(1, 3));
    int m = d.length() >= 5 ? Integer.parseInt(d.substring(3, 5)) : 0;
    int sec = d.length() == 7 ? Integer.parseInt(d.substring(5, 7)) : 0;
    int t = h * 3600 + m * 60 + sec;
    return ofTotalSeconds(d.charAt(0) == '-' ? -t : t);
  }
  ZoneOffset offsetAt$(long epochSecond) { return this; }
  public int getTotalSeconds() { return total; }
  public boolean isSupported(TemporalField f) { return f == ChronoField.OFFSET_SECONDS; }
  public long getLong(TemporalField f) { if (f != ChronoField.OFFSET_SECONDS) throw Text$.field(f); return total; }
  public int compareTo(ZoneOffset o) { return o.total - total; }
  public int hashCode() { return total; }
}

class ZonedDateTime implements Temporal, Comparable<ZonedDateTime> {
  final LocalDateTime local;
  final ZoneOffset offset;
  final ZoneId zone;
  ZonedDateTime(LocalDateTime d, ZoneOffset o, ZoneId z) { local = d; offset = o; zone = z; }
  static ZonedDateTime of(LocalDateTime d, ZoneId z) {
    long[] shift = new long[1];
    ZoneOffset o = z.offsetOf$(d, shift);
    return new ZonedDateTime(shift[0] == 0L ? d : d.plusSeconds(shift[0]), o, z);
  }
  static ZonedDateTime of(LocalDate d, LocalTime t, ZoneId z) { return of(new LocalDateTime(d, t), z); }
  static ZonedDateTime of(int y, int mo, int d, int h, int mi, int s, int n, ZoneId z) { return of(LocalDateTime.of(y, mo, d, h, mi, s, n), z); }
  static ZonedDateTime ofInstant(Instant i, ZoneId z) { ZoneOffset o = z.offsetAt$(i.seconds); return new ZonedDateTime(LocalDateTime.ofEpochSecond(i.seconds, i.nanos, o), o, z); }
  static ZonedDateTime now() { return ofInstant(Instant.now(), ZoneId.systemDefault()); }
  static ZonedDateTime now(ZoneId z) { return ofInstant(Instant.now(), z); }
  static ZonedDateTime now(Clock c) { return ofInstant(c.instant(), c.getZone()); }
  static ZonedDateTime parse(CharSequence s) { return parse(s, DateTimeFormatter.ISO_ZONED_DATE_TIME); }
  static ZonedDateTime parse(CharSequence s, DateTimeFormatter f) { return f.parse(s, t -> ZonedDateTime.from(t)); }
  static ZonedDateTime from(TemporalAccessor t) {
    if (t instanceof ZonedDateTime z) return z;
    if (t instanceof OffsetDateTime z) return z.toZonedDateTime();
    if (t instanceof Parsed$ p && p.date != null && p.time != null && p.zone != null) {
      LocalDateTime d = new LocalDateTime(p.date, p.time);
      return p.offset == null ? of(d, p.zone) : ofInstant(d.toInstant(p.offset), p.zone);
    }
    throw new DateTimeException("Unable to obtain ZonedDateTime from TemporalAccessor: " + t + " of type " + t.getClass().getName());
  }
  ZonedDateTime with$(LocalDateTime d) { return of(d, zone); }
  public LocalDateTime toLocalDateTime() { return local; }
  public LocalDate toLocalDate() { return local.date; }
  public LocalTime toLocalTime() { return local.time; }
  public ZoneId getZone() { return zone; }
  public ZoneOffset getOffset() { return offset; }
  public ZonedDateTime withZoneSameInstant(ZoneId z) { return ofInstant(toInstant(), z); }
  public ZonedDateTime withZoneSameLocal(ZoneId z) { return of(local, z); }
  public ZonedDateTime withFixedOffsetZone() { return new ZonedDateTime(local, offset, offset); }
  public OffsetDateTime toOffsetDateTime() { return new OffsetDateTime(local, offset); }
  public Instant toInstant() { return local.toInstant(offset); }
  public long toEpochSecond() { return local.toEpochSecond(offset); }
  public int getYear() { return local.date.year; }
  public int getMonthValue() { return local.date.month; }
  public Month getMonth() { return local.getMonth(); }
  public int getDayOfMonth() { return local.date.day; }
  public int getDayOfYear() { return local.getDayOfYear(); }
  public DayOfWeek getDayOfWeek() { return local.getDayOfWeek(); }
  public int getHour() { return local.time.hour; }
  public int getMinute() { return local.time.minute; }
  public int getSecond() { return local.time.second; }
  public int getNano() { return local.time.nano; }
  public boolean isSupported(TemporalField f) { return f == ChronoField.INSTANT_SECONDS || f == ChronoField.OFFSET_SECONDS || local.isSupported(f); }
  public long getLong(TemporalField f) { return f == ChronoField.INSTANT_SECONDS ? toEpochSecond() : f == ChronoField.OFFSET_SECONDS ? offset.total : local.getLong(f); }
  public ZonedDateTime with(TemporalAdjuster a) { return with$(local.with(a)); }
  public ZonedDateTime with(TemporalField f, long v) { return with$(local.with(f, v)); }
  public ZonedDateTime withYear(int n) { return with$(local.withYear(n)); }
  public ZonedDateTime withMonth(int n) { return with$(local.withMonth(n)); }
  public ZonedDateTime withDayOfMonth(int n) { return with$(local.withDayOfMonth(n)); }
  public ZonedDateTime withHour(int n) { return with$(local.withHour(n)); }
  public ZonedDateTime withMinute(int n) { return with$(local.withMinute(n)); }
  public ZonedDateTime withSecond(int n) { return with$(local.withSecond(n)); }
  public ZonedDateTime withNano(int n) { return with$(local.withNano(n)); }
  public ZonedDateTime truncatedTo(TemporalUnit u) { return with$(local.truncatedTo(u)); }
  public ZonedDateTime plus(TemporalAmount a) { return (ZonedDateTime) a.addTo(this); }
  public ZonedDateTime minus(TemporalAmount a) { return (ZonedDateTime) a.subtractFrom(this); }
  public ZonedDateTime plus(long n, TemporalUnit unit) {
    if (!((ChronoUnit) unit).isTimeBased()) return with$(local.plus(n, unit));
    return ofInstant(local.plus(n, unit).toInstant(offset), zone);
  }
  public ZonedDateTime minus(long n, TemporalUnit unit) { return plus(-n, unit); }
  public ZonedDateTime plusYears(long n) { return with$(local.plusYears(n)); }
  public ZonedDateTime plusMonths(long n) { return with$(local.plusMonths(n)); }
  public ZonedDateTime plusWeeks(long n) { return with$(local.plusWeeks(n)); }
  public ZonedDateTime plusDays(long n) { return with$(local.plusDays(n)); }
  public ZonedDateTime plusHours(long n) { return plus(n, ChronoUnit.HOURS); }
  public ZonedDateTime plusMinutes(long n) { return plus(n, ChronoUnit.MINUTES); }
  public ZonedDateTime plusSeconds(long n) { return plus(n, ChronoUnit.SECONDS); }
  public ZonedDateTime plusNanos(long n) { return plus(n, ChronoUnit.NANOS); }
  public ZonedDateTime minusYears(long n) { return plusYears(-n); }
  public ZonedDateTime minusMonths(long n) { return plusMonths(-n); }
  public ZonedDateTime minusWeeks(long n) { return plusWeeks(-n); }
  public ZonedDateTime minusDays(long n) { return plusDays(-n); }
  public ZonedDateTime minusHours(long n) { return plusHours(-n); }
  public ZonedDateTime minusMinutes(long n) { return plusMinutes(-n); }
  public ZonedDateTime minusSeconds(long n) { return plusSeconds(-n); }
  public long until(Temporal end, TemporalUnit unit) {
    ZonedDateTime e = from(end).withZoneSameInstant(zone);
    if (((ChronoUnit) unit).isTimeBased()) return toOffsetDateTime().until(e.toOffsetDateTime(), unit);
    return local.until(e.local, unit);
  }
  public String format(DateTimeFormatter f) { return f.format(this); }
  public boolean isBefore(ZonedDateTime z) { return toInstant().compareTo(z.toInstant()) < 0; }
  public boolean isAfter(ZonedDateTime z) { return toInstant().compareTo(z.toInstant()) > 0; }
  public boolean isEqual(ZonedDateTime z) { return toInstant().compareTo(z.toInstant()) == 0; }
  public int compareTo(ZonedDateTime z) {
    int c = toInstant().compareTo(z.toInstant());
    if (c == 0) c = local.compareTo(z.local);
    return c != 0 ? c : zone.id.compareTo(z.zone.id);
  }
  public boolean equals(Object o) { return o instanceof ZonedDateTime z && z.local.equals(local) && z.offset.equals(offset) && z.zone.equals(zone); }
  public int hashCode() { return local.hashCode() ^ offset.hashCode() ^ Integer.rotateLeft(zone.hashCode(), 3); }
  public String toString() { return local + offset.id + (offset == zone || zone instanceof ZoneOffset ? "" : "[" + zone + "]"); }
}

class OffsetDateTime implements Temporal, Comparable<OffsetDateTime> {
  final LocalDateTime local;
  final ZoneOffset offset;
  OffsetDateTime(LocalDateTime d, ZoneOffset o) { local = d; offset = o; }
  static OffsetDateTime of(LocalDateTime d, ZoneOffset o) { return new OffsetDateTime(d, o); }
  static OffsetDateTime of(LocalDate d, LocalTime t, ZoneOffset o) { return new OffsetDateTime(new LocalDateTime(d, t), o); }
  static OffsetDateTime of(int y, int mo, int d, int h, int mi, int s, int n, ZoneOffset o) { return new OffsetDateTime(LocalDateTime.of(y, mo, d, h, mi, s, n), o); }
  static OffsetDateTime ofInstant(Instant i, ZoneId z) { ZoneOffset o = z.offsetAt$(i.seconds); return new OffsetDateTime(LocalDateTime.ofEpochSecond(i.seconds, i.nanos, o), o); }
  static OffsetDateTime now() { return ofInstant(Instant.now(), ZoneId.systemDefault()); }
  static OffsetDateTime now(ZoneId z) { return ofInstant(Instant.now(), z); }
  static OffsetDateTime parse(CharSequence s) { return parse(s, DateTimeFormatter.ISO_OFFSET_DATE_TIME); }
  static OffsetDateTime parse(CharSequence s, DateTimeFormatter f) { return f.parse(s, t -> OffsetDateTime.from(t)); }
  static OffsetDateTime from(TemporalAccessor t) {
    if (t instanceof OffsetDateTime z) return z;
    if (t instanceof ZonedDateTime z) return z.toOffsetDateTime();
    if (t instanceof Parsed$ p && p.date != null && p.time != null && p.zone instanceof ZoneOffset o) return new OffsetDateTime(new LocalDateTime(p.date, p.time), o);
    throw new DateTimeException("Unable to obtain OffsetDateTime from TemporalAccessor: " + t + " of type " + t.getClass().getName());
  }
  public LocalDateTime toLocalDateTime() { return local; }
  public LocalDate toLocalDate() { return local.date; }
  public LocalTime toLocalTime() { return local.time; }
  public ZoneOffset getOffset() { return offset; }
  public Instant toInstant() { return local.toInstant(offset); }
  public long toEpochSecond() { return local.toEpochSecond(offset); }
  public ZonedDateTime toZonedDateTime() { return new ZonedDateTime(local, offset, offset); }
  public ZonedDateTime atZoneSameInstant(ZoneId z) { return ZonedDateTime.ofInstant(toInstant(), z); }
  public OffsetDateTime withOffsetSameInstant(ZoneOffset o) { return new OffsetDateTime(local.plusSeconds(o.total - offset.total), o); }
  public OffsetDateTime withOffsetSameLocal(ZoneOffset o) { return new OffsetDateTime(local, o); }
  public int getYear() { return local.date.year; }
  public int getMonthValue() { return local.date.month; }
  public Month getMonth() { return local.getMonth(); }
  public int getDayOfMonth() { return local.date.day; }
  public DayOfWeek getDayOfWeek() { return local.getDayOfWeek(); }
  public int getHour() { return local.time.hour; }
  public int getMinute() { return local.time.minute; }
  public int getSecond() { return local.time.second; }
  public int getNano() { return local.time.nano; }
  public boolean isSupported(TemporalField f) { return f == ChronoField.INSTANT_SECONDS || f == ChronoField.OFFSET_SECONDS || local.isSupported(f); }
  public long getLong(TemporalField f) { return f == ChronoField.INSTANT_SECONDS ? toEpochSecond() : f == ChronoField.OFFSET_SECONDS ? offset.total : local.getLong(f); }
  public OffsetDateTime with(TemporalField f, long v) { return new OffsetDateTime(local.with(f, v), offset); }
  public OffsetDateTime with(TemporalAdjuster a) { return new OffsetDateTime(local.with(a), offset); }
  public OffsetDateTime plus(TemporalAmount a) { return (OffsetDateTime) a.addTo(this); }
  public OffsetDateTime minus(TemporalAmount a) { return (OffsetDateTime) a.subtractFrom(this); }
  public OffsetDateTime plus(long n, TemporalUnit unit) { return new OffsetDateTime(local.plus(n, unit), offset); }
  public OffsetDateTime minus(long n, TemporalUnit unit) { return plus(-n, unit); }
  public OffsetDateTime plusDays(long n) { return plus(n, ChronoUnit.DAYS); }
  public OffsetDateTime plusHours(long n) { return plus(n, ChronoUnit.HOURS); }
  public OffsetDateTime plusMinutes(long n) { return plus(n, ChronoUnit.MINUTES); }
  public OffsetDateTime plusSeconds(long n) { return plus(n, ChronoUnit.SECONDS); }
  public OffsetDateTime minusDays(long n) { return plusDays(-n); }
  public OffsetDateTime minusHours(long n) { return plusHours(-n); }
  public OffsetDateTime truncatedTo(TemporalUnit u) { return new OffsetDateTime(local.truncatedTo(u), offset); }
  public long until(Temporal end, TemporalUnit unit) { return local.until(from(end).withOffsetSameInstant(offset).local, unit); }
  public String format(DateTimeFormatter f) { return f.format(this); }
  public boolean isBefore(OffsetDateTime z) { return toInstant().compareTo(z.toInstant()) < 0; }
  public boolean isAfter(OffsetDateTime z) { return toInstant().compareTo(z.toInstant()) > 0; }
  public boolean isEqual(OffsetDateTime z) { return toInstant().compareTo(z.toInstant()) == 0; }
  public int compareTo(OffsetDateTime z) { int c = toInstant().compareTo(z.toInstant()); return c != 0 ? c : local.compareTo(z.local); }
  public boolean equals(Object o) { return o instanceof OffsetDateTime z && z.local.equals(local) && z.offset.equals(offset); }
  public int hashCode() { return local.hashCode() ^ offset.hashCode(); }
  public String toString() { return local + offset.id; }
}

class YearMonth implements Temporal, Comparable<YearMonth> {
  final int year;
  final int month;
  YearMonth(int y, int m) { year = y; month = m; }
  static YearMonth of(int y, int m) { ChronoField.YEAR.checkValidValue(y); ChronoField.MONTH_OF_YEAR.checkValidValue(m); return new YearMonth(y, m); }
  static YearMonth of(int y, Month m) { return of(y, m.getValue()); }
  static YearMonth now() { return from(LocalDate.now()); }
  static YearMonth parse(CharSequence s) { return parse(s, DateTimeFormatter.YEAR_MONTH$); }
  static YearMonth parse(CharSequence s, DateTimeFormatter f) { return f.parse(s, t -> YearMonth.from(t)); }
  static YearMonth from(TemporalAccessor t) { return t instanceof YearMonth y ? y : of(t.get(ChronoField.YEAR), t.get(ChronoField.MONTH_OF_YEAR)); }
  public int getYear() { return year; }
  public int getMonthValue() { return month; }
  public Month getMonth() { return Month.of(month); }
  public boolean isLeapYear() { return LocalDate.leap$(year); }
  public int lengthOfMonth() { return LocalDate.length$(year, month); }
  public int lengthOfYear() { return isLeapYear() ? 366 : 365; }
  public boolean isValidDay(int d) { return d >= 1 && d <= lengthOfMonth(); }
  public LocalDate atDay(int d) { return LocalDate.of(year, month, d); }
  public LocalDate atEndOfMonth() { return LocalDate.of(year, month, lengthOfMonth()); }
  public boolean isSupported(TemporalField f) { return f == ChronoField.YEAR || f == ChronoField.MONTH_OF_YEAR || f == ChronoField.PROLEPTIC_MONTH || f == ChronoField.YEAR_OF_ERA || f == ChronoField.ERA; }
  public long getLong(TemporalField f) { if (!isSupported(f)) throw Text$.field(f); return atDay(1).getLong(f); }
  public YearMonth with(TemporalField f, long v) { return from(atDay(1).with(f, v)); }
  public YearMonth withMonth(int m) { return of(year, m); }
  public YearMonth withYear(int y) { return of(y, month); }
  public YearMonth plus(long n, TemporalUnit unit) { return from(atDay(1).plus(n, unit)); }
  public YearMonth minus(long n, TemporalUnit unit) { return plus(-n, unit); }
  public YearMonth plusMonths(long n) { return from(atDay(1).plusMonths(n)); }
  public YearMonth plusYears(long n) { return from(atDay(1).plusYears(n)); }
  public YearMonth minusMonths(long n) { return plusMonths(-n); }
  public YearMonth minusYears(long n) { return plusYears(-n); }
  public long until(Temporal end, TemporalUnit unit) { return atDay(1).until(from(end).atDay(1), unit); }
  public String format(DateTimeFormatter f) { return f.format(this); }
  public boolean isBefore(YearMonth o) { return compareTo(o) < 0; }
  public boolean isAfter(YearMonth o) { return compareTo(o) > 0; }
  public int compareTo(YearMonth o) { return year != o.year ? year - o.year : month - o.month; }
  public boolean equals(Object o) { return o instanceof YearMonth y && compareTo(y) == 0; }
  public int hashCode() { return year ^ (month << 27); }
  public String toString() { return Text$.pad(year, 4) + "-" + Text$.pad(month, 2); }
}

class Year implements Comparable<Year> {
  final int year;
  Year(int y) { year = y; }
  static Year of(int y) { ChronoField.YEAR.checkValidValue(y); return new Year(y); }
  static Year now() { return new Year(LocalDate.now().year); }
  static Year from(TemporalAccessor t) { return of(t.get(ChronoField.YEAR)); }
  static Year parse(CharSequence s) { return of(Integer.parseInt(s.toString())); }
  static boolean isLeap(long y) { return LocalDate.leap$(y); }
  public int getValue() { return year; }
  public boolean isLeap() { return LocalDate.leap$(year); }
  public int length() { return isLeap() ? 366 : 365; }
  public LocalDate atDay(int n) { return LocalDate.ofYearDay(year, n); }
  public YearMonth atMonth(int m) { return YearMonth.of(year, m); }
  public YearMonth atMonth(Month m) { return YearMonth.of(year, m); }
  public Year plusYears(long n) { return of((int) (year + n)); }
  public Year minusYears(long n) { return plusYears(-n); }
  public boolean isBefore(Year y) { return year < y.year; }
  public boolean isAfter(Year y) { return year > y.year; }
  public int compareTo(Year y) { return year - y.year; }
  public boolean equals(Object o) { return o instanceof Year y && y.year == year; }
  public int hashCode() { return year; }
  public String toString() { return Integer.toString(year); }
}

class MonthDay implements Comparable<MonthDay> {
  final int month;
  final int day;
  MonthDay(int m, int d) { month = m; day = d; }
  static MonthDay of(int m, int d) {
    if (d > Month.of(m).maxLength()) throw new DateTimeException("Illegal value for DayOfMonth field, value " + d + " is not valid for month " + Month.of(m).name());
    return new MonthDay(m, d);
  }
  static MonthDay of(Month m, int d) { return of(m.getValue(), d); }
  static MonthDay from(TemporalAccessor t) { return of(t.get(ChronoField.MONTH_OF_YEAR), t.get(ChronoField.DAY_OF_MONTH)); }
  public int getMonthValue() { return month; }
  public Month getMonth() { return Month.of(month); }
  public int getDayOfMonth() { return day; }
  public boolean isValidYear(int y) { return day != 29 || month != 2 || LocalDate.leap$(y); }
  public LocalDate atYear(int y) { return LocalDate.resolve$(y, month, day); }
  public int compareTo(MonthDay o) { return month != o.month ? month - o.month : day - o.day; }
  public boolean equals(Object o) { return o instanceof MonthDay m && compareTo(m) == 0; }
  public int hashCode() { return (month << 6) + day; }
  public String toString() { return "--" + Text$.pad(month, 2) + "-" + Text$.pad(day, 2); }
}

abstract class Clock {
  protected Clock() { }
  static Clock systemUTC() { return new SystemClock$(ZoneOffset.UTC); }
  static Clock systemDefaultZone() { return new SystemClock$(ZoneId.systemDefault()); }
  static Clock system(ZoneId z) { return new SystemClock$(z); }
  static Clock fixed(Instant i, ZoneId z) { return new FixedClock$(i, z); }
  static Clock offset(Clock c, Duration d) { return new OffsetClock$(c, d); }
  public abstract ZoneId getZone();
  public abstract Clock withZone(ZoneId z);
  public abstract Instant instant();
  public long millis() { return instant().toEpochMilli(); }
}

class SystemClock$ extends Clock {
  final ZoneId zone;
  SystemClock$(ZoneId z) { zone = z; }
  public ZoneId getZone() { return zone; }
  public Clock withZone(ZoneId z) { return new SystemClock$(z); }
  public Instant instant() { return Instant.now(); }
  public String toString() { return "SystemClock[" + zone + "]"; }
}

class FixedClock$ extends Clock {
  final Instant at;
  final ZoneId zone;
  FixedClock$(Instant i, ZoneId z) { at = i; zone = z; }
  public ZoneId getZone() { return zone; }
  public Clock withZone(ZoneId z) { return new FixedClock$(at, z); }
  public Instant instant() { return at; }
  public String toString() { return "FixedClock[" + at + "," + zone + "]"; }
}

class OffsetClock$ extends Clock {
  final Clock base;
  final Duration by;
  OffsetClock$(Clock c, Duration d) { base = c; by = d; }
  public ZoneId getZone() { return base.getZone(); }
  public Clock withZone(ZoneId z) { return new OffsetClock$(base.withZone(z), by); }
  public Instant instant() { return base.instant().plus(by); }
  public String toString() { return "OffsetClock[" + base + "," + by + "]"; }
}

package java.time.format;

enum TextStyle { FULL, FULL_STANDALONE, SHORT, SHORT_STANDALONE, NARROW, NARROW_STANDALONE }
enum FormatStyle { FULL, LONG, MEDIUM, SHORT }
enum ResolverStyle { STRICT, SMART, LENIENT }

class Part$ {
  final char letter;
  final int count;
  final String text;
  Part$(char letter, int count, String text) { this.letter = letter; this.count = count; this.text = text; }
  /** The field a numeric letter prints, null for the others. */
  ChronoField field() {
    switch (letter) {
      case 'u': return ChronoField.YEAR;
      case 'y': return ChronoField.YEAR_OF_ERA;
      case 'M': case 'L': return count <= 2 ? ChronoField.MONTH_OF_YEAR : null;
      case 'd': return ChronoField.DAY_OF_MONTH;
      case 'D': return ChronoField.DAY_OF_YEAR;
      case 'H': return ChronoField.HOUR_OF_DAY;
      case 'k': return ChronoField.CLOCK_HOUR_OF_DAY;
      case 'K': return ChronoField.HOUR_OF_AMPM;
      case 'h': return ChronoField.CLOCK_HOUR_OF_AMPM;
      case 'm': return ChronoField.MINUTE_OF_HOUR;
      case 's': return ChronoField.SECOND_OF_MINUTE;
      case 'n': return ChronoField.NANO_OF_SECOND;
      case 'N': return ChronoField.NANO_OF_DAY;
      case 'A': return ChronoField.MILLI_OF_DAY;
      default: return null;
    }
  }
}

/** What parsing found: the fields, then the date, time and zone they resolve to. */
class Parsed$ implements TemporalAccessor {
  LinkedHashMap<TemporalField, Long> fields = new LinkedHashMap<>();
  LocalDate date;
  LocalTime time;
  ZoneId zone;
  ZoneOffset offset;
  public boolean isSupported(TemporalField f) { return fields.containsKey(f) || date != null && date.isSupported(f) || time != null && time.isSupported(f); }
  public long getLong(TemporalField f) {
    if (fields.containsKey(f)) return fields.get(f);
    if (date != null && date.isSupported(f)) return date.getLong(f);
    if (time != null && time.isSupported(f)) return time.getLong(f);
    throw Text$.field(f);
  }
  long take(ChronoField f, long absent) {
    if (!fields.containsKey(f)) return absent;
    long v = fields.remove(f);
    return f.checkValidValue(v);
  }
  boolean has(ChronoField f) { return fields.containsKey(f); }
  void resolve(ResolverStyle style) {
    if (has(ChronoField.YEAR_OF_ERA) && (style != ResolverStyle.STRICT || has(ChronoField.ERA))) {
      long y = take(ChronoField.YEAR_OF_ERA, 0L);
      long era = take(ChronoField.ERA, 1L);
      fields.put(ChronoField.YEAR, era == 1L ? y : 1L - y);
    }
    if (has(ChronoField.EPOCH_DAY)) date = LocalDate.ofEpochDay(take(ChronoField.EPOCH_DAY, 0L));
    if (has(ChronoField.YEAR) && has(ChronoField.MONTH_OF_YEAR) && has(ChronoField.DAY_OF_MONTH)) {
      int y = (int) take(ChronoField.YEAR, 0L);
      int m = (int) take(ChronoField.MONTH_OF_YEAR, 0L);
      int d = (int) take(ChronoField.DAY_OF_MONTH, 0L);
      date = style == ResolverStyle.STRICT ? LocalDate.of(y, m, d) : LocalDate.resolve$(y, m, d);
    } else if (has(ChronoField.YEAR) && has(ChronoField.DAY_OF_YEAR)) {
      date = LocalDate.ofYearDay((int) take(ChronoField.YEAR, 0L), (int) take(ChronoField.DAY_OF_YEAR, 0L));
    }
    if (date != null && has(ChronoField.DAY_OF_WEEK)) {
      long w = take(ChronoField.DAY_OF_WEEK, 0L);
      if (w != date.getDayOfWeek().getValue())
        throw new DateTimeException("Conflict found: Field DayOfWeek " + date.getDayOfWeek().getValue() + " differs from DayOfWeek " + w + " derived from " + date);
    }
    if (has(ChronoField.CLOCK_HOUR_OF_DAY)) fields.put(ChronoField.HOUR_OF_DAY, take(ChronoField.CLOCK_HOUR_OF_DAY, 0L) % 24L);
    if (has(ChronoField.CLOCK_HOUR_OF_AMPM)) fields.put(ChronoField.HOUR_OF_AMPM, take(ChronoField.CLOCK_HOUR_OF_AMPM, 0L) % 12L);
    if (has(ChronoField.HOUR_OF_AMPM) && has(ChronoField.AMPM_OF_DAY)) fields.put(ChronoField.HOUR_OF_DAY, take(ChronoField.AMPM_OF_DAY, 0L) * 12L + take(ChronoField.HOUR_OF_AMPM, 0L));
    if (has(ChronoField.HOUR_OF_DAY)) {
      long h = fields.get(ChronoField.HOUR_OF_DAY);
      long m = has(ChronoField.MINUTE_OF_HOUR) ? fields.get(ChronoField.MINUTE_OF_HOUR) : 0L;
      long s = has(ChronoField.SECOND_OF_MINUTE) ? fields.get(ChronoField.SECOND_OF_MINUTE) : 0L;
      boolean midnight = h == 24L && m == 0L && s == 0L && style == ResolverStyle.SMART;
      if (midnight) fields.put(ChronoField.HOUR_OF_DAY, 0L);
      time = LocalTime.of((int) take(ChronoField.HOUR_OF_DAY, 0L), (int) take(ChronoField.MINUTE_OF_HOUR, 0L), (int) take(ChronoField.SECOND_OF_MINUTE, 0L), (int) take(ChronoField.NANO_OF_SECOND, 0L));
      if (midnight && date != null) date = date.plusDays(1);
    }
    if (zone == null) zone = offset;
  }
  public String toString() {
    String s = fields + ",ISO" + (zone == null ? "" : "," + zone);
    if (date == null && time == null) return s;
    return s + " resolved to " + (date == null ? time.toString() : date + (time == null ? "" : "T" + time));
  }
}

class DateTimeFormatter {
  public static final DateTimeFormatter ISO_LOCAL_DATE = new DateTimeFormatter("uuuu-MM-dd", ResolverStyle.STRICT);
  public static final DateTimeFormatter ISO_LOCAL_TIME = new DateTimeFormatter("HH:mm[:ss~]", ResolverStyle.STRICT);
  public static final DateTimeFormatter ISO_LOCAL_DATE_TIME = new DateTimeFormatter("uuuu-MM-dd'T'HH:mm[:ss~]", ResolverStyle.STRICT);
  public static final DateTimeFormatter ISO_OFFSET_DATE_TIME = new DateTimeFormatter("uuuu-MM-dd'T'HH:mm[:ss~]XXXXX", ResolverStyle.STRICT);
  public static final DateTimeFormatter ISO_ZONED_DATE_TIME = new DateTimeFormatter("uuuu-MM-dd'T'HH:mm[:ss~]XXXXX['['VV']']", ResolverStyle.STRICT);
  public static final DateTimeFormatter ISO_DATE_TIME = new DateTimeFormatter("uuuu-MM-dd'T'HH:mm[:ss~][XXXXX['['VV']']]", ResolverStyle.STRICT);
  public static final DateTimeFormatter ISO_DATE = new DateTimeFormatter("uuuu-MM-dd[XXXXX]", ResolverStyle.STRICT);
  public static final DateTimeFormatter ISO_TIME = new DateTimeFormatter("HH:mm[:ss~][XXXXX]", ResolverStyle.STRICT);
  public static final DateTimeFormatter ISO_ORDINAL_DATE = new DateTimeFormatter("uuuu-DDD[XXXXX]", ResolverStyle.STRICT);
  public static final DateTimeFormatter BASIC_ISO_DATE = new DateTimeFormatter("uuuuMMdd[XX]", ResolverStyle.STRICT);
  public static final DateTimeFormatter ISO_INSTANT = new DateTimeFormatter("uuuu-MM-dd'T'HH:mm:ss~XXXXX", ResolverStyle.STRICT);
  public static final DateTimeFormatter RFC_1123_DATE_TIME = new DateTimeFormatter("EEE, d MMM uuuu HH:mm[:ss] `", ResolverStyle.SMART);
  static final DateTimeFormatter YEAR_MONTH$ = new DateTimeFormatter("uuuu-MM", ResolverStyle.STRICT);
  final String pattern;
  final ResolverStyle style;
  final ZoneId zone;
  final ArrayList<Part$> parts;
  DateTimeFormatter(String pattern, ResolverStyle style) { this(pattern, compile$(pattern), style, null); }
  DateTimeFormatter(String pattern, ArrayList<Part$> parts, ResolverStyle style, ZoneId zone) { this.pattern = pattern; this.parts = parts; this.style = style; this.zone = zone; }

  /** The pattern's letters, literals (letter 'T') and optional sections, in order. */
  static ArrayList<Part$> compile$(String p) {
    ArrayList<Part$> out = new ArrayList<>();
    int depth = 0;
    int i = 0;
    while (i < p.length()) {
      char c = p.charAt(i);
      int start = i;
      if (c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z') {
        while (i < p.length() && p.charAt(i) == c) i++;
        if ("GuyDMLQqYwWdeEcFaBhKkHmsSAnNVvzOXxZp".indexOf(c) < 0) throw new IllegalArgumentException("Unknown pattern letter: " + c);
        int most = "HhKkmsd".indexOf(c) >= 0 ? 2 : c == 'D' ? 3 : c == 'a' ? 1 : "GEXxZMLQ".indexOf(c) >= 0 ? 5 : 19;
        if (i - start > most) throw new IllegalArgumentException("Too many pattern letters: " + c);
        if (c == 'V' && i - start != 2) throw new IllegalArgumentException("Pattern letter count must be 2: V");
        out.add(new Part$(c, i - start, null));
      } else if (c == '\'') {
        StringBuilder text = new StringBuilder();
        i++;
        while (true) {
          if (i >= p.length()) throw new IllegalArgumentException("Pattern ends with an incomplete string literal: " + p);
          if (p.charAt(i) == '\'') {
            if (i + 1 < p.length() && p.charAt(i + 1) == '\'') { text.append('\''); i += 2; continue; }
            break;
          }
          text.append(p.charAt(i));
          i++;
        }
        i++;
        out.add(new Part$('T', 0, text.length() == 0 ? "'" : text.toString()));
      } else if (c == '[' || c == ']') {
        depth += c == '[' ? 1 : -1;
        if (depth < 0) throw new IllegalArgumentException("Pattern invalid as it contains ] without previous [");
        out.add(new Part$(c, 0, null));
        i++;
      } else if (c == '{' || c == '}' || c == '#') {
        throw new IllegalArgumentException("Pattern includes reserved character: '" + c + "'");
      } else if (c == '~' || c == '`') {
        out.add(new Part$(c, 0, null));
        i++;
      } else {
        out.add(new Part$('T', 0, String.valueOf(c)));
        i++;
      }
    }
    while (depth-- > 0) out.add(new Part$(']', 0, null));
    return out;
  }
  static DateTimeFormatter ofPattern(String p) { return new DateTimeFormatter(p, ResolverStyle.SMART); }
  static DateTimeFormatter ofPattern(String p, Locale l) { return ofPattern(p); }
  static String date$(FormatStyle s) { return s == FormatStyle.FULL ? "EEEE, MMMM d, y" : s == FormatStyle.LONG ? "MMMM d, y" : s == FormatStyle.MEDIUM ? "MMM d, y" : "M/d/yy"; }
  static String time$(FormatStyle s) { return s == FormatStyle.SHORT ? "h:mm\u202fa" : s == FormatStyle.MEDIUM ? "h:mm:ss\u202fa" : "h:mm:ss\u202fa z"; }
  static DateTimeFormatter ofLocalizedDate(FormatStyle s) { return ofPattern(date$(s)); }
  static DateTimeFormatter ofLocalizedTime(FormatStyle s) { return ofPattern(time$(s)); }
  static DateTimeFormatter ofLocalizedDateTime(FormatStyle s) { return ofLocalizedDateTime(s, s); }
  static DateTimeFormatter ofLocalizedDateTime(FormatStyle d, FormatStyle t) { return ofPattern(date$(d) + (d == FormatStyle.FULL || d == FormatStyle.LONG ? " 'at' " : ", ") + time$(t)); }
  public DateTimeFormatter withLocale(Locale l) { return this; }
  public DateTimeFormatter withZone(ZoneId z) { return new DateTimeFormatter(pattern, parts, style, z); }
  public DateTimeFormatter withResolverStyle(ResolverStyle s) { return new DateTimeFormatter(pattern, parts, s, zone); }
  public ZoneId getZone() { return zone; }

  /** Where the optional section opened at `at` ends. */
  int close$(int at) {
    int depth = 0;
    for (int i = at; ; i++) {
      char c = parts.get(i).letter;
      if (c == '[') depth++;
      if (c == ']' && --depth == 0) return i;
    }
  }
  public String format(TemporalAccessor temporal) {
    TemporalAccessor t = temporal;
    if (zone != null && t instanceof Instant i) t = i.atZone(zone);
    else if (zone != null && t instanceof ZonedDateTime z) t = z.withZoneSameInstant(zone);
    else if (t instanceof Instant i && this == ISO_INSTANT) return i.toString();
    else if (this == ISO_INSTANT) return Instant.from(t).toString();
    StringBuilder out = new StringBuilder();
    print$(t, 0, parts.size(), out);
    return out.toString();
  }
  public void formatTo(TemporalAccessor t, StringBuilder out) { out.append(format(t)); }
  void print$(TemporalAccessor t, int from, int to, StringBuilder out) {
    for (int i = from; i < to; i++) {
      Part$ p = parts.get(i);
      if (p.letter == 'T') { out.append(p.text); continue; }
      if (p.letter == ']') continue;
      if (p.letter == 'p') { i++; StringBuilder one = new StringBuilder(); print$(t, i, i + 1, one); while (one.length() < p.count) one.insert(0, ' '); out.append(one); continue; }
      if (p.letter != '[') { out.append(one$(t, p)); continue; }
      int end = close$(i);
      int mark = out.length();
      try { print$(t, i + 1, end, out); } catch (DateTimeException e) { out.setLength(mark); }
      i = end;
    }
  }
  static ZoneOffset offset$(TemporalAccessor t) {
    if (!t.isSupported(ChronoField.OFFSET_SECONDS)) throw Text$.field(ChronoField.OFFSET_SECONDS);
    return ZoneOffset.ofTotalSeconds((int) t.getLong(ChronoField.OFFSET_SECONDS));
  }
  static String one$(TemporalAccessor t, Part$ p) {
    ChronoField f = p.field();
    int n = p.count;
    if (f != null) {
      long v = t.getLong(f);
      if (p.letter == 'u' || p.letter == 'y') {
        if (n == 2) return Text$.pad(Math.floorMod(v, 100L), 2);
        return (n >= 4 && Long.toString(Math.abs(v)).length() > n && v > 0 ? "+" : "") + Text$.pad(v, n);
      }
      if (n > 1 && Long.toString(v).length() > n) throw new DateTimeException("Field " + f + " cannot be printed as the value " + v + " exceeds the maximum print width of " + n);
      return Text$.pad(v, n);
    }
    switch (p.letter) {
      case 'M': case 'L': return Month.of((int) t.getLong(ChronoField.MONTH_OF_YEAR)).getDisplayName(n == 3 ? TextStyle.SHORT : n == 4 ? TextStyle.FULL : TextStyle.NARROW, null);
      case 'E': return DayOfWeek.of((int) t.getLong(ChronoField.DAY_OF_WEEK)).getDisplayName(n <= 3 ? TextStyle.SHORT : n == 4 ? TextStyle.FULL : TextStyle.NARROW, null);
      case 'e': case 'c': return Text$.pad(t.getLong(ChronoField.DAY_OF_WEEK), n);
      case 'a': return t.getLong(ChronoField.AMPM_OF_DAY) == 0L ? "AM" : "PM";
      case 'G': return t.getLong(ChronoField.ERA) == 1L ? (n == 4 ? "Anno Domini" : n == 5 ? "A" : "AD") : (n == 4 ? "Before Christ" : n == 5 ? "B" : "BC");
      case 'S': return Text$.pad(t.getLong(ChronoField.NANO_OF_SECOND), 9).substring(0, n);
      case '~': {
        String digits = Text$.pad(t.getLong(ChronoField.NANO_OF_SECOND), 9);
        int end = 9;
        while (end > 0 && digits.charAt(end - 1) == '0') end--;
        return end == 0 ? "" : "." + digits.substring(0, end);
      }
      case 'Q': case 'q': {
        long q = (t.getLong(ChronoField.MONTH_OF_YEAR) + 2L) / 3L;
        return n <= 2 ? Text$.pad(q, n) : n == 3 ? "Q" + q : q + (q == 1 ? "st" : q == 2 ? "nd" : q == 3 ? "rd" : "th") + " quarter";
      }
      case 'w': return Text$.pad(IsoField$.WEEK_OF_WEEK_BASED_YEAR.of$(LocalDate.from(t)), n);
      case 'Y': return Text$.pad(IsoField$.WEEK_BASED_YEAR.of$(LocalDate.from(t)), n);
      case 'V': case 'z': case 'v': {
        ZoneId z = t instanceof ZonedDateTime d ? d.zone : p.letter == 'V' && t instanceof OffsetDateTime d ? d.offset : null;
        if (z == null) throw new DateTimeException("Unable to extract ZoneId from temporal " + t);
        if (p.letter == 'V' || z.id.length() < 4) return z.id;
        Object name = Native$.zoneAbbreviation(z.id, t.getLong(ChronoField.INSTANT_SECONDS));
        return name == null ? z.id : (String) name;
      }
      case '`': { int s = offset$(t).total; return s == 0 ? "GMT" : form$(s, 2, false); }
      case 'X': case 'x': case 'Z': {
        int s = offset$(t).total;
        if (p.letter == 'X' && s == 0) return "Z";
        if (p.letter == 'Z') return n <= 3 ? form$(s, 2, false) : n == 4 ? gmt$(s) : s == 0 ? "Z" : form$(s, 5, true);
        return form$(s, n, true);
      }
      case 'O': return gmt$(offset$(t).total);
      default: throw new IllegalArgumentException("Unknown pattern letter: " + p.letter);
    }
  }
  static String gmt$(int s) {
    if (s == 0) return "GMT";
    int a = Math.abs(s);
    return "GMT" + (s < 0 ? "-" : "+") + a / 3600 + (a % 3600 == 0 ? "" : ":" + Text$.pad(a / 60 % 60, 2));
  }
  /** `s` seconds as the offset the `n`-letter form writes: hours; +HHMM; +HH:MM; the last two with seconds. */
  static String form$(int s, int n, boolean optionalMinutes) {
    int a = Math.abs(s);
    String colon = n == 3 || n == 5 ? ":" : "";
    String out = (s < 0 ? "-" : "+") + Text$.pad(a / 3600, 2);
    int minutes = a / 60 % 60;
    if (n > 1 || minutes != 0) out += colon + Text$.pad(minutes, 2);
    if (n > 3 && a % 60 != 0) out += colon + Text$.pad(a % 60, 2);
    return out;
  }

  public <T> T parse(CharSequence text, TemporalQuery<T> q) {
    try {
      return q.queryFrom(parse(text));
    } catch (DateTimeParseException e) {
      throw e;
    } catch (RuntimeException e) {
      throw failed$(text, e);
    }
  }
  static DateTimeParseException failed$(CharSequence text, RuntimeException e) {
    return new DateTimeParseException("Text '" + shown$(text) + "' could not be parsed: " + e.getMessage(), text, 0, e);
  }
  static String shown$(CharSequence text) { String s = text.toString(); return s.length() > 64 ? s.substring(0, 64) + "..." : s; }
  public TemporalAccessor parse(CharSequence text) {
    String s = text.toString();
    Parsed$ found = new Parsed$();
    int end = read$(s, 0, 0, parts.size(), found);
    if (end < 0) throw new DateTimeParseException("Text '" + shown$(text) + "' could not be parsed at index " + ~end, s, ~end);
    if (end < s.length()) throw new DateTimeParseException("Text '" + shown$(text) + "' could not be parsed, unparsed text found at index " + end, s, end);
    try { found.resolve(style); } catch (RuntimeException e) { throw failed$(text, e); }
    if (zone != null && found.zone == null) found.zone = zone;
    return found;
  }
  /** Read parts `from..to` at `at`; the position after them, or `~` that of the failure. */
  int read$(String s, int at, int from, int to, Parsed$ found) {
    int pos = at;
    for (int i = from; i < to; i++) {
      Part$ p = parts.get(i);
      if (p.letter == ']') continue;
      if (p.letter == '[') {
        int end = close$(i);
        LinkedHashMap<TemporalField, Long> before = new LinkedHashMap<>(found.fields);
        int next = read$(s, pos, i + 1, end, found);
        if (next < 0) found.fields = before; else pos = next;
        i = end;
        continue;
      }
      int next = value$(s, pos, i, found);
      if (next < 0) return next;
      pos = next;
    }
    return pos;
  }
  static int digits$(String s, int at, int most) { int n = 0; while (n < most && at + n < s.length() && s.charAt(at + n) >= '0' && s.charAt(at + n) <= '9') n++; return n; }
  int names$(String s, int at, String[] names, ChronoField f, int base, Parsed$ found) {
    int best = -1;
    for (int k = 0; k < names.length; k++) if (s.startsWith(names[k], at) && (best < 0 || names[k].length() > names[best].length())) best = k;
    if (best < 0) return ~at;
    found.fields.put(f, (long) (best + base));
    return at + names[best].length();
  }
  int value$(String s, int at, int i, Parsed$ found) {
    Part$ p = parts.get(i);
    ChronoField f = p.field();
    int n = p.count;
    if (p.letter == 'T') return s.startsWith(p.text, at) ? at + p.text.length() : ~at;
    if (f != null) {
      boolean year = p.letter == 'u' || p.letter == 'y';
      boolean sign = at < s.length() && (s.charAt(at) == '-' || s.charAt(at) == '+') && year && n != 2;
      int start = sign ? at + 1 : at;
      // A one-letter field takes what it can, leaving the fixed-width fields
      // that touch it their digits.
      int most = year && n >= 4 && !sign ? n : year && n != 2 || n == 1 ? 19 : n;
      if (most == 19) {
        int reserved = 0;
        for (int k = i + 1; k < parts.size() && parts.get(k).field() != null && parts.get(k).count > 1; k++) reserved += parts.get(k).count;
        if (reserved > 0) most = Math.max(1, digits$(s, start, 19) - reserved);
      }
      int len = digits$(s, start, most);
      if (len < Math.max(1, n)) return ~at;
      long v = Long.parseLong(s.substring(start, start + len));
      if (sign && s.charAt(at) == '-') v = -v;
      if (year && n == 2) v = 2000L + v;
      found.fields.put(f, v);
      return start + len;
    }
    switch (p.letter) {
      case 'M': case 'L': case 'E': {
        boolean month = p.letter != 'E';
        String[] names = new String[month ? 12 : 7];
        int width = month ? (n == 3 ? 1 : n == 4 ? 0 : 2) : (n <= 3 ? 1 : n == 4 ? 0 : 2);
        for (int k = 0; k < names.length; k++) names[k] = Text$.name(month ? Month.of(k + 1).name() : DayOfWeek.of(k + 1).name(), width);
        return names$(s, at, names, month ? ChronoField.MONTH_OF_YEAR : ChronoField.DAY_OF_WEEK, 1, found);
      }
      case 'a': return names$(s, at, new String[] { "AM", "PM" }, ChronoField.AMPM_OF_DAY, 0, found);
      case 'G': return names$(s, at, new String[] { "BC", "AD" }, ChronoField.ERA, 0, found);
      case 'S': case '~': {
        int start = at;
        if (p.letter == '~') {
          if (at >= s.length() || s.charAt(at) != '.') return at;
          start = at + 1;
        }
        int len = digits$(s, start, p.letter == '~' ? 9 : n);
        if (p.letter == 'S' && len < n) return ~at;
        found.fields.put(ChronoField.NANO_OF_SECOND, Long.parseLong((s.substring(start, start + len) + "000000000").substring(0, 9)));
        return start + len;
      }
      case 'X': case 'x': case 'Z': case '`': {
        if (s.startsWith("Z", at) && p.letter != 'x') { found.offset = ZoneOffset.UTC; return at + 1; }
        if (s.startsWith("GMT", at) && p.letter == '`') { found.offset = ZoneOffset.UTC; return at + 3; }
        if (at >= s.length() || s.charAt(at) != '+' && s.charAt(at) != '-') return ~at;
        int end = at + 1;
        while (end < s.length() && end < at + 9 && (Character.isDigit(s.charAt(end)) || s.charAt(end) == ':')) end++;
        try { found.offset = ZoneOffset.of(s.substring(at, end)); } catch (DateTimeException e) { return ~at; }
        return end;
      }
      case 'V': case 'z': case 'v': {
        int end = at;
        while (end < s.length() && (Character.isLetterOrDigit(s.charAt(end)) || "/_+-:".indexOf(s.charAt(end)) >= 0)) end++;
        try { found.zone = ZoneId.of(s.substring(at, end)); } catch (DateTimeException e) { return ~at; }
        return end;
      }
      default: throw new IllegalArgumentException("Unknown pattern letter: " + p.letter);
    }
  }
  public String toString() { return pattern; }
}

import java.time.*; import java.time.format.*; import java.time.temporal.*; import java.util.*;
public class T {
  static void t(Runnable r) { try { r.run(); } catch (Exception e) { System.out.println(e.getClass().getName() + ": " + e.getMessage()); } }
  public static void main(String[] a) {
    LocalDate d = LocalDate.of(2024, 1, 31); System.out.println(d.plusMonths(1) + " " + d.minusMonths(2) + " " + d.plusYears(1) + " " + d.withDayOfYear(60) + " " + d.with(TemporalAdjusters.lastDayOfMonth()) + " " + d.with(TemporalAdjusters.next(DayOfWeek.MONDAY)) + " " + d.with(TemporalAdjusters.firstInMonth(DayOfWeek.FRIDAY)));
    System.out.println(ChronoUnit.DAYS.between(d, LocalDate.of(2025, 3, 1)) + " " + Period.between(d, LocalDate.of(2025, 3, 1)) + " " + ChronoUnit.WEEKS.between(d, d.plusDays(20)) + " " + d.until(LocalDate.of(2023, 5, 6)));
    t(() -> LocalDate.of(2023, 2, 29)); t(() -> LocalDate.of(2023, 4, 31)); t(() -> LocalDate.of(2023, 13, 1)); t(() -> LocalTime.of(25, 0)); t(() -> LocalDate.parse("2023-1-01")); t(() -> LocalDate.parse("2023-02-30")); t(() -> LocalDate.parse("2023-02-01x")); t(() -> LocalDateTime.parse("nope"));
    DateTimeFormatter f = DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy h:mm a"); LocalDateTime dt = LocalDateTime.of(2024, 7, 4, 15, 5, 9, 123000000); System.out.println(dt.format(f) + " | " + dt.format(DateTimeFormatter.ofPattern("EEE dd-MMM-yy HH:mm:ss.SSS D 'day' Q")) + " | " + dt);
    System.out.println(LocalDateTime.parse("04/07/2024 15:05", DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm")) + " " + LocalDate.parse("20240704", DateTimeFormatter.BASIC_ISO_DATE) + " " + LocalDate.parse("20240704", DateTimeFormatter.ofPattern("yyyyMMdd")) + " " + LocalTime.parse("10:15:30.5"));
     t(() -> LocalDateTime.parse("2024-01-01", DateTimeFormatter.ofPattern("yyyy-MM-dd")));
    ZonedDateTime z = ZonedDateTime.of(dt, ZoneId.of("America/New_York")); System.out.println(z + " " + z.withZoneSameInstant(ZoneId.of("Asia/Tokyo")) + " " + z.toInstant() + " " + z.toEpochSecond() + " " + z.getOffset());
    System.out.println(ZonedDateTime.of(2024, 3, 10, 2, 30, 0, 0, ZoneId.of("America/New_York")) + " " + ZonedDateTime.of(2024, 11, 3, 1, 30, 0, 0, ZoneId.of("America/New_York")).plusHours(1) + " " + z.format(DateTimeFormatter.ISO_OFFSET_DATE_TIME) + " " + z.format(DateTimeFormatter.RFC_1123_DATE_TIME));
    System.out.println(Duration.ofSeconds(3661, 5000000) + " " + Duration.ofMillis(-1500) + " " + Duration.parse("PT1H30M").toMinutes() + " " + Duration.between(dt, dt.plusDays(2).plusSeconds(5)) + " " + Duration.ofMinutes(90).toHoursPart() + ":" + Duration.ofMinutes(90).toMinutesPart());
    System.out.println(Instant.ofEpochMilli(1700000000123L) + " " + Instant.parse("2024-01-01T00:00:00Z").plus(1, ChronoUnit.DAYS) + " " + Instant.EPOCH.atZone(ZoneOffset.UTC) + " " + Instant.ofEpochSecond(5).compareTo(Instant.EPOCH));
    System.out.println(YearMonth.of(2024, 2).lengthOfMonth() + " " + YearMonth.parse("2024-05").plusMonths(9) + " " + Year.of(2023).isLeap() + " " + Year.isLeap(2000) + " " + MonthDay.of(12, 25));
    System.out.println(DayOfWeek.MONDAY.plus(10) + " " + Month.JANUARY.minus(1) + " " + DayOfWeek.FRIDAY.getDisplayName(TextStyle.SHORT, Locale.ENGLISH) + " " + Month.of(3).getDisplayName(TextStyle.FULL, Locale.US) + " " + d.getMonth().maxLength());
    TreeMap<LocalDate, String> m = new TreeMap<>(); m.put(d, "b"); m.put(d.minusDays(3), "a"); System.out.println(m + " " + new HashSet<>(List.of(d, d.plusDays(1), d.plusDays(2))) + " " + d.hashCode() + " " + dt.hashCode() + " " + d.equals(LocalDate.parse("2024-01-31")));
    System.out.println(LocalTime.of(23, 30).plusHours(2) + " " + LocalTime.NOON.minusSeconds(1) + " " + LocalTime.of(1, 2, 3).truncatedTo(ChronoUnit.MINUTES) + " " + dt.truncatedTo(ChronoUnit.HOURS) + " " + dt.get(ChronoField.HOUR_OF_DAY) + " " + d.get(ChronoField.ALIGNED_WEEK_OF_YEAR) + " " + d.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR));
    t(() -> System.out.println(d.get(ChronoField.HOUR_OF_DAY))); t(() -> d.plus(1, ChronoUnit.HOURS)); t(() -> ZoneId.of("Mars/Base"));
    Clock c = Clock.fixed(Instant.parse("2024-06-01T12:00:00Z"), ZoneOffset.UTC); System.out.println(LocalDateTime.now(c) + " " + LocalDate.now(c) + " " + Instant.now(c)); System.out.println(OffsetDateTime.of(dt, ZoneOffset.ofHours(-5)) + " " + OffsetDateTime.parse("2024-01-01T10:00:00+02:00").toInstant() + " " + ZoneOffset.ofHoursMinutes(5, 30));
    d.datesUntil(d.plusDays(3)).forEach(x -> System.out.print(x + ",")); System.out.println();
  }
}

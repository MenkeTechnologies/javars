import java.time.*;
import java.time.format.*;
import java.time.temporal.ChronoUnit;
public class T { public static void main(String[] a) {
  LocalDate d = LocalDate.of(2024, 2, 28); System.out.println(d.plusDays(2) + " " + d.isLeapYear() + " " + d.getDayOfWeek() + " " + d.getMonth() + " " + d.getDayOfYear());
  System.out.println(ChronoUnit.DAYS.between(d, LocalDate.of(2025, 1, 1)) + " " + Period.between(d, LocalDate.of(2025, 1, 1)));
  System.out.println(d.format(DateTimeFormatter.ofPattern("yyyy/MM/dd")) + " " + LocalDate.parse("2020-01-31").plusMonths(1));
  LocalDateTime t = LocalDateTime.of(2024, 1, 1, 13, 5); System.out.println(t + " " + t.plusHours(12) + " " + t.format(DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm:ss")));
  Duration u = Duration.ofMinutes(135); System.out.println(u + " " + u.toHours() + " " + u.toMinutes());
  System.out.println(LocalTime.of(9, 30).isBefore(LocalTime.NOON) + " " + Instant.ofEpochSecond(0));
}}

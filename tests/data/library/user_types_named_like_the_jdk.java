import java.util.*;
public class T {
  static class Duration { int s; Duration(int s) { this.s = s; } public String toString() { return "D" + s; } static Duration of(int s) { return new Duration(s); } }
  static class Task implements Runnable { final String name; Task(String n) { name = n; } public void run() { System.out.println("task " + name); } }
  static class Timer { int t; void schedule(Task k, int d) { t += d; k.run(); } } static class Path { List<String> parts = new ArrayList<>(); Path add(String s) { parts.add(s); return this; } int size() { return parts.size(); } }
  record File(String name, int size) {} enum TimeUnit { SEC, MIN } interface Lock { boolean lock(); } static class Future<X> { X v; X get() { return v; } } static class Date { int y = 5; } static class Clock { static int now() { return 42; } } static class Semaphore { int n = 1; } static class Month { int days = 30; }
  static class Thread { String nm = "mine"; static int currentThread() { return 7; } } static class Files { static String read() { return "r"; } } static class Period { } static class Monitor { } static class Phaser { } static class Instant { long v = 9; }
  public static void main(String[] a) { Timer t = new Timer(); t.schedule(new Task("a"), 3); System.out.println(t.t + " " + Duration.of(4) + " " + new Path().add("x").add("y").size() + " " + new File("f", 3) + " " + TimeUnit.valueOf("MIN") + " " + Clock.now() + new Date().y + new Semaphore().n + new Month().days + Thread.currentThread() + new Thread().nm + Files.read() + new Instant().v); Lock l = () -> true; System.out.println(l.lock()); Future<String> f = new Future<>(); f.v = "z"; System.out.println(f.get() + new Period().getClass().getName()); }
}

import java.util.*;
public class T {
  static int counter = 0;
  static synchronized void inc(){ counter++; }
  public static void main(String[] args) throws InterruptedException {
    Thread[] ts = new Thread[4];
    for (int i = 0; i < 4; i++) { ts[i] = new Thread(() -> { for (int k = 0; k < 1000; k++) inc(); }, "w" + i); ts[i].start(); }
    for (Thread t : ts) t.join();
    System.out.println(counter);
    Thread t = new Thread(() -> System.out.println("in " + Thread.currentThread().getName())); t.setName("bob"); t.start(); t.join();
    System.out.println(t.isAlive() + " " + Thread.currentThread().getName());
    Thread.sleep(5);
    class W extends Thread { int r; public void run(){ r = 42; } } W w = new W(); w.start(); w.join(); System.out.println(w.r);
  }
}

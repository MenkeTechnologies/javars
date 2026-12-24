import java.util.*; import java.util.concurrent.*;
public class T { static final ThreadLocal<Integer> TL = ThreadLocal.withInitial(() -> 7); static final Map<String,Integer> M = Collections.synchronizedMap(new HashMap<>());
 public static void main(String[] a) throws Exception { Timer t = new Timer(); t.schedule(new TimerTask() { int n; public void run() { System.out.println("tick " + ++n); if (n == 3) t.cancel(); } }, 1, 2); Thread.sleep(40);
  Thread x = new Thread(() -> { TL.set(9); System.out.println(TL.get()); }); x.start(); x.join(); System.out.println(TL.get());
  Thread e = new Thread(() -> { throw new RuntimeException("in thread"); }, "W"); e.setUncaughtExceptionHandler((th, ex) -> System.out.println(th.getName() + " " + ex)); e.start(); e.join();
  Object lock = new Object(); boolean[] ready = {false}; Thread w = new Thread(() -> { synchronized (lock) { while (!ready[0]) try { lock.wait(); } catch (InterruptedException q) { return; } System.out.println("woke"); } }); w.start(); Thread.sleep(5); synchronized (lock) { ready[0] = true; lock.notifyAll(); } w.join();
  try { lock.notify(); } catch (IllegalMonitorStateException q) { System.out.println(q.getMessage()); }
  class MyT extends Thread { int r; MyT(String n) { super(n); } @Override public void run() { for (int i = 0; i < 5; i++) r += i; } } MyT m = new MyT("mine"); m.start(); m.join(); System.out.println(m.r + m.getName() + m.isAlive() + Thread.currentThread().getName());
  ConcurrentHashMap<String, Integer> c = new ConcurrentHashMap<>(); for (String s : "a b a c a b".split(" ")) c.merge(s, 1, Integer::sum); for (String k : c.keySet()) if (c.get(k) == 1) c.remove(k); System.out.println(c); System.out.println(c.reduceValues(1, Integer::sum));
  M.put("q", 1); synchronized (M) { for (var en : M.entrySet()) System.out.println(en); } CopyOnWriteArrayList<Integer> l = new CopyOnWriteArrayList<>(List.of(1, 2, 3)); for (int i : l) if (i == 2) l.add(9); System.out.println(l);
  Thread dm = new Thread(() -> { while (true) { } }); dm.setDaemon(true); dm.start(); System.out.println("end"); } }
